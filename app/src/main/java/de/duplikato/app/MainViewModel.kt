package de.duplikato.app

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.duplikato.core.DuplicateFinder
import de.duplikato.core.DuplicateGroup
import de.duplikato.core.FileHashCache
import de.duplikato.core.KeepRule
import de.duplikato.core.MediaScanner
import de.duplikato.core.MediaType
import de.duplikato.core.ProtectedFolders
import de.duplikato.core.ScanCancelledException
import de.duplikato.core.ScanOptions
import de.duplikato.core.ScanPhase
import de.duplikato.core.ScanProgress
import de.duplikato.core.SimilarFinder
import de.duplikato.core.TrashItem
import de.duplikato.core.TrashStore
import de.duplikato.core.autoSelect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class TypeFilter(val label: String) { ALL("Alle"), IMAGES("Bilder"), VIDEOS("Videos") }

/** Suchmodus: exakte Duplikate (100 % identisch) oder ähnliche Bilder. */
enum class ScanMode(val label: String) { EXACT("Exakte Duplikate"), SIMILAR("Ähnliche Bilder") }

enum class Page { START, SCANNING, RESULTS, SETTINGS, TRASH, STATS, COMPARE }

data class Results(
    val mode: ScanMode,
    val groups: List<DuplicateGroup>,
    val scannedFiles: Int,
    val durationMs: Long,
)

data class UiState(
    val page: Page = Page.START,
    val progress: ScanProgress = ScanProgress(ScanPhase.COLLECTING, 0, 0),
    val filesFound: Int = 0,
    val results: Results? = null,
    val mode: ScanMode = ScanMode.EXACT,
    val options: ScanOptions = ScanOptions(),
    val settings: AppSettings = AppSettings(),
    val selected: Set<String> = emptySet(),
    val filter: TypeFilter = TypeFilter.ALL,
    val deleting: Boolean = false,
    val message: String? = null,
    val trash: List<TrashItem> = emptyList(),
    val cacheEntries: Int = 0,
    /** Gruppe, die in der Vergleichsansicht gezeigt wird. */
    val compareGroupId: String? = null,
) {
    val protectedFolders: ProtectedFolders get() = ProtectedFolders(settings.protectedFolders)
    fun isProtected(path: String) = protectedFolders.isProtected(path)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsStore = SettingsStore(app)
    private val _state = MutableStateFlow(UiState(settings = settingsStore.load()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val cacheFile = File(app.filesDir, "hashcache.tsv")
    private var cache: FileHashCache? = null
    private val trash = TrashStore(File(app.filesDir, "trash.tsv"), { Storage.volumeRootOf(app, it) })

    private var scanJob: Job? = null

    init {
        // Abgelaufene Einträge im Papierkorb aufräumen.
        viewModelScope.launch(Dispatchers.IO) {
            trash.purgeExpired(_state.value.settings.trashDays)
            refreshTrash()
        }
    }

    // ---------- Navigation & einfache Setter ----------

    fun open(page: Page) {
        _state.update { it.copy(page = page) }
        if (page == Page.TRASH || page == Page.SETTINGS) {
            viewModelScope.launch(Dispatchers.IO) {
                refreshTrash()
                val entries = if (cacheFile.exists()) obtainCache().size else 0
                _state.update { it.copy(cacheEntries = entries) }
            }
        }
    }

    /** Zurück: Unterseiten führen zu den Ergebnissen (falls vorhanden) oder zum Start. */
    fun back() = _state.update {
        val target = when (it.page) {
            Page.COMPARE, Page.STATS -> Page.RESULTS
            Page.TRASH, Page.SETTINGS -> if (it.results != null) Page.RESULTS else Page.START
            else -> Page.START
        }
        it.copy(page = target)
    }

    fun newScan() = _state.update { it.copy(page = Page.START, results = null, selected = emptySet()) }

    fun setOptions(options: ScanOptions) = _state.update { it.copy(options = options) }
    fun setMode(mode: ScanMode) = _state.update { it.copy(mode = mode) }
    fun setFilter(filter: TypeFilter) = _state.update { it.copy(filter = filter) }
    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _state.update { s ->
            val new = transform(s.settings)
            settingsStore.save(new)
            val prot = ProtectedFolders(new.protectedFolders)
            s.copy(
                settings = new,
                // Dateien in neu geschützten Ordnern aus der Auswahl nehmen.
                selected = s.selected.filterTo(HashSet()) { !prot.isProtected(it) },
                mode = if (!new.similarEnabled) ScanMode.EXACT else s.mode,
            )
        }
    }

    fun protectFolder(folder: String) {
        updateSettings { it.copy(protectedFolders = it.protectedFolders + folder) }
        _state.update { it.copy(message = "Ordner geschützt: Dateien darin werden nie gelöscht.") }
    }

    fun unprotectFolder(folder: String) =
        updateSettings { it.copy(protectedFolders = it.protectedFolders - folder) }

    // ---------- Suche ----------

    private fun obtainCache(): FileHashCache = cache ?: FileHashCache(cacheFile).also { cache = it }

    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            obtainCache().clear()
            _state.update { it.copy(cacheEntries = 0, message = "Cache geleert. Die nächste Suche prüft alles neu.") }
        }
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        val s0 = _state.value
        val mode = if (s0.settings.similarEnabled) s0.mode else ScanMode.EXACT
        val options = if (mode == ScanMode.SIMILAR) {
            s0.options.copy(includeImages = true, includeVideos = false)
        } else {
            s0.options
        }
        val settings = s0.settings
        _state.update {
            it.copy(
                page = Page.SCANNING,
                progress = ScanProgress(ScanPhase.COLLECTING, 0, 0),
                filesFound = 0,
                selected = emptySet(),
                results = null,
            )
        }
        scanJob = viewModelScope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val (count, groups) = withContext(Dispatchers.IO) {
                    val ctx = coroutineContext
                    val cancelled = { !ctx.isActive }
                    var lastUpdate = 0L
                    var found = 0
                    fun report(p: ScanProgress, force: Boolean = false) {
                        val now = SystemClock.elapsedRealtime()
                        if (force || now - lastUpdate > 120) {
                            lastUpdate = now
                            _state.update { st -> st.copy(progress = p, filesFound = found) }
                        }
                    }

                    val roots = Storage.storageRoots(getApplication())
                    val files = MediaScanner(options).collect(
                        roots,
                        onProgress = { found = it.processed; report(it) },
                        isCancelled = cancelled,
                    )
                    found = files.size
                    val hashCache = if (settings.cacheEnabled) obtainCache() else null
                    val result = if (mode == ScanMode.SIMILAR) {
                        report(ScanProgress(ScanPhase.SIMILAR_HASH, 0, files.size), force = true)
                        SimilarFinder(settings.similarThreshold, hashCache)
                            .findSimilar(files, { Storage.grayPixels9x8(it.path) }, { report(it) }, cancelled)
                    } else {
                        report(ScanProgress(ScanPhase.QUICK_CHECK, 0, 0), force = true)
                        DuplicateFinder(cache = hashCache).findDuplicates(files, { report(it) }, cancelled)
                    }
                    // Cache speichern und Einträge gelöschter Dateien entfernen.
                    hashCache?.save(existingPaths = files.mapTo(HashSet()) { it.path })
                    found to result
                }
                _state.update {
                    it.copy(
                        page = Page.RESULTS,
                        results = Results(mode, groups, count, SystemClock.elapsedRealtime() - started),
                        selected = emptySet(),
                        filter = TypeFilter.ALL,
                    )
                }
            } catch (e: ScanCancelledException) {
                _state.update { it.copy(page = Page.START, message = "Suche abgebrochen") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(page = Page.START, message = "Suche abgebrochen") }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(page = Page.START, message = "Fehler bei der Suche: ${e.message}") }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update { it.copy(page = Page.START, message = "Suche abgebrochen") }
    }

    // ---------- Auswahl ----------

    /** Auswahl einer Datei umschalten. Eine Kopie pro Gruppe bleibt immer erhalten. */
    fun toggle(group: DuplicateGroup, path: String) {
        _state.update { s ->
            when {
                path in s.selected -> s.copy(selected = s.selected - path)
                s.isProtected(path) -> s.copy(message = "Diese Datei liegt in einem geschützten Ordner und wird nie gelöscht.")
                group.files.none { it.path !in s.selected && it.path != path } ->
                    s.copy(message = "Mindestens eine Datei pro Gruppe bleibt erhalten.")
                else -> s.copy(selected = s.selected + path)
            }
        }
    }

    /** Behält genau diese Datei und markiert alle anderen (ungeschützten) der Gruppe. */
    fun keepOnly(group: DuplicateGroup, path: String) {
        _state.update { s ->
            val others = group.files.map { it.path }.filter { it != path && !s.isProtected(it) }
            s.copy(selected = s.selected - path + others)
        }
    }

    fun applyRule(rule: KeepRule) {
        val s = _state.value
        val groups = visibleGroups(s)
        val visiblePaths = groups.flatMap { g -> g.files.map { it.path } }.toSet()
        _state.update { st ->
            st.copy(selected = (st.selected - visiblePaths) + autoSelect(groups, rule, st.protectedFolders))
        }
    }

    fun clearSelection() {
        val visiblePaths = visibleGroups(_state.value).flatMap { g -> g.files.map { it.path } }.toSet()
        _state.update { it.copy(selected = it.selected - visiblePaths) }
    }

    fun openCompare(group: DuplicateGroup) = _state.update { it.copy(page = Page.COMPARE, compareGroupId = group.id) }

    // ---------- Löschen / Papierkorb ----------

    fun deleteSelected() {
        val s = _state.value
        val results = s.results ?: return
        val useTrash = s.settings.trashEnabled
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val (deleted, skippedGroups) = withContext(Dispatchers.IO) {
                val toDelete = mutableListOf<String>()
                var skipped = 0
                for (group in results.groups) {
                    val marked = group.files.filter { it.path in s.selected && !s.isProtected(it.path) }
                    if (marked.isEmpty()) continue
                    // Sicherheitsnetz: nur löschen, wenn eine behaltene Kopie noch unverändert existiert.
                    val keeperOk = group.files.any { f ->
                        f !in marked && File(f.path).let { it.exists() && it.length() == f.size }
                    }
                    if (keeperOk) toDelete += marked.map { it.path } else skipped++
                }
                val done = if (useTrash) {
                    val moved = toDelete.filterTo(HashSet()) { trash.moveToTrash(it) != null }
                    Storage.notifyMediaStore(getApplication(), moved)
                    refreshTrash()
                    moved
                } else {
                    Storage.delete(getApplication(), toDelete)
                }
                done to skipped
            }
            val freed = results.groups.flatMap { it.files }.distinctBy { it.path }
                .filter { it.path in deleted }.sumOf { it.size }
            val newGroups = results.groups.mapNotNull { g ->
                val left = g.files.filter { it.path !in deleted }
                if (left.size > 1) g.copy(files = left) else null
            }
            val failed = s.selected.count { it !in deleted && !s.isProtected(it) }
            val msg = buildString {
                if (useTrash) {
                    append("${deleted.size} Dateien in den Papierkorb verschoben (${formatBytes(freed)}). ")
                    append("Wiederherstellen ist ${s.settings.trashDays} Tage möglich.")
                } else {
                    append("${deleted.size} Dateien gelöscht, ${formatBytes(freed)} frei geworden.")
                }
                if (skippedGroups > 0) append(" $skippedGroups Gruppen übersprungen (Original fehlt).")
                else if (failed > 0) append(" $failed Dateien konnten nicht gelöscht werden.")
            }
            _state.update {
                it.copy(
                    results = results.copy(groups = newGroups),
                    selected = emptySet(),
                    deleting = false,
                    message = msg,
                    page = if (it.page == Page.COMPARE && newGroups.none { g -> g.id == it.compareGroupId }) Page.RESULTS else it.page,
                )
            }
        }
    }

    private fun refreshTrash() {
        _state.update { it.copy(trash = trash.list()) }
    }

    fun daysLeft(item: TrashItem) = trash.daysLeft(item, _state.value.settings.trashDays)

    fun restore(item: TrashItem) = viewModelScope.launch(Dispatchers.IO) {
        val ok = trash.restore(item.id)
        if (ok) Storage.notifyMediaStore(getApplication(), listOf(item.originalPath))
        refreshTrash()
        _state.update { it.copy(message = if (ok) "„${item.name}“ wiederhergestellt." else "Wiederherstellen fehlgeschlagen.") }
    }

    fun deleteForever(item: TrashItem) = viewModelScope.launch(Dispatchers.IO) {
        trash.deleteForever(item.id)
        refreshTrash()
    }

    fun emptyTrash() = viewModelScope.launch(Dispatchers.IO) {
        val bytes = trash.totalBytes
        val n = trash.empty()
        refreshTrash()
        _state.update { it.copy(message = "$n Dateien endgültig gelöscht, ${formatBytes(bytes)} frei geworden.") }
    }

    companion object {
        fun visibleGroups(s: UiState): List<DuplicateGroup> {
            val groups = s.results?.groups ?: return emptyList()
            return when (s.filter) {
                TypeFilter.ALL -> groups
                TypeFilter.IMAGES -> groups.filter { it.type == MediaType.IMAGE }
                TypeFilter.VIDEOS -> groups.filter { it.type == MediaType.VIDEO }
            }
        }
    }
}

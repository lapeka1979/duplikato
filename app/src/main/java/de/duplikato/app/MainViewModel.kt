package de.duplikato.app

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.duplikato.core.DuplicateFinder
import de.duplikato.core.DuplicateGroup
import de.duplikato.core.KeepRule
import de.duplikato.core.MediaScanner
import de.duplikato.core.MediaType
import de.duplikato.core.ScanCancelledException
import de.duplikato.core.ScanOptions
import de.duplikato.core.ScanPhase
import de.duplikato.core.ScanProgress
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

sealed interface Screen {
    data object Start : Screen
    data class Scanning(val progress: ScanProgress, val filesFound: Int) : Screen
    data class Results(val groups: List<DuplicateGroup>, val scannedFiles: Int, val durationMs: Long) : Screen
}

data class UiState(
    val screen: Screen = Screen.Start,
    val options: ScanOptions = ScanOptions(),
    val selected: Set<String> = emptySet(),
    val filter: TypeFilter = TypeFilter.ALL,
    val deleting: Boolean = false,
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null

    fun setOptions(options: ScanOptions) = _state.update { it.copy(options = options) }
    fun setFilter(filter: TypeFilter) = _state.update { it.copy(filter = filter) }
    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun startScan() {
        if (scanJob?.isActive == true) return
        val options = _state.value.options
        _state.update {
            it.copy(screen = Screen.Scanning(ScanProgress(ScanPhase.COLLECTING, 0, 0), 0), selected = emptySet())
        }
        scanJob = viewModelScope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val groups = withContext(Dispatchers.IO) {
                    val ctx = coroutineContext
                    val cancelled = { !ctx.isActive }
                    var lastUpdate = 0L
                    var found = 0
                    fun report(p: ScanProgress, force: Boolean = false) {
                        val now = SystemClock.elapsedRealtime()
                        if (force || now - lastUpdate > 120) {
                            lastUpdate = now
                            _state.update { s -> s.copy(screen = Screen.Scanning(p, found)) }
                        }
                    }

                    val roots = Storage.storageRoots(getApplication())
                    val files = MediaScanner(options).collect(
                        roots,
                        onProgress = { found = it.processed; report(it) },
                        isCancelled = cancelled,
                    )
                    found = files.size
                    report(ScanProgress(ScanPhase.QUICK_CHECK, 0, 0), force = true)
                    val result = DuplicateFinder().findDuplicates(files, { report(it) }, cancelled)
                    found to result
                }
                _state.update {
                    it.copy(
                        screen = Screen.Results(groups.second, groups.first, SystemClock.elapsedRealtime() - started),
                        selected = emptySet(),
                        filter = TypeFilter.ALL,
                    )
                }
            } catch (e: ScanCancelledException) {
                _state.update { it.copy(screen = Screen.Start, message = "Suche abgebrochen") }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(screen = Screen.Start, message = "Suche abgebrochen") }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(screen = Screen.Start, message = "Fehler bei der Suche: ${e.message}") }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update { it.copy(screen = Screen.Start, message = "Suche abgebrochen") }
    }

    fun backToStart() = _state.update { it.copy(screen = Screen.Start, selected = emptySet()) }

    /** Auswahl einer Datei umschalten. Eine Kopie pro Gruppe bleibt immer erhalten. */
    fun toggle(group: DuplicateGroup, path: String) {
        _state.update { s ->
            if (path in s.selected) {
                s.copy(selected = s.selected - path)
            } else {
                val remaining = group.files.count { it.path !in s.selected && it.path != path }
                if (remaining == 0) {
                    s.copy(message = "Mindestens eine Datei pro Gruppe bleibt erhalten.")
                } else {
                    s.copy(selected = s.selected + path)
                }
            }
        }
    }

    /** Behält genau diese Datei und markiert alle anderen der Gruppe. */
    fun keepOnly(group: DuplicateGroup, path: String) {
        _state.update { s ->
            val others = group.files.map { it.path }.filter { it != path }
            s.copy(selected = s.selected - path + others)
        }
    }

    fun applyRule(rule: KeepRule) {
        val groups = visibleGroups(_state.value)
        val visiblePaths = groups.flatMap { g -> g.files.map { it.path } }.toSet()
        _state.update { s ->
            s.copy(selected = (s.selected - visiblePaths) + autoSelect(groups, rule))
        }
    }

    fun clearSelection() {
        val visiblePaths = visibleGroups(_state.value).flatMap { g -> g.files.map { it.path } }.toSet()
        _state.update { it.copy(selected = it.selected - visiblePaths) }
    }

    fun deleteSelected() {
        val s = _state.value
        val results = s.screen as? Screen.Results ?: return
        _state.update { it.copy(deleting = true) }
        viewModelScope.launch {
            val (deleted, skippedGroups) = withContext(Dispatchers.IO) {
                val toDelete = mutableListOf<String>()
                var skipped = 0
                for (group in results.groups) {
                    val marked = group.files.filter { it.path in s.selected }
                    if (marked.isEmpty()) continue
                    // Sicherheitsnetz: nur löschen, wenn eine behaltene Kopie noch unverändert existiert.
                    val keeperOk = group.files.any { f ->
                        f.path !in s.selected && File(f.path).let { it.exists() && it.length() == group.size }
                    }
                    if (keeperOk) toDelete += marked.map { it.path } else skipped++
                }
                Storage.delete(getApplication(), toDelete) to skipped
            }
            val freed = results.groups.sumOf { g -> g.files.count { it.path in deleted } * g.size }
            val newGroups = results.groups.mapNotNull { g ->
                val left = g.files.filter { it.path !in deleted }
                if (left.size > 1) g.copy(files = left) else null
            }
            val failed = s.selected.count { it !in deleted }
            val msg = buildString {
                append("${deleted.size} Dateien gelöscht, ${formatBytes(freed)} frei geworden.")
                if (skippedGroups > 0) append(" $skippedGroups Gruppen übersprungen (Original fehlt).")
                else if (failed > 0) append(" $failed Dateien konnten nicht gelöscht werden.")
            }
            _state.update {
                it.copy(
                    screen = results.copy(groups = newGroups),
                    selected = emptySet(),
                    deleting = false,
                    message = msg,
                )
            }
        }
    }

    companion object {
        fun visibleGroups(s: UiState): List<DuplicateGroup> {
            val groups = (s.screen as? Screen.Results)?.groups ?: return emptyList()
            return when (s.filter) {
                TypeFilter.ALL -> groups
                TypeFilter.IMAGES -> groups.filter { it.type == MediaType.IMAGE }
                TypeFilter.VIDEOS -> groups.filter { it.type == MediaType.VIDEO }
            }
        }
    }
}

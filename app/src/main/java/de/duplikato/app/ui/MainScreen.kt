package de.duplikato.app.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.duplikato.app.MainViewModel
import de.duplikato.app.Page
import de.duplikato.app.ScanMode
import de.duplikato.app.Storage
import de.duplikato.app.formatBytes
import de.duplikato.core.ScanOptions
import de.duplikato.core.ScanPhase
import de.duplikato.core.ScanProgress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    BackHandler(enabled = state.page != Page.START && state.page != Page.SCANNING) {
        if (state.page == Page.RESULTS) vm.newScan() else vm.back()
    }

    val title = when (state.page) {
        Page.SETTINGS -> "Einstellungen"
        Page.TRASH -> "Papierkorb"
        Page.STATS -> "Statistik"
        Page.COMPARE -> "Vergleich"
        else -> "Duplikato"
    }
    val subPage = state.page in setOf(Page.SETTINGS, Page.TRASH, Page.STATS, Page.COMPARE)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (subPage) {
                        IconButton(onClick = vm::back) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                        }
                    }
                },
                title = {
                    Column {
                        Text(title, fontWeight = FontWeight.Bold)
                        if (!subPage) {
                            Text(
                                when (state.results?.mode) {
                                    ScanMode.SIMILAR -> "Ähnliche Bilder"
                                    else -> "Doppelte Bilder & Videos finden"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (state.page == Page.RESULTS) {
                        IconButton(onClick = { vm.open(Page.STATS) }) {
                            Icon(Icons.Filled.BarChart, contentDescription = "Statistik")
                        }
                        IconButton(onClick = vm::newScan) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Neue Suche")
                        }
                    }
                    if (state.page == Page.START || state.page == Page.RESULTS) {
                        if (state.settings.trashEnabled || state.trash.isNotEmpty()) {
                            IconButton(onClick = { vm.open(Page.TRASH) }) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = "Papierkorb")
                            }
                        }
                        IconButton(onClick = { vm.open(Page.SETTINGS) }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Einstellungen")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state.page) {
                Page.START -> StartScreen(
                    options = state.options,
                    mode = state.mode,
                    similarEnabled = state.settings.similarEnabled,
                    onOptions = vm::setOptions,
                    onMode = vm::setMode,
                    onStart = vm::startScan,
                )
                Page.SCANNING -> ScanningScreen(state.progress, state.filesFound, onCancel = vm::cancelScan)
                Page.RESULTS -> state.results?.let { ResultsScreen(state, it, vm) }
                Page.SETTINGS -> SettingsScreen(state, vm)
                Page.TRASH -> TrashScreen(state, vm)
                Page.STATS -> state.results?.let { StatsScreen(state, it) }
                Page.COMPARE -> {
                    val group = state.results?.groups?.firstOrNull { it.id == state.compareGroupId }
                    if (group != null) CompareScreen(state, group, vm) else LaunchedEffect(Unit) { vm.back() }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartScreen(
    options: ScanOptions,
    mode: ScanMode,
    similarEnabled: Boolean,
    onOptions: (ScanOptions) -> Unit,
    onMode: (ScanMode) -> Unit,
    onStart: () -> Unit,
) {
    val similar = similarEnabled && mode == ScanMode.SIMILAR
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(Storage.hasFullAccess(context)) }

    // Nach der Rückkehr aus den Systemeinstellungen neu prüfen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasAccess = Storage.hasFullAccess(context)
    }

    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasAccess = Storage.hasFullAccess(context) }
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasAccess = Storage.hasFullAccess(context) }

    fun requestAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                settingsLauncher.launch(Storage.allFilesAccessIntent(context))
            } catch (e: Exception) {
                settingsLauncher.launch(Storage.allFilesAccessFallbackIntent())
            }
        } else {
            legacyLauncher.launch(Storage.LEGACY_PERMISSIONS)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Duplikato durchsucht den gesamten Speicher deines Handys, inklusive SD-Karte, " +
                "nach Bildern und Videos, die Byte für Byte identisch sind. Danach siehst du, " +
                "in welchen Ordnern die Kopien liegen, und entscheidest selbst, was gelöscht wird.",
            style = MaterialTheme.typography.bodyLarge,
        )

        if (!hasAccess) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Lock, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Speicherzugriff benötigt", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            "Damit das ganze Handy durchsucht werden kann, braucht Duplikato die " +
                                "Berechtigung „Zugriff auf alle Dateien“. Tippe auf den Button und " +
                                "aktiviere den Schalter bei Duplikato."
                        } else {
                            "Damit das ganze Handy durchsucht werden kann, braucht Duplikato Zugriff " +
                                "auf deine Fotos, Medien und Dateien."
                        },
                    )
                    Button(onClick = ::requestAccess) { Text("Zugriff erlauben") }
                }
            }
        }

        if (similarEnabled) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ScanMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { onMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, ScanMode.entries.size),
                    ) { Text(m.label) }
                }
            }
            if (similar) {
                Text(
                    "Findet Fotoserien sowie verkleinerte oder neu gespeicherte Kopien (z. B. von WhatsApp). " +
                        "Diese Bilder sind nicht identisch. Prüfe sie vor dem Löschen in der Vergleichsansicht.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!similar) Card {
            Column(Modifier.padding(vertical = 8.dp)) {
                OptionRow(Icons.Filled.Image, "Bilder", "JPG, PNG, HEIC, WebP, GIF, RAW …", options.includeImages) {
                    onOptions(options.copy(includeImages = it))
                }
                OptionRow(Icons.Filled.Movie, "Videos", "MP4, MOV, MKV, 3GP, WebM …", options.includeVideos) {
                    onOptions(options.copy(includeVideos = it))
                }
                OptionRow(
                    Icons.Filled.VisibilityOff,
                    "Versteckte Ordner",
                    "Ordner, die mit einem Punkt beginnen",
                    options.includeHidden,
                ) { onOptions(options.copy(includeHidden = it)) }
            }
        }

        Button(
            onClick = onStart,
            enabled = hasAccess && (similar || options.includeImages || options.includeVideos),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Filled.Search, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (similar) "Ähnliche Bilder suchen" else "Suche starten", style = MaterialTheme.typography.titleMedium)
        }

        if (!similar) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("So wird 100 % sicher verglichen", fontWeight = FontWeight.Bold)
                }
                Text("1. Nur Dateien mit exakt gleicher Größe kommen in Frage.")
                Text("2. Schnelltest: Anfang, Mitte und Ende werden verglichen.")
                Text("3. Prüfsumme (SHA-256) über die komplette Datei.")
                Text("4. Zum Schluss Byte-für-Byte-Vergleich jeder Kopie.")
                Text(
                    "Nur wenn alle vier Stufen passen, gilt eine Datei als Duplikat. " +
                        "Ähnliche oder verkleinerte Bilder werden bewusst nicht als Duplikat gewertet.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun OptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ScanningScreen(p: ScanProgress, filesFound: Int, onCancel: () -> Unit) {
    // Bildschirm während der Suche anlassen, damit sie nicht unterbrochen wird.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(phaseTitle(p.phase), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(phaseDescription(p, filesFound), style = MaterialTheme.typography.bodyMedium)

        val fraction = progressFraction(p)
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp))
            Text("${(fraction * 100).toInt()} %", style = MaterialTheme.typography.titleMedium)
        } else {
            CircularProgressIndicator(Modifier.size(48.dp))
        }

        p.currentPath?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (p.phase != ScanPhase.SIMILAR_HASH && p.phase != ScanPhase.SIMILAR_GROUP) StepIndicator(p.phase)

        OutlinedButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Abbrechen")
        }
    }
}

@Composable
private fun StepIndicator(phase: ScanPhase) {
    val steps = listOf(
        ScanPhase.COLLECTING to "Dateien sammeln",
        ScanPhase.QUICK_CHECK to "Schnelltest",
        ScanPhase.FULL_HASH to "Prüfsumme SHA-256",
        ScanPhase.BYTE_COMPARE to "Byte-Vergleich",
    )
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEachIndexed { i, (step, label) ->
                val marker = when {
                    step.ordinal < phase.ordinal -> "✓"
                    step == phase -> "●"
                    else -> "○"
                }
                Text(
                    "$marker  ${i + 1}. $label",
                    fontWeight = if (step == phase) FontWeight.Bold else FontWeight.Normal,
                    color = if (step.ordinal > phase.ordinal) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun phaseTitle(phase: ScanPhase) = when (phase) {
    ScanPhase.COLLECTING -> "Speicher wird durchsucht …"
    ScanPhase.QUICK_CHECK -> "Schnelltest läuft …"
    ScanPhase.FULL_HASH -> "Prüfsummen werden berechnet …"
    ScanPhase.BYTE_COMPARE -> "Byte-für-Byte-Vergleich …"
    ScanPhase.SIMILAR_HASH -> "Bilder werden analysiert …"
    ScanPhase.SIMILAR_GROUP -> "Ähnliche Bilder werden gruppiert …"
    ScanPhase.DONE -> "Fertig"
}

private fun phaseDescription(p: ScanProgress, found: Int) = when (p.phase) {
    ScanPhase.COLLECTING -> "$found Bilder und Videos gefunden"
    ScanPhase.QUICK_CHECK -> if (p.total > 0) "${p.processed} von ${p.total} Kandidaten mit gleicher Größe" else "$found Dateien werden vorbereitet"
    ScanPhase.FULL_HASH -> "${p.processed} von ${p.total} Dateien · ${formatBytes(p.bytesProcessed)} von ${formatBytes(p.bytesTotal)}"
    ScanPhase.BYTE_COMPARE -> "${p.processed} von ${p.total} Kopien bestätigt"
    ScanPhase.SIMILAR_HASH -> "${p.processed} von ${p.total} Bildern"
    ScanPhase.SIMILAR_GROUP -> "${p.processed} von ${p.total} Bildern"
    ScanPhase.DONE -> ""
}

private fun progressFraction(p: ScanProgress): Float? = when {
    p.phase == ScanPhase.FULL_HASH && p.bytesTotal > 0 -> (p.bytesProcessed.toFloat() / p.bytesTotal).coerceIn(0f, 1f)
    p.phase != ScanPhase.COLLECTING && p.total > 0 -> (p.processed.toFloat() / p.total).coerceIn(0f, 1f)
    else -> null
}

@Composable
fun ConfirmDeleteDialog(
    count: Int,
    bytes: Long,
    trash: Boolean,
    trashDays: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (trash) "$count Dateien in den Papierkorb?" else "$count Dateien löschen?") },
        text = {
            Text(
                if (trash) {
                    "Die Dateien (${formatBytes(bytes)}) werden in den Papierkorb verschoben und können " +
                        "$trashDays Tage lang wiederhergestellt werden. Danach werden sie endgültig gelöscht. " +
                        "Von jeder Gruppe bleibt mindestens eine Kopie erhalten."
                } else {
                    "Es werden ${formatBytes(bytes)} frei. Die Dateien werden endgültig gelöscht " +
                        "und landen nicht im Papierkorb. Von jeder Gruppe bleibt mindestens eine Kopie erhalten."
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    if (trash) "In den Papierkorb" else "Endgültig löschen",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

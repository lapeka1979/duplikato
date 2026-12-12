package de.duplikato.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.duplikato.app.MainViewModel
import de.duplikato.app.Page
import de.duplikato.app.Storage
import de.duplikato.app.UiState
import de.duplikato.app.formatBytes
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(state: UiState, vm: MainViewModel) {
    val s = state.settings
    var picker by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Ähnliche Bilder
        Section(Icons.Filled.Compare, "Ähnliche Bilder") {
            SwitchRow(
                "Modus „Ähnliche Bilder“ anbieten",
                "Findet Fotoserien und verkleinerte oder neu gespeicherte Kopien. Läuft getrennt von der exakten Suche.",
                s.similarEnabled,
            ) { v -> vm.updateSettings { it.copy(similarEnabled = v) } }
            if (s.similarEnabled) {
                Text(
                    "Empfindlichkeit: ${thresholdLabel(s.similarThreshold)} (Abstand ≤ ${s.similarThreshold} von 64)",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = s.similarThreshold.toFloat(),
                    onValueChange = { v -> vm.updateSettings { it.copy(similarThreshold = v.roundToInt()) } },
                    valueRange = 2f..16f,
                    steps = 13,
                )
                Row {
                    Text("streng", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text("locker", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Papierkorb
        Section(Icons.Filled.DeleteSweep, "Papierkorb") {
            SwitchRow(
                "Papierkorb verwenden",
                "Gelöschte Dateien werden zuerst in einen Papierkorb verschoben und können wiederhergestellt werden.",
                s.trashEnabled,
            ) { v -> vm.updateSettings { it.copy(trashEnabled = v) } }
            if (s.trashEnabled) {
                Text("Aufbewahrung", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 14, 30, 60).forEach { d ->
                        FilterChip(
                            selected = s.trashDays == d,
                            onClick = { vm.updateSettings { it.copy(trashDays = d) } },
                            label = { Text("$d Tage") },
                        )
                    }
                }
            }
            val bytes = state.trash.sumOf { it.size }
            OutlinedButton(onClick = { vm.open(Page.TRASH) }) {
                Text("Papierkorb öffnen (${state.trash.size} Dateien, ${formatBytes(bytes)})")
            }
        }

        // Cache
        Section(Icons.Filled.Speed, "Schneller erneut scannen") {
            SwitchRow(
                "Prüfsummen merken",
                "Beim nächsten Scan werden nur neue oder geänderte Dateien neu berechnet. " +
                    "Der Byte-für-Byte-Vergleich läuft trotzdem immer.",
                s.cacheEnabled,
            ) { v -> vm.updateSettings { it.copy(cacheEnabled = v) } }
            OutlinedButton(onClick = vm::clearCache, enabled = state.cacheEntries > 0) {
                Text("Cache leeren (${state.cacheEntries} Einträge)")
            }
        }

        // Geschützte Ordner
        Section(Icons.Filled.Lock, "Geschützte Ordner") {
            Text(
                "Dateien in diesen Ordnern werden weiterhin verglichen und angezeigt, aber nie zum Löschen " +
                    "vorgeschlagen und können nicht gelöscht werden.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (s.protectedFolders.isEmpty()) {
                Text("Noch keine Ordner geschützt.", style = MaterialTheme.typography.bodyMedium)
            }
            s.protectedFolders.sorted().forEach { folder ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Folder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(prettyFolder(folder), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { vm.unprotectFolder(folder) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Schutz aufheben")
                    }
                }
            }
            OutlinedButton(onClick = { picker = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Ordner hinzufügen")
            }
        }
    }

    if (picker) {
        FolderPickerDialog(
            onPick = { picker = false; vm.protectFolder(it) },
            onDismiss = { picker = false },
        )
    }
}

private fun thresholdLabel(t: Int) = when {
    t <= 4 -> "streng"
    t <= 10 -> "normal"
    else -> "locker"
}

@Composable
private fun Section(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Einfacher Ordner-Browser über alle Speicher. */
@Composable
fun FolderPickerDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val roots = remember { Storage.storageRoots(context) }
    var current by remember { mutableStateOf<File?>(null) }
    val children = remember(current) {
        current?.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (current != null) {
                    IconButton(onClick = {
                        current = current?.let { c -> if (roots.any { it.path == c.path }) null else c.parentFile }
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück") }
                }
                Text(current?.let { prettyFolder(it.path) } ?: "Speicher wählen", style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                if (current == null) {
                    items(roots) { root ->
                        PickerRow(Icons.Filled.SdStorage, prettyFolder(root.path)) { current = root }
                    }
                } else {
                    if (children.isEmpty()) item { Text("Keine Unterordner") }
                    items(children) { dir ->
                        PickerRow(Icons.Filled.Folder, dir.name) { current = dir }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { current?.let { onPick(it.path) } }, enabled = current != null) {
                Text("Diesen Ordner schützen")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun PickerRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(label)
        }
        HorizontalDivider()
    }
}

package de.duplikato.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.duplikato.app.MainViewModel
import de.duplikato.app.Storage
import de.duplikato.app.UiState
import de.duplikato.app.formatBytes
import de.duplikato.app.formatDate
import de.duplikato.core.MediaType

@Composable
fun TrashScreen(state: UiState, vm: MainViewModel) {
    val context = LocalContext.current
    var confirmEmpty by remember { mutableStateOf(false) }
    val items = state.trash

    if (items.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.DeleteSweep, contentDescription = null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Der Papierkorb ist leer", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                if (state.settings.trashEnabled) {
                    "Gelöschte Dateien bleiben hier ${state.settings.trashDays} Tage, bevor sie endgültig verschwinden."
                } else {
                    "Der Papierkorb ist ausgeschaltet. Du kannst ihn in den Einstellungen aktivieren."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${items.size} Dateien · ${formatBytes(items.sumOf { it.size })}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Dateien werden nach ${state.settings.trashDays} Tagen automatisch endgültig gelöscht.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { confirmEmpty = true }) {
                        Icon(Icons.Filled.DeleteForever, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Papierkorb leeren")
                    }
                }
            }
        }
        items(items, key = { it.id }) { item ->
            Card {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MediaThumbnail(item.trashPath, item.type == MediaType.VIDEO, 64.dp) {
                        Storage.open(context, item.trashPath)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            prettyFolder(item.originalPath.substringBeforeLast('/')),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Gelöscht ${formatDate(item.deletedAt)} · ${formatBytes(item.size)}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            "noch ${vm.daysLeft(item)} Tage",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    IconButton(onClick = { vm.restore(item) }) {
                        Icon(Icons.Filled.Restore, contentDescription = "Wiederherstellen")
                    }
                    IconButton(onClick = { vm.deleteForever(item) }) {
                        Icon(Icons.Filled.DeleteForever, contentDescription = "Endgültig löschen", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Papierkorb leeren?") },
            text = { Text("${items.size} Dateien werden endgültig gelöscht. Das kann nicht rückgängig gemacht werden.") },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; vm.emptyTrash() }) {
                    Text("Endgültig löschen", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Abbrechen") } },
        )
    }
}

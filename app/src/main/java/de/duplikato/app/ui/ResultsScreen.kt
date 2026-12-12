package de.duplikato.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import de.duplikato.app.MainViewModel
import de.duplikato.app.Screen
import de.duplikato.app.Storage
import de.duplikato.app.TypeFilter
import de.duplikato.app.UiState
import de.duplikato.app.formatBytes
import de.duplikato.app.formatDate
import de.duplikato.app.formatDuration
import de.duplikato.core.DuplicateGroup
import de.duplikato.core.KeepRule
import de.duplikato.core.MediaFile
import de.duplikato.core.MediaType
import java.io.File

@Composable
fun ResultsScreen(state: UiState, screen: Screen.Results, vm: MainViewModel) {
    val groups = MainViewModel.visibleGroups(state)
    val allGroups = screen.groups
    var confirm by remember { mutableStateOf(false) }

    val selectedFiles = allGroups.flatMap { g -> g.files.filter { it.path in state.selected }.map { g.size } }
    val selectedBytes = selectedFiles.sum()

    if (allGroups.isEmpty()) {
        NoDuplicates(screen)
        return
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") { Summary(screen) }
            item(key = "tools") { Toolbar(state, vm) }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Keine Duplikate in dieser Kategorie.",
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(groups, key = { it.sha256 + it.size }) { group ->
                GroupCard(
                    group = group,
                    selected = state.selected,
                    onToggle = { vm.toggle(group, it) },
                    onKeepOnly = { vm.keepOnly(group, it) },
                )
            }
        }

        BottomBar(
            count = selectedFiles.size,
            bytes = selectedBytes,
            deleting = state.deleting,
            onDelete = { confirm = true },
        )
    }

    if (confirm) {
        ConfirmDeleteDialog(
            count = selectedFiles.size,
            bytes = selectedBytes,
            onConfirm = {
                confirm = false
                vm.deleteSelected()
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun NoDuplicates(screen: Screen.Results) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text("Keine Duplikate gefunden", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "${screen.scannedFiles} Bilder und Videos geprüft in ${formatDuration(screen.durationMs)}. " +
                "Alles einzigartig!",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Summary(screen: Screen.Results) {
    val groups = screen.groups
    val duplicates = groups.sumOf { it.files.size - 1 }
    val wasted = groups.sumOf { it.wastedBytes }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "${formatBytes(wasted)} können frei werden",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(4.dp))
            Text("$duplicates überflüssige Kopien in ${groups.size} Gruppen")
            Text(
                "${screen.scannedFiles} Dateien geprüft in ${formatDuration(screen.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Toolbar(state: UiState, vm: MainViewModel) {
    var menu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TypeFilter.entries.forEach { f ->
                FilterChip(
                    selected = state.filter == f,
                    onClick = { vm.setFilter(f) },
                    label = { Text(f.label) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                OutlinedButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Automatisch auswählen")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    KeepRule.entries.forEach { rule ->
                        DropdownMenuItem(
                            text = { Text(rule.label) },
                            onClick = {
                                menu = false
                                vm.applyRule(rule)
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Auswahl aufheben") },
                        onClick = {
                            menu = false
                            vm.clearSelection()
                        },
                    )
                }
            }
        }
        Text(
            "Tippe auf ein Vorschaubild, um es zu öffnen. Mit der Stecknadel behältst du genau diese Kopie.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GroupCard(
    group: DuplicateGroup,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onKeepOnly: (String) -> Unit,
) {
    Card {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (group.type == MediaType.VIDEO) Icons.Filled.Movie else Icons.Filled.Image,
                    contentDescription = null,
                    Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${group.files.size} identische Kopien · je ${formatBytes(group.size)}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            group.files.forEachIndexed { index, file ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                FileRow(
                    file = file,
                    marked = file.path in selected,
                    onToggle = { onToggle(file.path) },
                    onKeepOnly = { onKeepOnly(file.path) },
                )
            }
        }
    }
}

@Composable
private fun FileRow(file: MediaFile, marked: Boolean, onToggle: () -> Unit, onKeepOnly: () -> Unit) {
    val context = LocalContext.current
    val markedColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (marked) markedColor else Color.Transparent)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { Storage.open(context, file.path) },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(file.path))
                    .size(256)
                    .videoFrameMillis(1000)
                    .build(),
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (file.type == MediaType.VIDEO) {
                Icon(
                    Icons.Filled.PlayCircle,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    Modifier.size(14.dp).padding(top = 2.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    prettyFolder(file.folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                formatDate(file.lastModified),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (marked) "wird gelöscht" else "bleibt erhalten",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (marked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Checkbox(checked = marked, onCheckedChange = { onToggle() })
            IconButton(onClick = onKeepOnly) {
                Icon(Icons.Filled.PushPin, contentDescription = "Nur diese Kopie behalten")
            }
        }
    }
}

/** Zeigt "/storage/emulated/0/DCIM/Camera" als "Interner Speicher/DCIM/Camera". */
private fun prettyFolder(folder: String): String {
    val internal = "/storage/emulated/0"
    return when {
        folder == internal -> "Interner Speicher"
        folder.startsWith("$internal/") -> "Interner Speicher" + folder.removePrefix(internal)
        folder.startsWith("/storage/") -> {
            val rest = folder.removePrefix("/storage/")
            val volume = rest.substringBefore('/')
            "SD-Karte ($volume)" + rest.removePrefix(volume)
        }
        else -> folder
    }
}

@Composable
private fun BottomBar(count: Int, bytes: Long, deleting: Boolean, onDelete: () -> Unit) {
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("$count ausgewählt", style = MaterialTheme.typography.titleSmall)
                Text(formatBytes(bytes), style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = onDelete,
                enabled = count > 0 && !deleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                if (deleting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                }
                Spacer(Modifier.width(8.dp))
                Text("Löschen")
            }
        }
    }
}

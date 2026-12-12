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
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import de.duplikato.app.MainViewModel
import de.duplikato.app.Results
import de.duplikato.app.ScanMode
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
fun ResultsScreen(state: UiState, results: Results, vm: MainViewModel) {
    val groups = MainViewModel.visibleGroups(state)
    val allGroups = results.groups
    var confirm by remember { mutableStateOf(false) }

    val selectedFiles = allGroups.flatMap { it.files }.distinctBy { it.path }.filter { it.path in state.selected }
    val selectedBytes = selectedFiles.sumOf { it.size }

    if (allGroups.isEmpty()) {
        NoDuplicates(results)
        return
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") { Summary(results) }
            item(key = "tools") { Toolbar(state, results, vm) }
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Keine Treffer in dieser Kategorie.",
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(groups, key = { it.id }) { group ->
                GroupCard(
                    group = group,
                    state = state,
                    onToggle = { vm.toggle(group, it) },
                    onKeepOnly = { vm.keepOnly(group, it) },
                    onCompare = { vm.openCompare(group) },
                    onProtect = vm::protectFolder,
                    onUnprotect = vm::unprotectFolder,
                )
            }
        }

        DeleteBar(
            count = selectedFiles.size,
            bytes = selectedBytes,
            deleting = state.deleting,
            trash = state.settings.trashEnabled,
            onDelete = { confirm = true },
        )
    }

    if (confirm) {
        ConfirmDeleteDialog(
            count = selectedFiles.size,
            bytes = selectedBytes,
            trash = state.settings.trashEnabled,
            trashDays = state.settings.trashDays,
            onConfirm = {
                confirm = false
                vm.deleteSelected()
            },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun NoDuplicates(results: Results) {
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
        Text(
            if (results.mode == ScanMode.SIMILAR) "Keine ähnlichen Bilder gefunden" else "Keine Duplikate gefunden",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "${results.scannedFiles} Dateien geprüft in ${formatDuration(results.durationMs)}.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Summary(results: Results) {
    val groups = results.groups
    val extra = groups.sumOf { it.files.size - 1 }
    val wasted = groups.sumOf { it.wastedBytes }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                "bis zu ${formatBytes(wasted)} können frei werden",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                if (results.mode == ScanMode.SIMILAR) "$extra ähnliche Bilder in ${groups.size} Gruppen"
                else "$extra überflüssige Kopien in ${groups.size} Gruppen"
            )
            Text(
                "${results.scannedFiles} Dateien geprüft in ${formatDuration(results.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (results.mode == ScanMode.SIMILAR) {
                Spacer(Modifier.size(4.dp))
                Text(
                    "Achtung: Ähnliche Bilder sind nicht identisch. Vor dem Löschen am besten vergleichen.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun Toolbar(state: UiState, results: Results, vm: MainViewModel) {
    var menu by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (results.mode == ScanMode.EXACT) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TypeFilter.entries.forEach { f ->
                    FilterChip(
                        selected = state.filter == f,
                        onClick = { vm.setFilter(f) },
                        label = { Text(f.label) },
                    )
                }
            }
        }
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
        Text(
            "Tippe auf ein Vorschaubild, um es zu öffnen. Mit der Stecknadel behältst du genau diese Datei. " +
                "Über ⋮ kannst du einen Ordner schützen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GroupCard(
    group: DuplicateGroup,
    state: UiState,
    onToggle: (String) -> Unit,
    onKeepOnly: (String) -> Unit,
    onCompare: () -> Unit,
    onProtect: (String) -> Unit,
    onUnprotect: (String) -> Unit,
) {
    Card {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (group.type == MediaType.VIDEO) Icons.Filled.Movie else Icons.Filled.Image,
                    contentDescription = null,
                    Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (group.exact) "${group.files.size} identische Kopien · je ${formatBytes(group.size)}"
                    else "${group.files.size} ähnliche Bilder · ${similarityLabel(group.maxDistance)}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCompare) {
                    Icon(Icons.Filled.Compare, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Vergleichen")
                }
            }
            group.files.forEachIndexed { index, file ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                FileRow(
                    file = file,
                    showSize = !group.exact,
                    marked = file.path in state.selected,
                    isProtected = state.isProtected(file.path),
                    protectedRoot = state.settings.protectedFolders.firstOrNull {
                        file.path == it || file.path.startsWith("$it/")
                    },
                    onToggle = { onToggle(file.path) },
                    onKeepOnly = { onKeepOnly(file.path) },
                    onProtect = { onProtect(file.folder) },
                    onUnprotect = onUnprotect,
                )
            }
        }
    }
}

fun similarityLabel(distance: Int): String = when {
    distance == 0 -> "praktisch gleich"
    distance <= 4 -> "sehr ähnlich"
    distance <= 10 -> "ähnlich"
    else -> "entfernt ähnlich"
}

@Composable
fun MediaThumbnail(path: String, isVideo: Boolean, size: Dp, onClick: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(File(path))
                .size(256)
                .videoFrameMillis(1000)
                .build(),
            contentDescription = path.substringAfterLast('/'),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (isVideo) {
            Icon(
                Icons.Filled.PlayCircle,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun FileRow(
    file: MediaFile,
    showSize: Boolean,
    marked: Boolean,
    isProtected: Boolean,
    protectedRoot: String?,
    onToggle: () -> Unit,
    onKeepOnly: () -> Unit,
    onProtect: () -> Unit,
    onUnprotect: (String) -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val markedColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (marked) markedColor else Color.Transparent)
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MediaThumbnail(file.path, file.type == MediaType.VIDEO, 72.dp) { Storage.open(context, file.path) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                file.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
                formatDate(file.lastModified) + if (showSize) " · ${formatBytes(file.size)}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isProtected) {
                    Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(2.dp))
                }
                Text(
                    when {
                        isProtected -> "geschützt"
                        marked -> "wird gelöscht"
                        else -> "bleibt erhalten"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isProtected -> MaterialTheme.colorScheme.tertiary
                        marked -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isProtected) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = "Geschützt",
                    Modifier.padding(12.dp),
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            } else {
                Checkbox(checked = marked, onCheckedChange = { onToggle() })
            }
            IconButton(onClick = onKeepOnly) {
                Icon(Icons.Filled.PushPin, contentDescription = "Nur diese Datei behalten")
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Mehr")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Öffnen") },
                    leadingIcon = { Icon(Icons.Filled.OpenInNew, contentDescription = null) },
                    onClick = {
                        menu = false
                        Storage.open(context, file.path)
                    },
                )
                if (protectedRoot != null) {
                    DropdownMenuItem(
                        text = { Text("Schutz aufheben (${prettyFolder(protectedRoot)})") },
                        leadingIcon = { Icon(Icons.Filled.LockOpen, contentDescription = null) },
                        onClick = {
                            menu = false
                            onUnprotect(protectedRoot)
                        },
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text("Diesen Ordner schützen") },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        onClick = {
                            menu = false
                            onProtect()
                        },
                    )
                }
            }
        }
    }
}

/** Zeigt "/storage/emulated/0/DCIM/Camera" als "Interner Speicher/DCIM/Camera". */
fun prettyFolder(folder: String): String {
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
fun DeleteBar(count: Int, bytes: Long, deleting: Boolean, trash: Boolean, onDelete: () -> Unit) {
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
                Text(if (trash) "In Papierkorb" else "Löschen")
            }
        }
    }
}

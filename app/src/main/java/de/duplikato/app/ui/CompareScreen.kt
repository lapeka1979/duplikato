package de.duplikato.app.ui

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import de.duplikato.app.MainViewModel
import de.duplikato.app.Storage
import de.duplikato.app.UiState
import de.duplikato.app.formatBytes
import de.duplikato.app.formatDate
import de.duplikato.core.DuplicateGroup
import de.duplikato.core.MediaFile
import de.duplikato.core.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CompareScreen(state: UiState, group: DuplicateGroup, vm: MainViewModel) {
    var leftIndex by remember(group.id) { mutableIntStateOf(0) }
    var rightIndex by remember(group.id) { mutableIntStateOf(1) }
    var fullscreen by remember { mutableStateOf<MediaFile?>(null) }
    val files = group.files
    val left = files.getOrElse(leftIndex) { files.first() }
    val right = files.getOrElse(rightIndex) { files.last() }

    Column(Modifier.fillMaxSize()) {
        Card(
            Modifier.fillMaxWidth().padding(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (group.exact) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.tertiaryContainer,
            ),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Verified, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (group.exact) "Byte für Byte identisch (Prüfsumme und Byte-Vergleich bestätigt)"
                    else "Ähnlich, aber nicht identisch: ${similarityLabel(group.maxDistance)}. Achte auf Qualität und Ausschnitt.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val landscape = maxWidth > maxHeight
            val pane: @Composable (Modifier, MediaFile, Int, (Int) -> Unit) -> Unit = { mod, file, index, onPick ->
                ComparePane(
                    modifier = mod,
                    files = files,
                    file = file,
                    index = index,
                    onPick = onPick,
                    marked = file.path in state.selected,
                    isProtected = state.isProtected(file.path),
                    onToggle = { vm.toggle(group, file.path) },
                    onFullscreen = { fullscreen = file },
                )
            }
            if (landscape) {
                Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pane(Modifier.weight(1f), left, leftIndex) { leftIndex = it }
                    pane(Modifier.weight(1f), right, rightIndex) { rightIndex = it }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pane(Modifier.weight(1f), left, leftIndex) { leftIndex = it }
                    pane(Modifier.weight(1f), right, rightIndex) { rightIndex = it }
                }
            }
        }

        val selected = files.filter { it.path in state.selected }
        Text(
            "Markierte Dateien löschst du über den Button unten in der Liste.",
            Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected.isNotEmpty()) {
            Text(
                "In dieser Gruppe markiert: ${selected.size} (${formatBytes(selected.sumOf { it.size })})",
                Modifier.padding(start = 12.dp, bottom = 12.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }

    fullscreen?.let { file ->
        FullscreenViewer(file) { fullscreen = null }
    }
}

@Composable
private fun ComparePane(
    modifier: Modifier,
    files: List<MediaFile>,
    file: MediaFile,
    index: Int,
    onPick: (Int) -> Unit,
    marked: Boolean,
    isProtected: Boolean,
    onToggle: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val resolution by produceState<String?>(null, file.path) {
        value = withContext(Dispatchers.IO) { Storage.resolution(file.path, file.type == MediaType.VIDEO) }
    }
    Card(
        modifier,
        colors = CardDefaults.cardColors(
            containerColor = if (marked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            if (files.size > 2) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    files.indices.forEach { i ->
                        FilterChip(selected = i == index, onClick = { onPick(i) }, label = { Text("${i + 1}") })
                    }
                }
            }
            MediaArea(file, onFullscreen)
            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                prettyFolder(file.folder),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(formatBytes(file.size), resolution, formatDate(file.lastModified)).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isProtected) {
                    Icon(Icons.Filled.Lock, contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(4.dp))
                    Text("Geschützt, wird nie gelöscht", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                } else {
                    OutlinedButton(onClick = onToggle) {
                        Text(if (marked) "Markierung entfernen" else "Zum Löschen markieren")
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.MediaArea(file: MediaFile, onFullscreen: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (file.type == MediaType.VIDEO) {
            key(file.path) { VideoPlayer(file.path, Modifier.fillMaxSize()) }
        } else {
            AsyncImage(
                model = ImageRequest.Builder(context).data(File(file.path)).size(1600).build(),
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().clickable(onClick = onFullscreen),
            )
        }
        FilledTonalIconButton(
            onClick = onFullscreen,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) { Icon(Icons.Filled.Fullscreen, contentDescription = "Vollbild") }
    }
}

/** Videowiedergabe mit Android-Steuerleiste (Play/Pause, Spulen). */
@Composable
fun VideoPlayer(path: String, modifier: Modifier = Modifier, autoPlay: Boolean = false) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VideoView(ctx).apply {
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                setVideoPath(path)
                setOnPreparedListener { mp ->
                    mp.isLooping = true
                    if (autoPlay) start() else seekTo(1)
                }
                view = this
            }
        },
    )
    DisposableEffect(path) {
        onDispose { view?.stopPlayback() }
    }
}

@Composable
private fun FullscreenViewer(file: MediaFile, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (file.type == MediaType.VIDEO) {
                VideoPlayer(file.path, Modifier.fillMaxSize().align(Alignment.Center), autoPlay = true)
            } else {
                ZoomableImage(file)
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
            ) { Icon(Icons.Filled.Close, contentDescription = "Schließen") }
            Text(
                file.path,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.5f)).padding(8.dp),
            )
        }
    }
}

/** Bild mit Zwei-Finger-Zoom; Doppeltippen setzt den Zoom zurück. */
@Composable
private fun ZoomableImage(file: MediaFile) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    AsyncImage(
        model = ImageRequest.Builder(context).data(File(file.path)).size(3000).build(),
        contentDescription = file.name,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) {
                        scale = 1f; offset = Offset.Zero
                    } else {
                        scale = 3f
                    }
                })
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

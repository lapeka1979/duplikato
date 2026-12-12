package de.duplikato.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.duplikato.app.Results
import de.duplikato.app.UiState
import de.duplikato.app.formatBytes
import de.duplikato.core.KeepRule
import de.duplikato.core.autoSelect
import de.duplikato.core.folderStats

/**
 * Zeigt, wie viel Speicher pro Ordner frei wird. Mit Auswahl: für die aktuelle Auswahl.
 * Ohne Auswahl: Vorschlag „Kamera-Ordner bevorzugen“ unter Beachtung geschützter Ordner.
 */
@Composable
fun StatsScreen(state: UiState, results: Results) {
    val useSelection = state.selected.isNotEmpty()
    val stats = remember(results, state.selected, state.settings.protectedFolders) {
        val sel = if (useSelection) state.selected
        else autoSelect(results.groups, KeepRule.CAMERA_FOLDER, state.protectedFolders)
        folderStats(results.groups, sel)
    }
    val total = stats.sumOf { it.bytes }
    val max = stats.maxOfOrNull { it.bytes } ?: 1L
    val protectedCount = results.groups.flatMap { it.files }.distinctBy { it.path }.count { state.isProtected(it.path) }

    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        "${formatBytes(total)} in ${stats.sumOf { it.files }} Dateien",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (useSelection) "So viel wird durch deine aktuelle Auswahl frei, nach Ordnern."
                        else "Vorschlag „Kamera-Ordner bevorzugen“: so viel würde frei, nach Ordnern. " +
                            "Wähle Dateien aus, um deine eigene Auswahl zu sehen.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (protectedCount > 0) {
                        Text(
                            "$protectedCount Dateien in geschützten Ordnern sind ausgenommen.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        if (stats.isEmpty()) {
            item { Text("Nichts zum Freigeben.", Modifier.padding(16.dp)) }
        }
        items(stats, key = { it.folder }) { stat ->
            Card {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row {
                        Text(
                            prettyFolder(stat.folder),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(formatBytes(stat.bytes), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "${stat.files} Dateien · ${(stat.bytes * 100 / total.coerceAtLeast(1))} %",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            Modifier.fillMaxHeight()
                                .fillMaxWidth((stat.bytes.toFloat() / max).coerceIn(0.02f, 1f))
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

package de.duplikato.core

/**
 * Regeln für die automatische Auswahl. Jede Regel bestimmt, welche Datei einer Gruppe
 * BEHALTEN wird; alle anderen werden zum Löschen markiert. Es bleibt immer genau eine
 * Datei pro Gruppe übrig.
 */
enum class KeepRule(val label: String) {
    OLDEST("Älteste behalten"),
    NEWEST("Neueste behalten"),
    CAMERA_FOLDER("Kamera-Ordner (DCIM) bevorzugen"),
    SHORTEST_PATH("Kürzesten Pfad behalten"),
    ;

    fun pickKeeper(files: List<MediaFile>): MediaFile = when (this) {
        OLDEST -> files.minWith(compareBy<MediaFile> { it.lastModified }.thenBy { it.path.length })
        NEWEST -> files.maxWith(compareBy<MediaFile> { it.lastModified }.thenByDescending { it.path.length })
        CAMERA_FOLDER -> files.minWith(
            compareBy<MediaFile> { cameraRank(it.path) }
                .thenBy { it.lastModified }
                .thenBy { it.path.length }
        )
        SHORTEST_PATH -> files.minWith(compareBy<MediaFile> { it.path.length }.thenBy { it.lastModified })
    }

    companion object {
        /** Niedriger Rang = eher behalten. */
        fun cameraRank(path: String): Int {
            val p = path.lowercase()
            return when {
                p.contains("/dcim/camera/") -> 0
                p.contains("/dcim/") -> 1
                p.contains("/pictures/") || p.contains("/movies/") -> 2
                p.contains("/download") || p.contains("whatsapp") || p.contains("telegram") -> 4
                else -> 3
            }
        }
    }
}

/** Liefert die Pfade, die nach der Regel gelöscht werden sollen. */
fun autoSelect(groups: List<DuplicateGroup>, rule: KeepRule): Set<String> =
    groups.flatMapTo(HashSet()) { group ->
        val keeper = rule.pickKeeper(group.files)
        group.files.filter { it.path != keeper.path }.map { it.path }
    }

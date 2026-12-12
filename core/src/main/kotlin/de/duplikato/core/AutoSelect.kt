package de.duplikato.core

/**
 * Regeln für die automatische Auswahl. Jede Regel bestimmt, welche Datei einer Gruppe
 * BEHALTEN wird; alle anderen werden zum Löschen markiert. Es bleibt immer mindestens eine
 * Datei pro Gruppe übrig.
 */
enum class KeepRule(val label: String) {
    OLDEST("Älteste behalten"),
    NEWEST("Neueste behalten"),
    CAMERA_FOLDER("Kamera-Ordner (DCIM) bevorzugen"),
    LARGEST("Größte Datei (beste Qualität) behalten"),
    SHORTEST_PATH("Kürzesten Pfad behalten"),
    ;

    fun pickKeeper(files: List<MediaFile>): MediaFile = when (this) {
        OLDEST -> files.minWith(compareBy<MediaFile> { it.lastModified }.thenBy { it.path.length })
        NEWEST -> files.maxWith(compareBy<MediaFile> { it.lastModified }.thenByDescending { it.path.length })
        CAMERA_FOLDER -> files.minWith(
            compareBy<MediaFile> { cameraRank(it.path) }
                .thenByDescending { it.size }
                .thenBy { it.lastModified }
                .thenBy { it.path.length }
        )
        LARGEST -> files.minWith(
            compareByDescending<MediaFile> { it.size }.thenBy { cameraRank(it.path) }.thenBy { it.lastModified }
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

/** Geschützte Ordner: Dateien darin werden verglichen und angezeigt, aber nie gelöscht. */
class ProtectedFolders(folders: Collection<String>) {
    private val prefixes = folders.map { it.trimEnd('/') }.filter { it.isNotEmpty() }

    fun isProtected(path: String): Boolean = prefixes.any { path == it || path.startsWith("$it/") }

    companion object {
        val NONE = ProtectedFolders(emptyList())
    }
}

/**
 * Liefert die Pfade, die nach der Regel gelöscht werden sollen. Liegt eine Kopie in einem
 * geschützten Ordner, bleibt diese erhalten, und alle ungeschützten Kopien werden vorgeschlagen.
 */
fun autoSelect(
    groups: List<DuplicateGroup>,
    rule: KeepRule,
    protectedFolders: ProtectedFolders = ProtectedFolders.NONE,
): Set<String> =
    groups.flatMapTo(HashSet()) { group ->
        val unprotected = group.files.filter { !protectedFolders.isProtected(it.path) }
        if (unprotected.size < group.files.size) {
            unprotected.map { it.path }
        } else {
            val keeper = rule.pickKeeper(group.files)
            group.files.filter { it.path != keeper.path }.map { it.path }
        }
    }

/** Wie viel Speicher pro Ordner frei würde. */
data class FolderStat(val folder: String, val files: Int, val bytes: Long)

/** Fasst die zum Löschen markierten Dateien nach Ordner zusammen, größte zuerst. */
fun folderStats(groups: List<DuplicateGroup>, selected: Set<String>): List<FolderStat> =
    groups.asSequence()
        .flatMap { it.files.asSequence() }
        .filter { it.path in selected }
        .distinctBy { it.path }
        .groupBy { it.folder }
        .map { (folder, files) -> FolderStat(folder, files.size, files.sumOf { it.size }) }
        .sortedByDescending { it.bytes }

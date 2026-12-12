package de.duplikato.core

import java.io.File

/** Durchsucht Verzeichnisse rekursiv nach Bildern und Videos. */
class MediaScanner(private val options: ScanOptions = ScanOptions()) {

    fun collect(
        roots: List<File>,
        onProgress: (ScanProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): List<MediaFile> {
        val result = mutableListOf<MediaFile>()
        val seenFiles = HashSet<String>()
        val seenDirs = HashSet<String>()
        val stack = ArrayDeque<File>()
        roots.filter { it.isDirectory }.forEach { stack.addLast(it) }

        while (stack.isNotEmpty()) {
            if (isCancelled()) throw ScanCancelledException()
            val dir = stack.removeLast()
            val canonicalDir = runCatching { dir.canonicalPath }.getOrNull() ?: continue
            // Symlinks und doppelt eingehängte Speicher nur einmal durchsuchen.
            if (!seenDirs.add(canonicalDir)) continue
            if (isExcludedDir(canonicalDir)) continue

            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (!options.includeHidden && child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    stack.addLast(child)
                    continue
                }
                val type = mediaTypeOf(child.name) ?: continue
                if (type == MediaType.IMAGE && !options.includeImages) continue
                if (type == MediaType.VIDEO && !options.includeVideos) continue
                val size = child.length()
                if (size < options.minSizeBytes || size <= 0) continue
                // Dieselbe physische Datei unter zwei Pfaden ist kein Duplikat.
                val canonical = runCatching { child.canonicalPath }.getOrNull() ?: continue
                if (!seenFiles.add(canonical)) continue
                result += MediaFile(canonical, size, child.lastModified(), type)
                if (result.size % 200 == 0) {
                    onProgress(ScanProgress(ScanPhase.COLLECTING, result.size, 0, canonical))
                }
            }
        }
        onProgress(ScanProgress(ScanPhase.COLLECTING, result.size, result.size))
        return result
    }

    private fun isExcludedDir(path: String): Boolean {
        val p = path.lowercase()
        // App-private Ordner sind ohnehin gesperrt; der Papierkorb von Galerie-Apps wird übersprungen.
        return p.endsWith("/android/data") || p.endsWith("/android/obb") ||
            p.contains("/.trash") || p.contains("/.thumbnails") ||
            p.endsWith("/" + TrashStore.DIR_NAME.lowercase())
    }

    companion object {
        val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "tif", "tiff",
            "dng", "raw", "cr2", "nef", "arw", "avif",
        )
        val VIDEO_EXTENSIONS = setOf(
            "mp4", "m4v", "mov", "3gp", "3g2", "mkv", "webm", "avi", "wmv", "flv", "mts", "m2ts", "ts",
        )

        fun mediaTypeOf(name: String): MediaType? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                in IMAGE_EXTENSIONS -> MediaType.IMAGE
                in VIDEO_EXTENSIONS -> MediaType.VIDEO
                else -> null
            }
        }
    }
}

package de.duplikato.core

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Art einer Mediendatei. */
enum class MediaType { IMAGE, VIDEO }

/** Eine gefundene Mediendatei. */
data class MediaFile(
    val path: String,
    val size: Long,
    val lastModified: Long,
    val type: MediaType,
) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/', "")
}

/**
 * Eine Gruppe zusammengehöriger Dateien. Bei [exact] = true sind alle Dateien Byte für Byte
 * identisch; sonst handelt es sich um ähnliche Bilder (siehe [SimilarFinder]).
 */
data class DuplicateGroup(
    val id: String,
    val files: List<MediaFile>,
    val exact: Boolean = true,
    /** Größter Bildabstand innerhalb der Gruppe (nur bei ähnlichen Bildern). */
    val maxDistance: Int = 0,
) {
    val type: MediaType get() = files.first().type
    val size: Long get() = files.first().size
    val totalBytes: Long get() = files.sumOf { it.size }
    /** Speicher, der frei wird, wenn nur die größte Datei behalten wird. */
    val wastedBytes: Long get() = totalBytes - files.maxOf { it.size }
}

/** Phasen des Suchlaufs, für die Fortschrittsanzeige. */
enum class ScanPhase { COLLECTING, QUICK_CHECK, FULL_HASH, BYTE_COMPARE, SIMILAR_HASH, SIMILAR_GROUP, DONE }

data class ScanProgress(
    val phase: ScanPhase,
    val processed: Int,
    val total: Int,
    val currentPath: String? = null,
    val bytesProcessed: Long = 0,
    val bytesTotal: Long = 0,
)

class ScanCancelledException : RuntimeException("Suche abgebrochen")

/** Optionen für den Suchlauf. */
data class ScanOptions(
    val includeImages: Boolean = true,
    val includeVideos: Boolean = true,
    val includeHidden: Boolean = false,
    val minSizeBytes: Long = 1,
)

/**
 * Findet exakte Duplikate in mehreren Stufen, damit auch große Mediatheken schnell gehen:
 *
 * 1. Gruppieren nach Dateigröße. Dateien mit einzigartiger Größe können keine Duplikate haben.
 * 2. Schnelltest: SHA-256 über Anfang, Mitte und Ende (je 64 KiB).
 * 3. SHA-256 über die komplette Datei.
 * 4. Byte-für-Byte-Vergleich jeder Datei mit dem Referenzexemplar der Gruppe.
 *
 * Erst wenn alle vier Stufen übereinstimmen, gelten zwei Dateien als identisch.
 */
class DuplicateFinder(
    private val chunkSize: Int = 64 * 1024,
    private val bufferSize: Int = 1024 * 1024,
    /** Optionaler Cache für Prüfsummen. Der Byte-Vergleich läuft trotzdem immer. */
    private val cache: HashCache? = null,
) {

    fun findDuplicates(
        files: List<MediaFile>,
        onProgress: (ScanProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): List<DuplicateGroup> {
        // Stufe 1: nach Größe gruppieren (leere Dateien ignorieren).
        val sizeGroups = files.asSequence()
            .filter { it.size > 0 }
            .distinctBy { it.path }
            .groupBy { it.size }
            .values
            .filter { it.size > 1 }

        // Stufe 2: Schnelltest über Teil-Hash.
        val quickCandidates = sizeGroups.sumOf { it.size }
        var done = 0
        val afterQuick = mutableListOf<List<MediaFile>>()
        for (group in sizeGroups) {
            val byQuick = HashMap<String, MutableList<MediaFile>>()
            for (file in group) {
                checkCancelled(isCancelled)
                onProgress(ScanProgress(ScanPhase.QUICK_CHECK, done, quickCandidates, file.path))
                val hash = cached(file, HashCache.PARTIAL) { safe { partialHash(File(file.path)) } }
                if (hash != null) byQuick.getOrPut(hash) { mutableListOf() }.add(file)
                done++
            }
            byQuick.values.filterTo(afterQuick) { it.size > 1 }
        }

        // Stufe 3: vollständiger SHA-256.
        val fullCandidates = afterQuick.sumOf { it.size }
        val bytesTotal = afterQuick.sumOf { g -> g.sumOf { it.size } }
        var bytesDone = 0L
        done = 0
        val afterFull = mutableListOf<Pair<String, List<MediaFile>>>()
        for (group in afterQuick) {
            val byFull = HashMap<String, MutableList<MediaFile>>()
            for (file in group) {
                checkCancelled(isCancelled)
                onProgress(
                    ScanProgress(ScanPhase.FULL_HASH, done, fullCandidates, file.path, bytesDone, bytesTotal)
                )
                val hash = cached(file, HashCache.FULL) {
                    safe {
                        fullHash(File(file.path), isCancelled) { read ->
                            onProgress(
                                ScanProgress(
                                    ScanPhase.FULL_HASH, done, fullCandidates, file.path,
                                    bytesDone + read, bytesTotal,
                                )
                            )
                        }
                    }
                }
                if (hash != null) byFull.getOrPut(hash) { mutableListOf() }.add(file)
                bytesDone += file.size
                done++
            }
            byFull.filter { it.value.size > 1 }.forEach { (h, list) -> afterFull += h to list }
        }

        // Stufe 4: Byte-für-Byte-Vergleich.
        val compareTotal = afterFull.sumOf { it.second.size - 1 }
        done = 0
        val result = mutableListOf<DuplicateGroup>()
        for ((hash, group) in afterFull) {
            val clusters = mutableListOf<MutableList<MediaFile>>()
            for (file in group) {
                checkCancelled(isCancelled)
                val match = clusters.firstOrNull { cluster ->
                    safe { contentEquals(File(cluster.first().path), File(file.path), isCancelled) } == true
                }
                if (match != null) {
                    onProgress(ScanProgress(ScanPhase.BYTE_COMPARE, done, compareTotal, file.path))
                    match += file
                    done++
                } else {
                    clusters += mutableListOf(file)
                }
            }
            clusters.filter { it.size > 1 }.forEach { cluster ->
                result += DuplicateGroup("$hash-${cluster.first().path}", cluster.sortedBy { it.path })
            }
        }

        onProgress(ScanProgress(ScanPhase.DONE, result.size, result.size))
        return result.sortedByDescending { it.wastedBytes }
    }

    private inline fun cached(file: MediaFile, kind: String, compute: () -> String?): String? {
        cache?.get(file, kind)?.let { return it }
        val value = compute() ?: return null
        cache?.put(file, kind, value)
        return value
    }

    /** SHA-256 über Anfang, Mitte und Ende der Datei. Kleine Dateien werden komplett gelesen. */
    fun partialHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            val buffer = ByteArray(chunkSize)
            if (length <= chunkSize * 3L) {
                var read: Int
                while (raf.read(buffer).also { read = it } > 0) digest.update(buffer, 0, read)
            } else {
                for (offset in longArrayOf(0, length / 2 - chunkSize / 2, length - chunkSize)) {
                    raf.seek(offset)
                    raf.readFully(buffer)
                    digest.update(buffer)
                }
            }
        }
        return digest.digest().toHex()
    }

    /** SHA-256 über die komplette Datei. */
    fun fullHash(
        file: File,
        isCancelled: () -> Boolean = { false },
        onBytes: (Long) -> Unit = {},
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(bufferSize)
            var total = 0L
            var read: Int
            while (input.read(buffer).also { read = it } > 0) {
                digest.update(buffer, 0, read)
                total += read
                onBytes(total)
                checkCancelled(isCancelled)
            }
        }
        return digest.digest().toHex()
    }

    /** Vergleicht zwei Dateien Byte für Byte. */
    fun contentEquals(a: File, b: File, isCancelled: () -> Boolean = { false }): Boolean {
        if (a.length() != b.length()) return false
        if (a.canonicalPath == b.canonicalPath) return false // dieselbe Datei, kein Duplikat
        FileInputStream(a).use { ia ->
            FileInputStream(b).use { ib ->
                val ba = ByteArray(bufferSize)
                val bb = ByteArray(bufferSize)
                while (true) {
                    checkCancelled(isCancelled)
                    val ra = readFully(ia, ba)
                    val rb = readFully(ib, bb)
                    if (ra != rb) return false
                    if (ra <= 0) return true
                    if (!ba.contentEqualsRange(bb, ra)) return false
                }
            }
        }
    }

    private fun readFully(input: FileInputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val r = input.read(buffer, total, buffer.size - total)
            if (r < 0) break
            total += r
        }
        return if (total == 0) -1 else total
    }

    private fun ByteArray.contentEqualsRange(other: ByteArray, length: Int): Boolean {
        for (i in 0 until length) if (this[i] != other[i]) return false
        return true
    }

    private fun checkCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw ScanCancelledException()
    }

    /** Nicht lesbare Dateien werden übersprungen statt den ganzen Lauf abzubrechen. */
    private inline fun <T> safe(block: () -> T): T? = try {
        block()
    } catch (e: ScanCancelledException) {
        throw e
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }
}

private fun ByteArray.toHex(): String {
    val chars = "0123456789abcdef"
    val sb = StringBuilder(size * 2)
    for (b in this) {
        val v = b.toInt() and 0xff
        sb.append(chars[v ushr 4]).append(chars[v and 0x0f])
    }
    return sb.toString()
}

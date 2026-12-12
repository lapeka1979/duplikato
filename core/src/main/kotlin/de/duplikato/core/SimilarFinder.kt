package de.duplikato.core

/**
 * Findet ähnliche Bilder über einen 64-Bit-Differenz-Hash (dHash): Das Bild wird auf 9×8
 * Graustufen-Pixel verkleinert, und für jedes Pixelpaar wird gemerkt, ob es nach rechts heller
 * oder dunkler wird. Verkleinerte, neu komprimierte oder leicht bearbeitete Kopien haben fast
 * denselben Hash. Der Abstand ist die Zahl unterschiedlicher Bits (0 = praktisch gleich).
 *
 * Das Laden der Pixel übernimmt die Plattform (Android), damit dieser Teil testbar bleibt.
 */
class SimilarFinder(
    /** Maximaler Bitabstand, ab dem Bilder als ähnlich gelten (0..64). */
    private val threshold: Int,
    private val cache: HashCache? = null,
) {

    fun findSimilar(
        files: List<MediaFile>,
        /** Liefert 72 Graustufenwerte (9 Spalten × 8 Zeilen) oder null, wenn das Bild nicht lesbar ist. */
        loadPixels: (MediaFile) -> IntArray?,
        onProgress: (ScanProgress) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): List<DuplicateGroup> {
        val images = files.filter { it.type == MediaType.IMAGE }
        val hashes = ArrayList<Pair<MediaFile, Long>>(images.size)
        images.forEachIndexed { i, file ->
            if (isCancelled()) throw ScanCancelledException()
            onProgress(ScanProgress(ScanPhase.SIMILAR_HASH, i, images.size, file.path))
            val cached = cache?.get(file, HashCache.DHASH)?.toULongOrNull(16)?.toLong()
            val hash = cached ?: runCatching { loadPixels(file) }.getOrNull()?.let { dHash(it) }?.also {
                cache?.put(file, HashCache.DHASH, it.toULong().toString(16))
            }
            if (hash != null) hashes += file to hash
        }

        // Cluster um Repräsentanten bilden. Ein Bild kommt nur in eine Gruppe, wenn es dem
        // ersten Bild der Gruppe ähnlich ist. So entstehen keine Ketten A~B~C mit A≁C.
        val clusters = mutableListOf<MutableList<Pair<MediaFile, Long>>>()
        hashes.sortedBy { it.first.path }.forEachIndexed { i, entry ->
            if (isCancelled()) throw ScanCancelledException()
            if (i % 200 == 0) onProgress(ScanProgress(ScanPhase.SIMILAR_GROUP, i, hashes.size))
            val match = clusters.firstOrNull { distance(it.first().second, entry.second) <= threshold }
            if (match != null) match += entry else clusters += mutableListOf(entry)
        }

        return clusters.filter { it.size > 1 }.map { cluster ->
            val rep = cluster.first().second
            DuplicateGroup(
                id = "sim-${cluster.first().first.path}",
                files = cluster.map { it.first },
                exact = false,
                maxDistance = cluster.maxOf { distance(rep, it.second) },
            )
        }.sortedByDescending { it.wastedBytes }
    }

    companion object {
        fun dHash(pixels: IntArray): Long {
            require(pixels.size == 72) { "Erwartet 9×8 Pixel" }
            var hash = 0L
            var bit = 0
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    if (pixels[y * 9 + x] > pixels[y * 9 + x + 1]) hash = hash or (1L shl bit)
                    bit++
                }
            }
            return hash
        }

        fun distance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
    }
}

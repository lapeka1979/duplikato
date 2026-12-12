package de.duplikato.core

import java.io.File

/** Ein Eintrag im Papierkorb. */
data class TrashItem(
    val id: String,
    val originalPath: String,
    val trashPath: String,
    val size: Long,
    val deletedAt: Long,
) {
    val name: String get() = originalPath.substringAfterLast('/')
    val type: MediaType? get() = MediaScanner.mediaTypeOf(name)
}

/**
 * Papierkorb: Dateien werden in einen versteckten Ordner auf demselben Speicher verschoben
 * (schnell, ohne Kopieren) und können innerhalb der Aufbewahrungszeit wiederhergestellt werden.
 * Die Liste der Einträge liegt in [indexFile].
 */
class TrashStore(
    private val indexFile: File,
    /** Liefert für eine Datei die Wurzel ihres Speichers (interner Speicher oder SD-Karte). */
    private val volumeRootOf: (File) -> File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val items = LinkedHashMap<String, TrashItem>()

    init {
        load()
    }

    @Synchronized
    fun list(): List<TrashItem> = items.values.sortedByDescending { it.deletedAt }

    val totalBytes: Long @Synchronized get() = items.values.sumOf { it.size }

    /** Verschiebt eine Datei in den Papierkorb. Liefert den Eintrag oder null bei Fehler. */
    @Synchronized
    fun moveToTrash(path: String): TrashItem? {
        val source = File(path)
        if (!source.isFile) return null
        val dir = File(volumeRootOf(source), DIR_NAME)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        File(dir, ".nomedia").takeIf { !it.exists() }?.createNewFile()

        val id = "${now()}-${(path.hashCode().toLong() and 0xffffffffL)}-${items.size}"
        val target = File(dir, "$id-${source.name}")
        val size = source.length()
        if (!move(source, target)) return null
        val item = TrashItem(id, path, target.path, size, now())
        items[id] = item
        save()
        return item
    }

    /** Stellt eine Datei am ursprünglichen Ort wieder her. */
    @Synchronized
    fun restore(id: String): Boolean {
        val item = items[id] ?: return false
        val target = uniqueTarget(File(item.originalPath))
        target.parentFile?.mkdirs()
        if (!move(File(item.trashPath), target)) return false
        items.remove(id)
        save()
        return true
    }

    @Synchronized
    fun deleteForever(id: String): Boolean {
        val item = items[id] ?: return false
        val f = File(item.trashPath)
        if (f.exists() && !f.delete()) return false
        items.remove(id)
        save()
        return true
    }

    @Synchronized
    fun empty(): Int = items.keys.toList().count { deleteForever(it) }

    /** Löscht Einträge, die älter als [retentionDays] sind. Fehlende Dateien werden ausgetragen. */
    @Synchronized
    fun purgeExpired(retentionDays: Int): Int {
        val limit = now() - retentionDays * DAY_MS
        var purged = 0
        for (item in items.values.toList()) {
            val f = File(item.trashPath)
            if (!f.exists()) {
                items.remove(item.id)
            } else if (item.deletedAt < limit && f.delete()) {
                items.remove(item.id)
                purged++
            }
        }
        save()
        return purged
    }

    fun daysLeft(item: TrashItem, retentionDays: Int): Int {
        val left = item.deletedAt + retentionDays * DAY_MS - now()
        return ((left + DAY_MS - 1) / DAY_MS).toInt().coerceAtLeast(0)
    }

    private fun uniqueTarget(original: File): File {
        if (!original.exists()) return original
        val base = original.nameWithoutExtension
        val ext = original.extension.let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (true) {
            val f = File(original.parentFile, "$base ($i)$ext")
            if (!f.exists()) return f
            i++
        }
    }

    private fun move(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        // Anderer Speicher: kopieren, prüfen, dann Original löschen.
        return try {
            from.copyTo(to, overwrite = false)
            if (to.length() == from.length()) {
                from.delete()
                true
            } else {
                to.delete()
                false
            }
        } catch (e: Exception) {
            to.delete()
            false
        }
    }

    private fun load() {
        if (!indexFile.exists()) return
        runCatching {
            indexFile.forEachLine { line ->
                val p = line.split('\t')
                if (p.size == 5) {
                    val item = TrashItem(p[0], p[1], p[2], p[3].toLong(), p[4].toLong())
                    items[item.id] = item
                }
            }
        }
    }

    private fun save() {
        indexFile.parentFile?.mkdirs()
        val tmp = File(indexFile.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            for (i in items.values) {
                w.write("${i.id}\t${i.originalPath}\t${i.trashPath}\t${i.size}\t${i.deletedAt}\n")
            }
        }
        if (!tmp.renameTo(indexFile)) {
            indexFile.delete()
            tmp.renameTo(indexFile)
        }
    }

    companion object {
        const val DIR_NAME = ".Duplikato-Papierkorb"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}

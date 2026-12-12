package de.duplikato.core

import java.io.File

/**
 * Merkt sich berechnete Prüfsummen. Ein Eintrag gilt nur, solange Pfad, Größe und
 * Änderungszeit der Datei gleich bleiben. Geänderte Dateien werden also neu berechnet.
 */
interface HashCache {
    fun get(file: MediaFile, kind: String): String?
    fun put(file: MediaFile, kind: String, value: String)

    companion object {
        const val PARTIAL = "p"
        const val FULL = "f"
        const val DHASH = "d"
    }
}

/** Einfacher Cache als Textdatei (eine Zeile pro Eintrag, Tab-getrennt). */
class FileHashCache(private val file: File) : HashCache {
    private val entries = HashMap<String, String>()
    private var dirty = false

    init {
        load()
    }

    private fun key(f: MediaFile, kind: String) = "$kind\t${f.size}\t${f.lastModified}\t${f.path}"

    @Synchronized
    override fun get(file: MediaFile, kind: String): String? = entries[key(file, kind)]

    @Synchronized
    override fun put(file: MediaFile, kind: String, value: String) {
        if (entries.put(key(file, kind), value) != value) dirty = true
    }

    val size: Int @Synchronized get() = entries.size

    private fun load() {
        if (!file.exists()) return
        runCatching {
            file.forEachLine { line ->
                val i = line.lastIndexOf('\t')
                if (i > 0) entries[line.substring(0, i)] = line.substring(i + 1)
            }
        }
    }

    /** Entfernt Einträge für Dateien, die es nicht mehr gibt, und speichert. */
    @Synchronized
    fun save(existingPaths: Set<String>? = null) {
        if (existingPaths != null) {
            val before = entries.size
            entries.keys.retainAll { k -> k.substringAfter('\t').substringAfter('\t').substringAfter('\t') in existingPaths }
            if (entries.size != before) dirty = true
        }
        if (!dirty) return
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            for ((k, v) in entries) {
                w.write(k); w.write("\t"); w.write(v); w.write("\n")
            }
        }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        dirty = false
    }

    @Synchronized
    fun clear() {
        entries.clear()
        file.delete()
        dirty = false
    }
}

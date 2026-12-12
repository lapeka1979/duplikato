package de.duplikato.core

import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeaturesTest {
    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("duplikato-f").toFile()
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun write(rel: String, bytes: ByteArray, mtime: Long = 1_000_000L): File =
        File(root, rel).apply {
            parentFile.mkdirs()
            writeBytes(bytes)
            setLastModified(mtime)
        }

    private fun media(path: String, size: Long = 100, mtime: Long = 0, type: MediaType = MediaType.IMAGE) =
        MediaFile(path, size, mtime, type)

    // ---------- Cache ----------

    private class CountingCache : HashCache {
        val map = HashMap<String, String>()
        var hits = 0
        override fun get(file: MediaFile, kind: String) = map["$kind${file.path}${file.size}${file.lastModified}"]?.also { hits++ }
        override fun put(file: MediaFile, kind: String, value: String) {
            map["$kind${file.path}${file.size}${file.lastModified}"] = value
        }
    }

    @Test
    fun cacheIsUsedOnSecondScanAndResultStaysTheSame() {
        val data = Random(1).nextBytes(20_000)
        write("a.jpg", data); write("b.jpg", data)
        val cache = CountingCache()
        val files = MediaScanner().collect(listOf(root))
        val first = DuplicateFinder(cache = cache).findDuplicates(files)
        assertEquals(0, cache.hits)
        val second = DuplicateFinder(cache = cache).findDuplicates(files)
        assertTrue(cache.hits >= 4)
        assertEquals(first.map { it.files }, second.map { it.files })
    }

    @Test
    fun staleCacheCannotCauseFalseDuplicate() {
        // Ein manipulierter Cache behauptet gleiche Prüfsummen. Der Byte-Vergleich muss das abfangen.
        val a = Random(2).nextBytes(5_000)
        val b = Random(3).nextBytes(5_000)
        write("a.jpg", a); write("b.jpg", b)
        val files = MediaScanner().collect(listOf(root))
        val liar = object : HashCache {
            override fun get(file: MediaFile, kind: String) = "same"
            override fun put(file: MediaFile, kind: String, value: String) {}
        }
        assertTrue(DuplicateFinder(cache = liar).findDuplicates(files).isEmpty())
    }

    @Test
    fun fileCachePersistsAndInvalidatesOnChange() {
        val f = File(root, "cache.tsv")
        val m = media("/x/a.jpg", 10, 5)
        FileHashCache(f).apply { put(m, HashCache.FULL, "abc"); save() }
        val reloaded = FileHashCache(f)
        assertEquals("abc", reloaded.get(m, HashCache.FULL))
        assertNull(reloaded.get(m.copy(lastModified = 6), HashCache.FULL))
        reloaded.save(existingPaths = emptySet())
        assertNull(FileHashCache(f).get(m, HashCache.FULL))
    }

    // ---------- Ähnliche Bilder ----------

    private fun gradient(seed: Int, noise: Int = 0): IntArray {
        val r = Random(seed)
        val base = IntArray(72) { r.nextInt(256) }
        return base
    }

    @Test
    fun similarImagesAreGroupedAndDifferentOnesNot() {
        val a = gradient(1)
        val aSlightlyChanged = a.copyOf().also { it[0] = (it[0] + 3).coerceAtMost(255) } // fast gleich
        val other = gradient(99)
        val pixels = mapOf("/p/a.jpg" to a, "/p/a_klein.jpg" to aSlightlyChanged, "/p/anders.jpg" to other)
        val files = listOf(media("/p/a.jpg", 5000), media("/p/a_klein.jpg", 800), media("/p/anders.jpg", 4000))
        val groups = SimilarFinder(threshold = 6).findSimilar(files, { pixels[it.path] })
        assertEquals(1, groups.size)
        assertFalse(groups[0].exact)
        assertEquals(setOf("/p/a.jpg", "/p/a_klein.jpg"), groups[0].files.map { it.path }.toSet())
        assertEquals(800L, groups[0].wastedBytes)
        assertEquals("/p/a.jpg", KeepRule.LARGEST.pickKeeper(groups[0].files).path)
    }

    @Test
    fun dHashDistanceIsZeroForSameImage() {
        val p = gradient(5)
        assertEquals(0, SimilarFinder.distance(SimilarFinder.dHash(p), SimilarFinder.dHash(p.copyOf())))
    }

    @Test
    fun similarSkipsVideosAndUnreadableImages() {
        val files = listOf(media("/v.mp4", type = MediaType.VIDEO), media("/broken.jpg"), media("/ok.jpg"))
        val groups = SimilarFinder(threshold = 64).findSimilar(files, { if (it.path == "/ok.jpg") gradient(1) else null })
        assertTrue(groups.isEmpty())
    }

    // ---------- Geschützte Ordner ----------

    @Test
    fun protectedFilesAreNeverAutoSelected() {
        val group = DuplicateGroup(
            "g",
            listOf(
                media("/s/DCIM/Camera/a.jpg", mtime = 1),
                media("/s/Wichtig/a.jpg", mtime = 5),
                media("/s/Download/a.jpg", mtime = 9),
            ),
        )
        val prot = ProtectedFolders(listOf("/s/Wichtig"))
        val sel = autoSelect(listOf(group), KeepRule.CAMERA_FOLDER, prot)
        assertEquals(setOf("/s/DCIM/Camera/a.jpg", "/s/Download/a.jpg"), sel)
        assertFalse(prot.isProtected("/s/WichtigNicht/a.jpg"))
        assertTrue(prot.isProtected("/s/Wichtig/Unterordner/a.jpg"))
    }

    @Test
    fun allProtectedMeansNothingSelected() {
        val group = DuplicateGroup("g", listOf(media("/s/W/a.jpg"), media("/s/W/b.jpg")))
        assertTrue(autoSelect(listOf(group), KeepRule.OLDEST, ProtectedFolders(listOf("/s/W"))).isEmpty())
    }

    // ---------- Statistik ----------

    @Test
    fun folderStatsSumSelectedFilesPerFolder() {
        val g1 = DuplicateGroup("1", listOf(media("/s/DCIM/a.jpg", 100), media("/s/WA/a.jpg", 100)))
        val g2 = DuplicateGroup("2", listOf(media("/s/DCIM/b.jpg", 50), media("/s/WA/b.jpg", 50), media("/s/DL/b.jpg", 50)))
        val stats = folderStats(listOf(g1, g2), setOf("/s/WA/a.jpg", "/s/WA/b.jpg", "/s/DL/b.jpg"))
        assertEquals(listOf(FolderStat("/s/WA", 2, 150), FolderStat("/s/DL", 1, 50)), stats)
    }

    // ---------- Papierkorb ----------

    @Test
    fun trashMoveRestoreAndPurge() {
        var clock = 1_000_000_000L
        val photo = write("DCIM/a.jpg", Random(7).nextBytes(1000))
        val trash = TrashStore(File(root, "trash.tsv"), { root }, { clock })

        val item = assertNotNull(trash.moveToTrash(photo.path))
        assertFalse(photo.exists())
        assertTrue(File(item.trashPath).exists())
        assertTrue(File(root, TrashStore.DIR_NAME + "/.nomedia").exists())
        assertEquals(30, trash.daysLeft(item, 30))

        // Index wird gespeichert und wieder geladen.
        val reloaded = TrashStore(File(root, "trash.tsv"), { root }, { clock })
        assertEquals(1, reloaded.list().size)
        assertTrue(reloaded.restore(item.id))
        assertTrue(photo.exists())
        assertTrue(reloaded.list().isEmpty())

        // Nach Ablauf der Aufbewahrungszeit endgültig gelöscht.
        val item2 = assertNotNull(reloaded.moveToTrash(photo.path))
        clock += 31 * TrashStore.DAY_MS
        assertEquals(1, reloaded.purgeExpired(30))
        assertFalse(File(item2.trashPath).exists())
    }

    @Test
    fun restoreDoesNotOverwriteExistingFile() {
        val photo = write("a.jpg", byteArrayOf(1, 2, 3))
        val trash = TrashStore(File(root, "t.tsv"), { root })
        val item = assertNotNull(trash.moveToTrash(photo.path))
        write("a.jpg", byteArrayOf(9)) // neue Datei am alten Ort
        assertTrue(trash.restore(item.id))
        assertEquals(1, File(root, "a.jpg").length())
        assertEquals(3, File(root, "a (1).jpg").length())
    }

    @Test
    fun scannerSkipsTrashFolder() {
        val data = Random(8).nextBytes(500)
        write("a.jpg", data)
        write(TrashStore.DIR_NAME + "/b.jpg", data)
        val files = MediaScanner(ScanOptions(includeHidden = true)).collect(listOf(root))
        assertEquals(1, files.size)
    }
}

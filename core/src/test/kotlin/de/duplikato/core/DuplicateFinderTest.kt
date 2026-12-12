package de.duplikato.core

import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DuplicateFinderTest {
    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("duplikato").toFile()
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

    private fun scan(options: ScanOptions = ScanOptions()): List<DuplicateGroup> {
        val files = MediaScanner(options).collect(listOf(root))
        return DuplicateFinder(chunkSize = 1024, bufferSize = 4096).findDuplicates(files)
    }

    @Test
    fun findsIdenticalFilesInDifferentFolders() {
        val data = Random(1).nextBytes(50_000)
        write("DCIM/Camera/a.jpg", data)
        write("WhatsApp/Images/b.jpg", data)
        write("Download/c.jpg", data)
        write("Pictures/unique.jpg", Random(2).nextBytes(50_000))

        val groups = scan()
        assertEquals(1, groups.size)
        assertEquals(3, groups[0].files.size)
        assertEquals(100_000L, groups[0].wastedBytes)
    }

    @Test
    fun sameSizeSameEdgesButDifferentMiddleIsNotDuplicate() {
        // Anfang, Mitte und Ende gleich, nur ein Byte dazwischen anders:
        // der Schnelltest passt, der vollständige Hash muss es trennen.
        val a = ByteArray(100_000) { (it % 251).toByte() }
        val b = a.copyOf().also { it[20_000] = (it[20_000] + 1).toByte() }
        write("x/a.png", a)
        write("y/b.png", b)
        assertTrue(scan().isEmpty())
    }

    @Test
    fun differentLastByteIsNotDuplicate() {
        val a = Random(3).nextBytes(10_000)
        val b = a.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        write("a.mp4", a)
        write("b.mp4", b)
        assertTrue(scan().isEmpty())
    }

    @Test
    fun ignoresNonMediaAndEmptyFiles() {
        val data = Random(4).nextBytes(2_000)
        write("a.txt", data)
        write("b.txt", data)
        write("e1.jpg", ByteArray(0))
        write("e2.jpg", ByteArray(0))
        assertTrue(scan().isEmpty())
    }

    @Test
    fun separatesImagesAndVideosByFilter() {
        val img = Random(5).nextBytes(3_000)
        val vid = Random(6).nextBytes(3_000)
        write("1.jpg", img); write("2.jpg", img)
        write("1.mp4", vid); write("2.mp4", vid)
        assertEquals(2, scan().size)
        assertEquals(MediaType.VIDEO, scan(ScanOptions(includeImages = false)).single().type)
    }

    @Test
    fun skipsHiddenFoldersByDefault() {
        val data = Random(7).nextBytes(3_000)
        write("a.jpg", data)
        write(".hidden/b.jpg", data)
        assertTrue(scan().isEmpty())
        assertEquals(1, scan(ScanOptions(includeHidden = true)).size)
    }

    @Test
    fun symlinkToSameFileIsNotADuplicate() {
        val data = Random(8).nextBytes(3_000)
        val real = write("real/a.jpg", data)
        val linkDir = File(root, "link").apply { mkdirs() }
        Files.createSymbolicLink(File(linkDir, "a.jpg").toPath(), real.toPath())
        assertTrue(scan().isEmpty())
    }

    @Test
    fun autoSelectKeepsExactlyOnePerGroup() {
        val data = Random(9).nextBytes(5_000)
        write("Download/x.jpg", data, mtime = 3_000_000)
        write("DCIM/Camera/x.jpg", data, mtime = 2_000_000)
        write("Pictures/old.jpg", data, mtime = 1_000_000)
        val groups = scan()

        val oldest = autoSelect(groups, KeepRule.OLDEST)
        assertEquals(2, oldest.size)
        assertTrue(oldest.none { it.endsWith("Pictures/old.jpg") })

        val camera = autoSelect(groups, KeepRule.CAMERA_FOLDER)
        assertTrue(camera.none { it.contains("DCIM/Camera") })

        val newest = autoSelect(groups, KeepRule.NEWEST)
        assertTrue(newest.none { it.endsWith("Download/x.jpg") })
    }

    @Test
    fun cancellationStopsScan() {
        val data = Random(10).nextBytes(3_000)
        write("a.jpg", data); write("b.jpg", data)
        val files = MediaScanner().collect(listOf(root))
        assertFailsWith<ScanCancelledException> {
            DuplicateFinder().findDuplicates(files, isCancelled = { true })
        }
    }

    @Test
    fun largeFilesUsePartialThenFullHash() {
        val data = Random(11).nextBytes(3_000_000)
        write("v1.mov", data); write("v2.mov", data)
        val phases = mutableSetOf<ScanPhase>()
        val files = MediaScanner().collect(listOf(root))
        val groups = DuplicateFinder().findDuplicates(files, onProgress = { phases += it.phase })
        assertEquals(1, groups.size)
        assertTrue(ScanPhase.QUICK_CHECK in phases && ScanPhase.FULL_HASH in phases)
    }
}

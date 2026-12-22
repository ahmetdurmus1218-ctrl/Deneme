package io.github.ahmetdurmus1218.jarvis.core.models

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Dosyaları denetle" on real files (D145). */
class InstalledFileTest {
    private val dir = createTempDirectory("rick-check").toFile()
    private val bytes = Random(7).nextBytes(3_500_000)
    private val file = File(dir, "a.gguf").apply { writeBytes(bytes) }
    private val marker = File(dir, "a.gguf.verified")
    private val item = LockedItem(
        id = "a", kind = "llm", title = "A", group = "a", revision = "r", origin = "x", platforms = listOf("desktop"), url = "https://huggingface.co/x/a.gguf", host = "huggingface.co",
        fileName = "a.gguf", size = bytes.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
    )

    init { marker.writeText(item.sha256) }

    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test
    fun aSoundFileGivesNoAlarm() {
        var last = 0L
        assertEquals(FileState.SOUND, InstalledFile.check(file, marker, item, { last = it }))
        assertEquals(item.size, last)
    }

    @Test
    fun oneFlippedBitIsFoundWhereverItIs() {
        for (at in listOf(0L, 1_234_567L, item.size - 1)) {
            file.writeBytes(bytes)
            RandomAccessFile(file, "rw").use { it.seek(at); val b = it.read(); it.seek(at); it.write(b xor 1) }
            assertEquals(FileState.DAMAGED, InstalledFile.check(file, marker, item), "at $at")
        }
    }

    @Test
    fun aShorterFileIsDamagedAndANotInstalledOneIsNot() {
        file.writeBytes(bytes.copyOf(1000))
        assertEquals(FileState.DAMAGED, InstalledFile.check(file, marker, item))
        marker.delete()
        assertEquals(FileState.MISSING, InstalledFile.check(file, marker, item))
    }

    @Test
    fun itStopsWhenAsked() = assertNull(InstalledFile.check(file, marker, item, keepGoing = { false }))

    @Test
    fun aDamagedFileIsKeptAsideAndNoLongerUsed() {
        val aside = File(dir, "hatali")
        InstalledFile.setAside(file, marker, aside)
        assertFalse(file.exists()); assertFalse(marker.exists())
        file.writeBytes(byteArrayOf(1)); marker.writeText("x")
        InstalledFile.setAside(file, marker, aside)
        assertEquals(setOf("a.gguf", "a-2.gguf"), aside.list()!!.toSet())
    }

    @Test
    fun theRequestIsUnderstoodAndOthersAreNot() {
        for (said in listOf("Dosyaları denetle", "Rick, modelleri kontrol et", "tüm dosyaları doğrula", "dosyalar sağlam mı?", "bozuk dosya var mı", "kurulu modelleri ve kitapları denetle", "dosya denetimi yap")) {
            assertTrue(FileCheck.asks(said), said)
        }
        for (said in listOf("notlarımdaki kırık bağlantıları bul", "bu dosyayı kontrol et", "dosyaları sil", "model nedir", "modeller ne işe yarar", "kitap önerir misin")) {
            assertFalse(FileCheck.asks(said), said)
        }
    }

    @Test
    fun theReportSaysWhatHappened() {
        assertEquals(FileCheck.NOTHING, FileCheck.text(FileCheck.Report(0, 0, emptyList())))
        assertTrue("sağlam" in FileCheck.text(FileCheck.Report(2, 100, emptyList())))
        val bad = FileCheck.text(FileCheck.Report(3, 100, listOf(item)))
        assertTrue("3 dosyadan 1 tanesi bozuk: A" in bad, bad)
    }
}

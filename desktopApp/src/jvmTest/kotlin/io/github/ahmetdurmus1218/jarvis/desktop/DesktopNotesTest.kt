package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.notes.NoteScan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopNotesTest {
    @Test
    fun aFolderIsReadWithoutChangingItAndHiddenFoldersAreSkipped() {
        val dir = kotlin.io.path.createTempDirectory("rick-notes").toFile()
        try {
            dir.resolve("is").mkdirs()
            dir.resolve(".obsidian").mkdirs()
            dir.resolve("a.md").writeText("[plan](is/plan.md) [yok](is/eski.md) ![foto](resim.png)")
            dir.resolve("is/plan.md").writeText("[[a]]")
            dir.resolve("resim.png").writeBytes(byteArrayOf(1, 2, 3))
            dir.resolve(".obsidian/ayar.md").writeText("[[gizli]]")
            val before = dir.walkTopDown().associate { it.path to it.lastModified() }
            val folder = DesktopNotes.read(dir)
            assertEquals(setOf("a.md", "is/plan.md"), folder.notes.keys)
            assertEquals(setOf("a.md", "is/plan.md", "resim.png"), folder.all)
            val broken = NoteScan.brokenLinks(folder.notes, folder.all)
            assertEquals(listOf("is/eski.md"), broken.map { it.target })
            assertEquals(before, dir.walkTopDown().associate { it.path to it.lastModified() })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aTooLargeNoteIsCountedNotRead() {
        val dir = kotlin.io.path.createTempDirectory("rick-notes").toFile()
        try {
            dir.resolve("big.md").writeText("x".repeat(1_100_000))
            dir.resolve("small.md").writeText("küçük")
            val folder = DesktopNotes.read(dir)
            assertEquals(setOf("small.md"), folder.notes.keys)
            assertEquals(1, folder.skipped)
            assertTrue("big.md" in folder.all)
        } finally {
            dir.deleteRecursively()
        }
    }
}

package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.KiwixMirrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KiwixMirrorsTest {
    @Test
    fun libraryFilesGetTheOfficialMirrors() {
        val m = KiwixMirrors.mirrorsFor("https://mirror.download.kiwix.org/zim/ifixit/ifixit_tr_all_2026-03.zim")
        assertEquals(
            listOf(
                "https://ftp.nluug.nl/pub/kiwix/zim/ifixit/ifixit_tr_all_2026-03.zim",
                "https://mirrors.dotsrc.org/kiwix/zim/ifixit/ifixit_tr_all_2026-03.zim",
                "https://wi.mirror.driftle.ss/kiwix/zim/ifixit/ifixit_tr_all_2026-03.zim",
                "https://ny.mirror.driftle.ss/kiwix/zim/ifixit/ifixit_tr_all_2026-03.zim",
            ),
            m,
        )
        val w = KiwixMirrors.mirrorsFor("https://download.kiwix.org/zim/wikipedia/wikipedia_tr_all_nopic_2026-09.zim")
        assertEquals("https://dumps.wikimedia.org/kiwix/zim/wikipedia/wikipedia_tr_all_nopic_2026-09.zim", w.last())
    }

    @Test
    fun otherAddressesHaveNoMirrors() {
        listOf(
            "https://huggingface.co/org/repo/resolve/abc/m.gguf",
            "http://mirror.download.kiwix.org/zim/x.zim",
            "https://mirror.download.kiwix.org/release/kiwix-tools/kiwix-tools_win-x86_64-3.8.1.zip",
            "https://mirror.download.kiwix.org/zim/../etc/passwd",
            "https://evil.download.kiwix.org.evil.com/zim/x.zim",
        ).forEach { assertEquals(emptyList(), KiwixMirrors.mirrorsFor(it), it) }
    }

    @Test
    fun everyMirrorOfEveryLockedFileIsAllowed() {
        val zims = ModelRegistry.bundled.lock.items.filter { it.kind == "zim" }
        assertTrue(zims.isNotEmpty())
        for (z in zims) {
            val m = KiwixMirrors.mirrorsFor(z.url)
            assertTrue(m.size >= 4, z.url)
            m.forEach { assertEquals(DownloadPolicy.Verdict.Allowed, DownloadPolicy.checkUrl(it), it) }
        }
    }
}

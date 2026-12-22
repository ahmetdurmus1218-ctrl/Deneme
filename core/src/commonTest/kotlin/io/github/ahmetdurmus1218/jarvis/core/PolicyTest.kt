package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PolicyTest {
    @Test
    fun hostAllowlist() {
        listOf("huggingface.co", "cdn-lfs.huggingface.co", "us.aws.cdn.hf.co", "cas-bridge.xethub.hf.co",
            "download.kiwix.org", "mirror.download.kiwix.org", "github.com",
            "objects.githubusercontent.com", "release-assets.githubusercontent.com",
            "wi.mirror.driftle.ss", "ftp.nluug.nl", "mirrors.dotsrc.org", "dumps.wikimedia.org").forEach {
            assertTrue(DownloadPolicy.hostAllowed(it), it)
        }
        listOf("evil.com", "huggingface.co.evil.com", "nothf.co", "githubusercontent.com", "raw.githubusercontent.com",
            "kiwix.org", "mirror.driftle.ss", "evil.mirror.driftle.ss", "nluug.nl", "wikimedia.org").forEach {
            assertTrue(!DownloadPolicy.hostAllowed(it), it)
        }
    }

    @Test
    fun urlChecks() {
        assertIs<Verdict.Allowed>(DownloadPolicy.checkUrl("https://huggingface.co/a/b/resolve/abc/model.gguf"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkUrl("http://huggingface.co/a"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkUrl("https://huggingface.co:8443/a"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkUrl("https://user@huggingface.co/a"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkUrl("https://evil.com/huggingface.co/x.gguf"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkUrl("ftp://github.com/x"))
    }

    @Test
    fun extensionRules() {
        assertIs<Verdict.Allowed>(DownloadPolicy.checkFileName("model.litertlm", Platform.ANDROID, "llm"))
        assertIs<Verdict.Allowed>(DownloadPolicy.checkFileName("voice.tar.bz2", Platform.ANDROID, "tts"))
        assertIs<Verdict.Allowed>(DownloadPolicy.checkFileName("taesd.safetensors", Platform.ANDROID, "picture"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("model.bin", Platform.ANDROID, "picture"))
        assertIs<Verdict.Allowed>(DownloadPolicy.checkFileName("turkiye-2026-12.rickmap", Platform.ANDROID, "map"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("app.apk", Platform.ANDROID, "llm"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("lib.so", Platform.ANDROID, "llm"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("tool.exe", Platform.DESKTOP, "binary"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("llama.zip", Platform.ANDROID, "binary"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("llama.zip", Platform.DESKTOP, "llm"))
        assertIs<Verdict.Allowed>(DownloadPolicy.checkFileName("llama.zip", Platform.DESKTOP, "binary"))
        assertIs<Verdict.Denied>(DownloadPolicy.checkFileName("../x.gguf", Platform.DESKTOP, "llm"))
    }

    private fun item(url: String, name: String, platforms: List<String> = listOf("android"), size: Long = 10, sha: String = "a".repeat(64)) =
        LockedItem("x", "llm", platforms, "X", "g", url, "h", name, size, sha, "r", "o")

    @Test
    fun itemChecks() {
        assertIs<Verdict.Allowed>(DownloadPolicy.check(item("https://huggingface.co/x/m.gguf", "m.gguf"), Platform.ANDROID))
        assertIs<Verdict.Denied>(DownloadPolicy.check(item("https://huggingface.co/x/m.gguf", "m.gguf", sha = "XYZ"), Platform.ANDROID))
        assertIs<Verdict.Denied>(DownloadPolicy.check(item("https://huggingface.co/x/m.gguf", "m.gguf", size = 0), Platform.ANDROID))
        assertIs<Verdict.Denied>(DownloadPolicy.check(item("https://huggingface.co/x/m.gguf", "m.gguf", platforms = listOf("desktop")), Platform.ANDROID))
    }

    @Test
    fun bundledLockFilePassesPolicy() {
        val reg = ModelRegistry.bundled
        assertEquals(1, reg.lock.schemaVersion)
        for (it in reg.lock.items) {
            for (p in Platform.entries.filter { p -> p.key in it.platforms }) {
                assertIs<Verdict.Allowed>(DownloadPolicy.check(it, p), "${it.id} on $p")
            }
        }
    }

    @Test
    fun everyBrainSaysWhatItIs() {
        // The user picks a model to download later from the Models screen: each one says what it is.
        val brains = ModelRegistry.bundled.lock.items.filter { it.kind == "llm" }
        assertTrue(brains.size >= 8, "phone and PC brains: ${brains.size}")
        for (b in brains) {
            val about = b.about
            assertNotNull(about, "${b.id} has a description")
            assertTrue(about.length in 40..400, "${b.id}: ${about.length} characters")
        }
        // The new PC choices (D83) and the phone's 12B (D85) are in the lock.
        for (id in listOf("llm-qwen35-4b-q4km", "llm-gemma4-26b-a4b-qat", "llm-gemma4-12b-litertlm")) {
            assertNotNull(ModelRegistry.bundled.byId(id), id)
        }
        // The phone's 12B runs only on the phone, in LiteRT-LM's format, and asks for a 16 GB phone.
        val phone12 = ModelRegistry.bundled.byId("llm-gemma4-12b-litertlm")!!
        assertEquals(listOf("android"), phone12.platforms)
        assertTrue(phone12.fileName.endsWith(".litertlm"))
        assertEquals(16, phone12.minRamGb)
        assertTrue(ModelRegistry.bundled.recommendedBundle(Platform.ANDROID, 16.0).none { it.id == phone12.id })
        // Optional brains never slip into the first-run bundle: the wizard still offers one model.
        for (ram in listOf(8.0, 12.0, 16.0)) {
            for (p in Platform.entries) {
                assertEquals(1, ModelRegistry.bundled.recommendedBundle(p, ram).count { it.kind == "llm" }, "$p $ram GB")
            }
        }
    }

    @Test
    fun recommendedBundleDependsOnRam() {
        val lock = """{"schemaVersion":1,"items":[
          {"id":"a","kind":"llm","platforms":["android"],"title":"E4B","group":"llm-android-e4b","url":"https://huggingface.co/a","host":"huggingface.co","fileName":"a.litertlm","size":1,"sha256":"${"a".repeat(64)}","revision":"r","origin":"o"},
          {"id":"b","kind":"llm","platforms":["android"],"title":"E2B","group":"llm-android-e2b","url":"https://huggingface.co/b","host":"huggingface.co","fileName":"b.litertlm","size":1,"sha256":"${"b".repeat(64)}","revision":"r","origin":"o"},
          {"id":"w","kind":"zim","platforms":["android","desktop"],"title":"W","group":"wiki-tr","url":"https://download.kiwix.org/w","host":"download.kiwix.org","fileName":"w.zim","size":1,"sha256":"${"c".repeat(64)}","revision":"r","origin":"o"}
        ]}"""
        val reg = ModelRegistry.parse(lock)
        assertEquals(listOf("a", "w"), reg.recommendedBundle(Platform.ANDROID, 12.0).map { it.id })
        assertEquals(listOf("b", "w"), reg.recommendedBundle(Platform.ANDROID, 8.0).map { it.id })
        assertEquals("w", reg.bySha256("C".repeat(64))?.id)
    }

    @Test
    fun pcDownloadsBringTheirRuntime() {
        val reg = io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry.bundled
        val desktop = io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP
        val android = io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID
        val wiki = reg.forPlatform(desktop).filter { it.group == "wiki-tr" }
        assertEquals(setOf("wiki-tr", "bin-kiwix"), reg.withRuntime(wiki, desktop).map { it.group }.toSet())
        val qwen = reg.forPlatform(desktop).filter { it.group == "llm-desktop-qwen" }
        assertEquals(setOf("llm-desktop-qwen", "bin-llama"), reg.withRuntime(qwen, desktop).map { it.group }.toSet())
        val whisper = reg.forPlatform(desktop).filter { it.group == "stt-whisper-small" }
        assertEquals(whisper, reg.withRuntime(whisper, desktop))
        val phoneWiki = reg.forPlatform(android).filter { it.group == "wiki-tr" }
        assertEquals(phoneWiki, reg.withRuntime(phoneWiki, android), "the phone reads ZIMs itself")
    }

    @Test
    fun aSlicedItemOnlyEverAsksForItsOwnBytes() {
        val whole = LockedItem("w", "tts", listOf("android"), "W", "g", "https://huggingface.co/a/b/resolve/r/model.pt", "huggingface.co", "w.tensors", 1000, "a".repeat(64), "r", "o")
        val slice = whole.copy(offset = 28352)
        assertEquals("bytes=0-", DownloadPolicy.rangeHeader(whole.copy(offset = 0), 0))
        assertEquals("bytes=28352-29351", DownloadPolicy.rangeHeader(slice, 0))
        assertEquals("bytes=28752-29351", DownloadPolicy.rangeHeader(slice, 400))
        assertEquals("bytes=28416-28479", DownloadPolicy.rangeHeader(slice, 64, 128))
        assertIs<Verdict.Allowed>(DownloadPolicy.check(slice, Platform.ANDROID))
        assertIs<Verdict.Denied>(DownloadPolicy.check(whole.copy(offset = -1), Platform.ANDROID))
        assertIs<Verdict.Denied>(DownloadPolicy.check(whole.copy(offset = Long.MAX_VALUE), Platform.ANDROID))
    }
}

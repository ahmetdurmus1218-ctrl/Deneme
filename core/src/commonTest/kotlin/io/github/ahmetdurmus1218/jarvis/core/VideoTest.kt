package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.studio.MjpegAvi
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoClip
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoRequest
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoSpec
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoStage
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoWords
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoTest {
    private fun n(s: String) = Turkish.normalize(s)

    @Test
    fun knowsAVideoRequestAndItsLength() {
        assertTrue(VideoWords.asksVideo(n("Koşan bir at videosu yap")))
        assertTrue(VideoWords.asksVideo(n("denizde yüzen yunusların hareketli görüntüsü")))
        assertTrue(VideoWords.asksVideo(n("5 saniyelik bir video çek: uzayda dönen gezegen")))
        assertFalse(VideoWords.asksVideo(n("Kedinin yağlı boya portresi")))
        assertEquals(5, VideoWords.seconds(n("5 saniyelik bir video")))
        assertEquals(3, VideoWords.seconds(n("3 sn video")))
        assertNull(VideoWords.seconds(n("at videosu")))
        assertEquals("Koşan bir at yap", VideoWords.subject("Koşan bir at videosu yap"))
        assertEquals("bir şelale", VideoWords.subject("5 saniyelik bir şelale videosu"))
    }

    @Test
    fun wanFrameCounts() {
        // Wan takes 4n + 1 frames.
        assertEquals(33, VideoSpec.frames(2))
        assertEquals(17, VideoSpec.frames(1))
        assertEquals(81, VideoSpec.frames(5))
        assertTrue((1..10).all { (VideoSpec.frames(it) - 1) % 4 == 0 })
    }

    @Test
    fun aviHasTheFramesAndAnIndex() {
        val frames = listOf(byteArrayOf(-1, -40, 1, 2, 3, -1, -39), byteArrayOf(-1, -40, 9, -1, -39, 0))
        val avi = MjpegAvi.write(frames, 416, 240, 16)
        fun u32(at: Int) = (avi[at].toInt() and 0xFF) or ((avi[at + 1].toInt() and 0xFF) shl 8) or ((avi[at + 2].toInt() and 0xFF) shl 16) or ((avi[at + 3].toInt() and 0xFF) shl 24)
        assertEquals("RIFF", avi.decodeToString(0, 4))
        assertEquals("AVI ", avi.decodeToString(8, 12))
        assertEquals(avi.size - 8, u32(4), "RIFF size covers the whole file")
        val movi = avi.decodeToString().indexOf("movi")
        val idx = avi.decodeToString().indexOf("idx1")
        assertTrue(movi > 0 && idx > movi)
        assertEquals(2 * 16, u32(idx + 4))
        // The first index entry points at the first frame chunk, relative to "movi".
        val off = u32(idx + 8 + 8)
        assertEquals("00dc", avi.decodeToString(movi + off, movi + off + 4))
        assertEquals(frames[0].size, u32(movi + off + 4))
        // Odd-sized frames are padded to an even size.
        assertEquals(0, (u32(movi - 4) - 4) % 2)
        // avih: frame count and size.
        val avih = avi.decodeToString().indexOf("avih")
        assertEquals(1_000_000 / 16, u32(avih + 8))
        assertEquals(2, u32(avih + 8 + 16))
        assertEquals(416, u32(avih + 8 + 32))
        assertEquals(240, u32(avih + 8 + 36))
    }

    private class FakeVideo : VideoMaker {
        var last: VideoRequest? = null
        override suspend fun make(request: VideoRequest, onStage: (VideoStage) -> Unit): VideoClip {
            last = request
            onStage(VideoStage.DRAWING)
            return VideoClip(List(VideoSpec.frames(request.seconds)) { i -> ByteArray(24) { (i + it).toByte() } }, VideoSpec.FPS, 416, 240)
        }
    }

    @Test
    fun studioMakesAClipAndKeepsItsLengthWithinTheDevice() = runTest {
        val fake = FakeVideo()
        val studio = Studio(model = { null }, videos = { fake }, maxVideoSeconds = 2, seeds = { 7L })
        val r = studio.draw("10 saniyelik koşan bir at videosu", null)
        val s = assertNotNull(r.scene)
        assertEquals(StudioScene.MODE_VIDEO, s.mode)
        assertEquals(33, s.frames?.size)
        assertEquals(16, s.fps)
        assertEquals(2, fake.last?.seconds)
        assertTrue(r.said.contains("en fazla 2 saniye"), r.said)
        // The scene survives the JSON round trip and its checks.
        val back = assertNotNull(StudioScene.fromJson(s.toJson()))
        assertEquals(StudioScene.MODE_VIDEO, back.mode)
        assertEquals(33, back.frames?.size)
        // "Başka bir tane": the same prompt, a new clip.
        val again = studio.draw("başka bir tane", s)
        assertEquals(StudioScene.MODE_VIDEO, again.scene?.mode)
        assertEquals(s.prompt, fake.last?.prompt)
    }

    @Test
    fun withoutTheModelRickSaysWhatToDownload() = runTest {
        val r = Studio(model = { null }).draw("koşan at videosu yap", null)
        assertNull(r.scene)
        assertEquals(Studio.NO_VIDEO_MODEL, r.said)
    }

    @Test
    fun aBrokenClipFallsBackToA3dScene() {
        val bad = StudioScene(mode = StudioScene.MODE_VIDEO, image = "AAAAAAAAAAAAAAAAAAAA", frames = listOf("not base64 !!"))
        assertEquals(StudioScene.MODE_3D, StudioScene.sanitize(bad).mode)
    }
}

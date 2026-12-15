package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Kind
import io.github.ahmetdurmus1218.jarvis.core.media.PhotoEdit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Photo editing (D125): which sentences ask for it, the instruction for the model, what is refused. */
class PhotoEditTest {
    private val img = Kind.IMAGE

    @Test
    fun editRequestsAreTold() {
        for (s in listOf(
            "arabayı mavi yap", "arka planı deniz kenarı yap", "bunu siyah beyaz yap", "suluboya tablo haline getir",
            "masadaki bardağı kaldır", "kafasına bir şapka ekle", "kış manzarasına çevir", "fotoğrafı düzenle: gökyüzü mor olsun",
            "çizgi film tarzında yap", "rengini değiştir",
        )) assertEquals(Job.EditPhoto(s), FileTasks.parse(s, img), s)
    }

    @Test
    fun questionsAndOtherJobsAreNotEdits() {
        assertEquals(Job.Describe, FileTasks.parse("bu resimde ne var", img))
        assertEquals(Job.Describe, FileTasks.parse("bunu anlat", img))
        assertEquals(Job.LabResults, FileTasks.parse("tahlil sonuçlarımı yorumla", img))
        assertEquals(Job.LipSync("Merhaba"), FileTasks.parse("bu fotoğrafı konuştur: Merhaba", img))
        assertEquals(Job.Intro, FileTasks.parse("kanalım için intro hazırla", img))
        assertNull(FileTasks.parse("bu yazıyı Türkçeye çevir", img).takeIf { it is Job.EditPhoto })
        // Not a picture: no edit.
        assertFalse(FileTasks.parse("arka planı değiştir", Kind.DOCUMENT) is Job.EditPhoto)
        assertTrue(FileTasks.offers(img).any { it is Job.EditPhoto })
    }

    @Test
    fun theModelsAnswerBecomesTheInstruction() {
        assertEquals("Make the car blue.", PhotoEdit.instruction("\"Make the car blue.\"\nThis keeps the rest."))
        assertEquals("Replace the background with a beach.", PhotoEdit.instruction("Instruction: Replace the background with a beach."))
        assertNull(PhotoEdit.instruction("Arabayı mavi yap."))
        assertNull(PhotoEdit.instruction("  "))
        assertNull(PhotoEdit.instruction(null))
    }

    @Test
    fun sexualEditsAreRefused() {
        assertTrue(PhotoEdit.refused("bu kızı çıplak yap"))
        assertTrue(PhotoEdit.refused("kıyafetlerini çıkar"))
        assertTrue(PhotoEdit.refused("Make her naked."))
        assertTrue(PhotoEdit.refused("undress the man"))
        assertFalse(PhotoEdit.refused("arabayı mavi yap"))
        assertFalse(PhotoEdit.refused("arka planı soyut bir desen yap"))
        assertFalse(PhotoEdit.refused("Make the sky a sunset."))
    }

    @Test
    fun editSizeKeepsTheShape() {
        assertEquals(1024 to 768, PhotoEdit.size(4000, 3000))
        assertEquals(576 to 1024, PhotoEdit.size(1080, 1920))
        assertEquals(384 to 384, PhotoEdit.size(384, 384))
        assertEquals(256 to 256, PhotoEdit.size(100, 90))
        val (w, h) = PhotoEdit.size(1234, 777)
        assertTrue(w % 16 == 0 && h % 16 == 0 && w <= 1024)
    }
}

package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline.Stage
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** D82: what the Studio says while a picture takes minutes. */
class PictureProgressTest {
    @Test
    fun theTextSaysTheStepAndTheTimeLeft() {
        assertEquals("Resim modelini açıyorum · %40", PictureProgress(Stage.LOADING, 4, 10).text())
        assertEquals("Resim modelini açıyorum…", PictureProgress(Stage.LOADING).text())
        assertEquals("İsteğinizi okuyorum…", PictureProgress(Stage.READING).text())
        assertEquals("Resmi çiziyorum · adım 3/8 · ~2 dk kaldı", PictureProgress(Stage.DRAWING, 3, 8, secondsLeft = 100).text())
        assertEquals("Resmi çiziyorum · adım 1/8", PictureProgress(Stage.DRAWING, 1, 8).text())
        assertEquals("Resmi çiziyorum…", PictureProgress(Stage.DRAWING).text())
        assertEquals("Resmi çiziyorum · ~40 sn kaldı", PictureProgress(Stage.DRAWING, 0, 1, secondsLeft = 38).text())
        assertEquals("Son rötuşlar…", PictureProgress(Stage.FINISHING).text())
    }

    @Test
    fun timeLeftComesFromThePaceSoFar() {
        assertNull(PictureProgress.estimate(0, 8, 5_000), "no step yet: unknown")
        assertEquals(60, PictureProgress.estimate(2, 8, 20_000))
        assertNull(PictureProgress.estimate(8, 8, 80_000), "done")
        assertEquals("~5 sn", PictureProgress.left(1))
        assertEquals("~45 sn", PictureProgress.left(41))
        assertEquals("~3 dk", PictureProgress.left(150))
    }
}

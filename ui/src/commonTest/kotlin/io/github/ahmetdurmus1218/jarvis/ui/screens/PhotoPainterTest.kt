package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.ui.geometry.Offset
import io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoPainterTest {
    @Test
    fun aStrokeFillsTheWayBetweenItsPoints() {
        val m = mask(listOf(listOf(Offset(10f, 50f), Offset(90f, 50f))), brush = 4f, width = 100, height = 100)
        for (x in 10..90 step 5) assertTrue(m[50 * 100 + x], "x=$x")
        assertFalse(m[10 * 100 + 50], "far from the stroke stays")
        assertFalse(m[50 * 100 + 99])
    }

    @Test
    fun aTapPaintsOneDotInsideThePhoto() {
        val m = mask(listOf(listOf(Offset(0f, 0f))), brush = 3f, width = 20, height = 10)
        assertTrue(m[0])
        assertEquals(m.size, 200)
    }

    @Test
    fun theRedrawSizeSuitsThePictureModel() {
        assertEquals(512 to 640, PhotoFixer.workSize(3000, 4000))
        assertEquals(768 to 512, PhotoFixer.workSize(4000, 2250))
        assertEquals(256 to 320, PhotoFixer.workSize(300, 380))
    }
}

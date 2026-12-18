package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.vision.CodeAsk
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopCodesTest {
    private fun jpeg(matrix: com.google.zxing.common.BitMatrix, margin: Int = 40, invert: Boolean = false): ByteArray {
        val img = BufferedImage(matrix.width + 2 * margin, matrix.height + 2 * margin, BufferedImage.TYPE_INT_RGB)
        val (ink, paper) = if (invert) 0xFFFFFF to 0x000000 else 0x000000 to 0xFFFFFF
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val mx = x - margin
            val my = y - margin
            val dark = mx in 0 until matrix.width && my in 0 until matrix.height && matrix[mx, my]
            img.setRGB(x, y, if (dark) ink else paper)
        }
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    private fun qr(text: String, size: Int = 300) = com.google.zxing.qrcode.QRCodeWriter().encode(
        text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"),
    )

    @Test
    fun aQrCodeInAPhotoIsReadWithTurkishLetters() {
        val codes = DesktopCodes.read(jpeg(qr("Masa 12 · Çay ve şeker")))
        assertEquals(listOf(CodeAsk.Code("Masa 12 · Çay ve şeker", "QR_CODE")), codes)
        assertEquals("QR kodda şu yazıyor: Masa 12 · Çay ve şeker", CodeAsk.answer(codes))
    }

    @Test
    fun aShopBarcodeIsRead() {
        val m = com.google.zxing.oned.EAN13Writer().encode("8690000123452", com.google.zxing.BarcodeFormat.EAN_13, 400, 120)
        val codes = DesktopCodes.read(jpeg(m))
        assertEquals("8690000123452", codes.single().text)
        assertEquals("EAN_13", codes.single().format)
    }

    @Test
    fun aLightOnDarkCodeAndABigPhotoAreReadToo() {
        assertEquals("ters", DesktopCodes.read(jpeg(qr("ters"), invert = true)).single().text)
        assertEquals("büyük", DesktopCodes.read(jpeg(qr("büyük", size = 2600), margin = 200)).single().text)
    }

    @Test
    fun aPhotoWithoutACodeGivesNothing() {
        val blank = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB)
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(blank, "jpg", it) }.toByteArray()
        assertTrue(DesktopCodes.read(bytes).isEmpty())
        assertTrue(DesktopCodes.read(byteArrayOf(1, 2, 3)).isEmpty())
    }
}

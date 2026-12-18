package io.github.ahmetdurmus1218.jarvis.core.vision

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * "Bu QR kodda ne yazıyor", "barkodu oku": a code in a photo is read on the device (ZXing), nothing
 * goes to the internet. A link in a code is only shown: Rick does not open it by itself.
 */
object CodeAsk {
    /** Whether the question about a photo asks for its QR code or barcode. */
    fun wanted(question: String): Boolean {
        val t = " " + Turkish.normalize(question).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        return WORDS.any { it in t }
    }

    private val WORDS = listOf(" qr", " karekod", " kare kod", " barkod", " bar kod", " barcode", " kodu oku", " kodda ne", " kodu ne")

    /** One code read from a photo: its text and its kind ("QR_CODE", "EAN_13", …). */
    data class Code(val text: String, val format: String)

    /** What Rick says about the codes found. */
    fun answer(codes: List<Code>): String {
        val found = codes.filter { it.text.isNotBlank() }.distinctBy { it.text }
        if (found.isEmpty()) return NONE
        val lines = found.map { c -> describe(c) }
        return if (lines.size == 1) lines[0] else "${lines.size} kod buldum:\n" + lines.joinToString("\n") { "• $it" }
    }

    private fun describe(c: Code): String {
        val kind = if (c.format == "QR_CODE") "QR kodda" else "Barkodda"
        val t = c.text.trim()
        return when {
            Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t) ->
                "$kind bir internet adresi var: $t. Ben internete çıkmam; açmak isterseniz \"siteyi aç\" deyin, telefonun tarayıcısı açar."
            t.startsWith("WIFI:", ignoreCase = true) -> "$kind bir Wi-Fi bilgisi var: ${wifiName(t) ?: "ağ adı okunamadı"}. Şifreyi ekranda göstermiyorum; telefonun kamerası bu kodla ağa bağlanabilir."
            Regex("^\\d{8,14}$").matches(t) -> "$kind ürün numarası: $t. Ürünün adını internetsiz bulamam."
            else -> "$kind şu yazıyor: $t"
        }
    }

    private fun wifiName(t: String): String? = Regex("S:((?:\\\\.|[^;])*)").find(t)?.groupValues?.get(1)?.replace("\\", "")?.takeIf { it.isNotBlank() }

    val NONE = Cannot.because("resimde okunabilir bir QR kod ya da barkod bulamadım. Kodu yakından, düz ve net çekip yeniden deneyin")
    val NO_READER = Cannot.because("kod okuyucu bu cihazda yok")
}

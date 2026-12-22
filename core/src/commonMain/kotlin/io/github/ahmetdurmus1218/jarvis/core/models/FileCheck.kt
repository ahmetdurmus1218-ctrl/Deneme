package io.github.ahmetdurmus1218.jarvis.core.models

import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** What a second look at one installed file found (D145). */
enum class FileState { SOUND, DAMAGED, MISSING }

/**
 * "Dosyaları denetle" (D145): every installed model and book is read again from start to end and its SHA-256
 * compared with models.lock.json. A disk error or a program that wrote into the file is found by name.
 */
object FileCheck {
    private val ASK = Regex(
        "^(?:(?:tum |butun |kurulu |indirilen |rick(?:in)? )*(?:dosya|model|kitap|kitaplik|kutuphane|harita)(?:l[ae]r)?(?:i|ini|in|larini)?(?: (?:ve|ile) (?:kitap|model|dosya)l[ae]ri?)?)" +
            " (?:denetle|kontrol et|dogrula|test et|tara)(?:r misin|yin|sene)?$|" +
            "^(?:dosya|model|kitap)l[ae]r(?:in|im)? (?:saglam mi|bozuk mu|dogru mu)$|^bozuk (?:dosya|model|kitap) var mi$|^dosya denetimi(?:ni)?(?: yap| baslat)?$",
    )

    fun asks(text: String): Boolean =
        ASK.matches(Turkish.normalize(Addressed.command(text)).trim().trimEnd('?', '!', '.').trim())

    data class Report(val checked: Int, val bytes: Long, val damaged: List<LockedItem>)

    const val NOTHING = "Denetlenecek dosya yok: henüz kurulu bir model ya da kitap bulunmuyor."

    fun progress(name: String, done: Long, total: Long): String =
        "Denetleniyor: $name, %${if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)}"

    fun text(r: Report): String = when {
        r.checked == 0 -> NOTHING
        r.damaged.isEmpty() -> "Bütün dosyalar sağlam. ${r.checked} dosyayı (${formatBytes(r.bytes)}) baştan sona okudum, hepsi olması gerekenle birebir aynı."
        else -> r.damaged.joinToString(", ") { it.title }.let { names ->
            "${r.checked} dosyadan ${r.damaged.size} tanesi bozuk: $names. " +
                "Artık kullanmıyorum, kenara ayırdım. Onay verirseniz yeniden indiririm; diğer dosyalar sağlam."
        }
    }
}

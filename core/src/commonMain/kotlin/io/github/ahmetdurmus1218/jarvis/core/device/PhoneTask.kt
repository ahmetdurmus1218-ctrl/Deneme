package io.github.ahmetdurmus1218.jarvis.core.device

import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommand
import io.github.ahmetdurmus1218.jarvis.core.router.QuickCommandRouter
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoAction

/** Parsed locally. Missing fields stay empty until the phone asks for them. */
sealed class PhoneTask(val kind: String) {
    /** A message opened ready in the composer; [whatsApp] opens it in WhatsApp. The user presses send. */
    data class Draft(val mail: Boolean, val target: String?, val body: String, val whatsApp: Boolean = false) :
        PhoneTask(if (whatsApp) "WhatsApp" else if (mail) "Gmail" else "SMS")
    data class Alarm(val time: QuickCommand.SetAlarm?, val ambiguous: Boolean, val dayOffset: Int? = null) : PhoneTask("Alarm")
    data class Timer(val seconds: Int, val label: String? = null) : PhoneTask("Zamanlayıcı")
    data class Calendar(val request: String) : PhoneTask("Takvim")
    data class Note(val action: TodoAction) : PhoneTask("Not")
    data object Unsupported : PhoneTask("Desteklenmiyor")

    companion object {
        private val channel = Regex("""\b(gmail|e-?posta|e posta|mail|sms|mesaj)(?:dan|den|tan|ten|la|le|i|ini)?\b""")
        private val verb = Regex("""\b(at|yaz|gonder|yolla|hazirla|ilet|gondersene|atsana|atar|yazar|gonderir|yollar|olustur|yazsana|gonderebilir|atabilir|yazabilir|hazirlar|yollasana)\b""")
        private val direct = Regex("""^(?:(.+?)\s+)?(?:sms|mesaj|e[ -]?posta|mail|gmail)\s+(?:gönder|gonder|yolla|yaz|at|hazırla|hazirla|ilet)(?:[,: ]+(.+))?$""", RegexOption.IGNORE_CASE)
        private val quoted = Regex("""^(.+?(?:['’][ayen]+| kişisine| kisisine)|\S+)\s+(.+?)\s+diye\s+""", RegexOption.IGNORE_CASE)

        /** "WhatsApp'tan Ahmet'e geliyorum diye yaz" → Draft(whatsApp, Ahmet'e, geliyorum). */
        private fun whatsApp(raw: String): Draft {
            val source = raw
                .replace(Regex("""whats ?app\s+mesaj(?:ı|i)?""", RegexOption.IGNORE_CASE), "mesaj")
                .replace(Regex("""whats ?app(?:['’]?(?:tan|dan|ten|den|ta|da)| üzerinden)?[ ,]*""", RegexOption.IGNORE_CASE), "")
                .trim()
            val directMatch = direct.matchEntire(source)
            val parts = directMatch?.takeIf { it.groupValues[2].isNotBlank() } ?: quoted.find(source) ?: directMatch
            if (parts != null) {
                val who = parts.groupValues[1].replace(Regex("""\s+ki[şs]isine$""", RegexOption.IGNORE_CASE), "").trim()
                return Draft(false, who.ifEmpty { null }, parts.groupValues[2].trim().trim('“', '”', '"'), whatsApp = true)
            }
            val bare = Regex("""^(\S+?['’][ayen]+|\S+\s+ki[şs]isine)\s+(?:mesaj\s+)?(?:yaz|at|gönder|gonder|yolla|hazırla|hazirla)\w*$""", RegexOption.IGNORE_CASE)
                .matchEntire(source)
            if (bare == null) plain.matchEntire(source)?.let { m ->
                val who = m.groupValues[1].replace(Regex("""\s+ki[şs]isine$""", RegexOption.IGNORE_CASE), "").trim()
                val body = m.groupValues[2].trim().trim('“', '”', '"')
                if (Turkish.normalize(who) !in notAName && !noWords.matches(Turkish.normalize(body))) return Draft(false, who, body, whatsApp = true)
            }
            val who = bare?.groupValues?.get(1)?.replace(Regex("""\s+ki[şs]isine$""", RegexOption.IGNORE_CASE), "")?.trim()
            return Draft(false, who, "", whatsApp = true)
        }

        /** "… mesaj at lütfen": the politeness after the verb is not the message. A dictated text keeps its own "lütfen". */
        private fun withoutPolite(raw: String): String {
            if (raw.contains(':')) return raw
            // Also "… mesaj at." / "… mesaj at?": the sentence ends with the verb, not with the message.
            val cut = Addressed.command(raw).trimEnd('.', '!', '?', ' ')
            return if (cut != raw && verb.containsMatchIn(Turkish.normalize(cut).substringAfterLast(' '))) cut else raw
        }

        // "WhatsApp'tan Ahmet'e geliyorum yaz": to whom, the words, the verb (no "diye").
        private val plain = Regex("""^((?:\S+\s+){0,2}?\S+['’][yn]?[ae]|\S+\s+ki[şs]isine|\S+[ae])\s+(.+?)\s+(?:yaz|at|gönder|gonder|yolla|ilet|yazsana|atsana|göndersene|gondersene|yollasana)$""", RegexOption.IGNORE_CASE)
        private val notAName = setOf("aksama", "sabaha", "yarina", "haftaya", "eve", "ise", "okula", "oraya", "buraya", "sana", "bana", "hala", "daha", "sadece")
        private val noWords = Regex("""^(?:bir |yeni |hemen )*(?:mesaj\w*|sey|bir|hemen)?$""")

        /** WhatsApp wants the number with the country code and no "+": 0532… and 532… become 90532…. */
        fun whatsAppNumber(raw: String): String? {
            val digits = raw.filter { it.isDigit() }
            val number = when {
                raw.trim().startsWith("+") -> digits
                digits.startsWith("00") -> digits.drop(2)
                digits.length == 11 && digits.startsWith("0") -> "90" + digits.drop(1)
                digits.length == 10 && digits.startsWith("5") -> "90$digits"
                else -> digits
            }
            return number.takeIf { it.length in 8..15 }
        }

        fun parse(text: String, quick: QuickCommand? = QuickCommandRouter.route(text)): PhoneTask? {
            val raw = withoutPolite(Addressed.withoutCall(text))
            val n = Turkish.normalize(raw).trimEnd('?', '!', '.')
            if (Regex("""\b(nasil (?:yazilir|gonderilir|kurulur)|ne demek|nedir)$""").containsMatchIn(n) && quick == null) return null
            if (Regex("""^(?:bir )?not (?:al|et|yaz)[: ,]+""").containsMatchIn(n)) {
                return Note(TodoAction.Add(raw.replaceFirst(Regex("""^(?:bir )?not (?:al|et|yaz)[: ,]+""", RegexOption.IGNORE_CASE), "")))
            }
            if (n == "not al" || n == "bir not al") return Note(TodoAction.Add(""))
            if (Regex("""\b(?:alarm\w*|takvim\w*|mesaj\w*)\b""").containsMatchIn(n) &&
                Regex("""\b(?:iptal et|sil|kaldir|ertelet?|degistir)$""").containsMatchIn(n)) return Unsupported
            if (Regex("""\bwhatsapp\w*""").containsMatchIn(n) && verb.containsMatchIn(n)) return whatsApp(raw)
            if (Regex("""\b(telegram|instagram|signal)(?:tan|dan|den|ten)?\b""").containsMatchIn(n) && verb.containsMatchIn(n)) return Unsupported
            val message = (quick as? QuickCommand.Device)?.action as? DeviceAction.Message
            val medium = channel.find(n)
            if (medium != null && (verb.containsMatchIn(n) || n == "sms")) {
                val mail = !medium.value.startsWith("mesaj") && !medium.value.startsWith("sms")
                val source = raw.replace(Regex("""^(?:gmail|mesajlar)(?:['’]?(?:den|dan)| üzerinden)[ ,]+""", RegexOption.IGNORE_CASE), "")
                val directMatch = direct.matchEntire(source)
                val parts = directMatch?.takeIf { it.groupValues[2].isNotBlank() } ?: quoted.find(source) ?: directMatch
                if (parts != null) {
                    val who = parts.groupValues[1].replace(Regex("""\s+ki[şs]isine$""", RegexOption.IGNORE_CASE), "").trim()
                    return Draft(mail, who.ifEmpty { null }, parts.groupValues[2].trim().trim('“', '”', '"'))
                }
                if (!mail && message != null) return Draft(false, message.target, message.text)
                return Draft(mail, null, "")
            }
            if (message != null) return Draft(false, message.target, message.text)
            if (quick is QuickCommand.StartTimer) return Timer(quick.seconds, quick.label)
            if (n.contains("takvim") && Regex("""\b(ekle|yaz|kaydet|koy|olustur)\w*""").containsMatchIn(n)) return Calendar(raw)
            if (quick is QuickCommand.SetAlarm || (n.contains("alarm") && Regex("""\b(kur|ayarla|koy)\w*""").containsMatchIn(n)) || n.contains("uyandir")) {
                if (Regex("""\b(pazartesi|sali|carsamba|persembe|cuma|cumartesi|pazar|her|hafta|sonra|sil|iptal|kapat)\b""").containsMatchIn(n)) return Unsupported
                val day = when {
                    "yarin" in n && "bugun" in n -> return Unsupported
                    "yarin" in n -> 1
                    "bugun" in n -> 0
                    else -> null
                }
                val digits = io.github.ahmetdurmus1218.jarvis.core.text.TurkishNumbers.wordsToDigits(n)
                val numbers = Regex("""\d+""").findAll(digits).count()
                val multiple = numbers > 1 && !Regex("""\d{1,2}[:.]\d{2}""").containsMatchIn(digits) || numbers > 2
                val time = (quick as? QuickCommand.SetAlarm)?.takeUnless { multiple || n.contains("veya") || n.contains(" ya da ") }
                val clear = Regex("""\b(sabah|aksam|ogleden sonra|gece)\b|\b\d{2}[:.]\d{2}""").containsMatchIn(n)
                return Alarm(time, !clear && time != null && time.hour in 1..12, day)
            }
            if (Regex("""\b(havale|eft|para transferi)\b""").containsMatchIn(n) && Regex("""\b(yap|gonder)\w*""").containsMatchIn(n)) return Unsupported
            return null
        }
    }
}

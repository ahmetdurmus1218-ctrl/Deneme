package io.github.ahmetdurmus1218.jarvis.core.device

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Things the user asks the device itself to do, answered at once without the language model:
 * the torch, volume, music, system setting panels, the battery, preparing a call / a message,
 * directions. The platform carries them out with plain system calls and Intents. A call the user
 * asks for is placed (the phone asks once for the call permission); a message is only PREPARED in
 * the composer and the user presses send.
 */
sealed interface DeviceAction {
    data class Torch(val on: Boolean) : DeviceAction
    data class Volume(val change: VolumeChange) : DeviceAction
    data class Media(val key: MediaKey) : DeviceAction
    data class Panel(val panel: SettingsPanel, val wantOn: Boolean?) : DeviceAction
    data object Battery : DeviceAction
    /** [target]: digits of a number, or a contact name as said ("annem"). */
    data class Call(val target: String) : DeviceAction
    /** [target] may be null ("mesaj yaz: geliyorum" — the composer asks whom to). */
    data class Message(val target: String?, val text: String) : DeviceAction
    data class Navigate(val place: String) : DeviceAction
    /**
     * Hands [query] to an app outside Rick ("YouTube'dan Tarkan aç", "Google'da hava durumu ara").
     * That app goes online by itself; Rick sends nothing. An empty [query] means the user did not
     * say what ("YouTube'dan bir şarkı aç"): Rick asks.
     */
    data class OpenIn(val app: OutsideApp, val query: String) : DeviceAction
    /**
     * Shares Rick's own answer through the phone's share sheet ("bu cevabı paylaş", "bunu
     * WhatsApp'tan paylaş"). [text] is filled by the chat with the last answer; the user picks the
     * app and presses send there, Rick sends nothing.
     */
    data class Share(val text: String? = null) : DeviceAction
    /**
     * Shows a contact's number from the phone book ("Ahmet'in numarasını göster", "annemin telefon
     * numarası ne"). [name] is the person as said without the genitive; [alt] is the word as said,
     * for names that only look like a genitive ("Metin").
     */
    data class ShowNumber(val name: String, val alt: String? = null) : DeviceAction
    /**
     * A web site or a booking page in the browser ("Trendyol sitesini aç", "booking.com'u aç",
     * "rezervasyon için Nusr-Et'e bağlan"). Rick only opens the page; the browser goes online by
     * itself and the user books or buys there. [site] is a domain ("booking.com") or a name as said
     * ("Nusr-Et"); [purpose] is "rezervasyon" / "randevu" / "sipariş" when said.
     */
    data class OpenSite(val site: String, val purpose: String? = null) : DeviceAction {
        /** "booking.com" → itself; a bare name has no address Rick could know offline. */
        val domain: String? get() = DeviceCommands.domainOf(Turkish.normalize(site).replace(" ", ""))

        /** The address handed to the browser: the domain itself, else a web search for the name (and purpose). */
        fun webUrl(): String = domain?.let { "https://$it" }
            ?: OutsideApp.GOOGLE.webUrl(listOfNotNull(site, purpose).joinToString(" "))

        /** What the browser will reach (shown in the network log). */
        val host: String get() = domain ?: OutsideApp.GOOGLE.host
    }
}

/** Apps Rick can hand a search to. [host] is what the app will reach (shown in the network log). */
enum class OutsideApp(val label: String, val host: String, val inIt: String) {
    YOUTUBE("YouTube", "youtube.com", "YouTube'da"),
    YOUTUBE_MUSIC("YouTube Music", "music.youtube.com", "YouTube Music'te"),
    SPOTIFY("Spotify", "spotify.com", "Spotify'da"),
    /** Whatever music app the device has (YouTube when there is none). */
    MUSIC("müzik uygulaması", "youtube.com", "müzik uygulamasında"),
    GOOGLE("Google", "google.com", "Google'da"),
    ;

    /** The app's own web search for [query] (opened in the browser when the app is not installed). */
    fun webUrl(query: String): String {
        val q = io.github.ahmetdurmus1218.jarvis.core.assistant.OnlineWikipedia.encode(query)
        return when (this) {
            YOUTUBE, MUSIC -> "https://www.youtube.com/results?search_query=$q"
            YOUTUBE_MUSIC -> "https://music.youtube.com/search?q=$q"
            SPOTIFY -> "https://open.spotify.com/search/$q"
            GOOGLE -> "https://www.google.com/search?q=$q"
        }
    }
}

enum class VolumeChange { UP, DOWN, MUTE, MAX, SILENT_PHONE }
enum class MediaKey { PLAY, PAUSE, NEXT, PREVIOUS }

enum class SettingsPanel(val label: String) {
    WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), INTERNET("Mobil veri"), LOCATION("Konum"), AIRPLANE("Uçak modu"),
    DISPLAY("Ekran parlaklığı"), BATTERY_SAVER("Pil tasarrufu"), DND("Rahatsız etmeyin"), SOUND("Ses ayarları"),
}

object DeviceCommands {
    private const val ON = "(?:ac|yak|calistir|etkinlestir)"
    private const val OFF = "(?:kapat|kapa|sondur|devre disi birak)"

    private val TORCH = Regex("^(?:el )?(?:fener(?:i|ini)?|fener isigi(?:ni)?|flas(?:i|i)?)\\s+($ON|$OFF)\\w*$")
    private val VOLUME = Regex("^(?:telefonun |bilgisayarin |muzigin |medya )?(?:ses|sesi|sesini)\\s+(?:biraz |cok |bir tik )?(ac|artir|yukselt|kis|azalt|dusur|kapat|kapa|sifirla|en yuksege cikar|en yuksek yap|fulle|sonuna kadar ac)\\w*$")
    private val SILENT = Regex("^(?:telefonu |zil sesini |zili )(?:sessize al|sessize gec|titresime al|sustur)$")
    private val PLAY = Regex("^(?:muzi\\w*|sarki\\w*|sarkiyi|muzigi)\\s+(?:baslat|cal|oynat|devam ettir|surdur)\\w*$|^(?:muzik|sarki) cal$")
    private val PAUSE = Regex("^(?:muzi\\w*|sarki\\w*)\\s+(?:durdur|duraklat|dur|kes)\\w*$")
    private val NEXT = Regex("^(?:sonraki|siradaki|baska) sarki\\w*$|^sarkiyi (?:gec|degistir|atla)\\w*$|^(?:sonraki|ileri)$")
    private val PREVIOUS = Regex("^(?:onceki|bir onceki) sarki\\w*$|^(?:geri al sarkiyi|onceki)$")
    private val PANEL = Regex("^(wi[ -]?fi|wifi|kablosuz|bluetooth|mobil veri|internet|konum|gps|ucak modu|parlaklik|parlaklig|ekran parlakligi|pil tasarrufu|guc tasarrufu|rahatsiz etme\\w*|ses ayarlari)(?:i|ni|yi|u|nu|yu)?\\s+(ac|kapat|kapa|ayar\\w*|goster|duzenle)\\w*$")
    private val BATTERY = Regex("^(?:pil|sarj|batarya)(?:im|in|imiz)?(?: durumu| seviyesi| yuzdesi)?(?: kac| ne kadar| ne durumda| yuzde kac| kac kaldi| bitti mi| ne)?$|^kac sarjim (?:var|kaldi)$|^(?:pil|sarj) yuzde kac$")
    private val CALL_NUMBER = Regex("^([+0-9][0-9 ]{1,16}[0-9])(?:'?(?:i|u|yi|yu|ı))?\\s+(?:numarasini\\s+)?(?:ara|arar misin|cevir)$")
    private val CALL_NAME = Regex(
        "^(.{2,30}?)\\s+(?:(?:telefonla|cepten|hemen) )?(ara|arar misin|arayabilir misin|arayiver|arasana|aramak istiyorum|telefon et|telefon eder misin|" +
            "telefon ac|telefon acar misin|telefonla|cevir)(?: (?:hemen|simdi|lutfen|bakalim))?$",
    )
    private val MESSAGE = Regex("^(?:(.{2,30}?)'?(?:e|a|ye|ya|ne|na)\\s+)?(?:mesaj|sms)\\s+(?:at|gonder|yaz|yolla)\\w*[: ,]+(.+)$")
    private val MESSAGE_VERB = Regex("(?:mesaj|sms)\\s+(?:at|gonder|yaz|yolla)\\w*$")
    // Match on original text for message content: do not fold Turkish letters in the draft.
    private val CONTACT_MARKER = Regex("""^(.+?)\s+(?:kişisine|kisisine)\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val SPOKEN_MESSAGE = Regex(
        """^(?:(?:mesajlar(?:\s+uygulamas[ıi])?(?:ndan| üzerinden)?)[ ,]+)?(.{2,60}?)\s+(.+?)\s+diye\s+(?:mesaj[ıi]?(?:n[ıi]z)?|sms)\s+(?:gönder|gonder|at|yolla|yaz)(?:\s+(?:misin|m[ıi]s[ıi]n))?[.!?]*$""",
        RegexOption.IGNORE_CASE,
    )
    private val SHORT_MESSAGE = Regex(
        """^(.{2,60}?)[ ,]+[“"«]([^”"»]+)[”"»]\s+(?:yaz|(?:mesaj|sms)\s+(?:gönder|gonder|at|yolla|yaz))[.!?]*$""",
        RegexOption.IGNORE_CASE,
    )

    private val NAVIGATE = Regex("^(.{2,40}?)'?(?:e|a|ye|ya|ne|na)?\\s+(?:yol tarifi(?: ver)?|nasil gidilir|nasil giderim|navigasyon(?: ac)?|navigasyonu ac)$|^(?:haritada|haritadan)\\s+(.{2,40})\\s+(?:goster|ac|bul)$")

    // ---- handing a search to YouTube / Spotify / Google ----
    private const val APP = "(youtube ?muzik|youtube ?music|youtube|yutup|yutub|spotify|google|gugil)(?:ten|tan|den|dan|te|ta|de|da|ye|ya|e|a|u|yu)?"
    private const val VERB = "(?:ac|cal|oynat|izle|dinle|dinlet|izlet|ara|arat|bul|getir|goster|calistir|baslat|koy)\\w*(?: misin| musun| bakalim| hemen| simdi)?"
    private val OPEN_IN_APP_FIRST = Regex("^(?:bana )?$APP\\s+(.+?)\\s+$VERB$")
    private val OPEN_IN_APP_LAST = Regex("^(?:bana )?(.+?)\\s+$APP\\s+$VERB$")
    private const val SONG = "(?:sarki|muzik|parca|turku|sarkisini|sarkisi|sarkiyi|muzigini|muzigi|parcasini|parcasi|turkusunu|turkusu|albumunu|sarkilarini|muziklerini)"
    private const val VIDEO = "(?:videosunu|videosu|videoyu|klibini|klibi|klipini)"
    private val PLAY_SONG = Regex("^(?:bana )?(.+?)\\s+($SONG|$VIDEO)\\s+(?:ac|cal|oynat|dinle|dinlet|izle|izlet|koy|baslat|getir)\\w*(?: misin| musun| bakalim| hemen| simdi)?$")
    private val FILLER = setOf("su", "bu", "o", "bir", "sey", "bisey", "guzel", "biraz", "rastgele", "herhangi", "bana", "simdi", "hemen", "lutfen", "bunu", "sunu", "onu", "en", "yeni")
    private val GENERIC = Regex("^(?:muzi\\w*|sarki\\w*|parca\\w*|video\\w*|klip\\w*|turku\\w*|album\\w*)$")

    private fun outsideApp(word: String): OutsideApp = when {
        word.startsWith("youtube") && word.contains("mu") -> OutsideApp.YOUTUBE_MUSIC
        word.startsWith("spotify") -> OutsideApp.SPOTIFY
        word.startsWith("google") || word.startsWith("gugil") -> OutsideApp.GOOGLE
        else -> OutsideApp.YOUTUBE
    }

    /**
     * The search words as the user said them: filler ("şu", "bir") and the words "şarkısını",
     * "videosunu" dropped, case endings after an apostrophe cut ("Tarkan'ın" → "Tarkan").
     * Empty when nothing but filler was said ("şu müziği").
     */
    fun searchWords(raw: String, normalizedPart: String): String {
        val words = Turkish.cutOriginal(raw, normalizedPart).split(Regex("\\s+")).filter { it.isNotBlank() }
        val kept = words.map { it.substringBefore('\'').substringBefore('’').trim(',', '.', '!', '?', '"') }
            .filter { w -> val n = Turkish.normalize(w); n.isNotEmpty() && n !in FILLER && !GENERIC.matches(n) }
        // "Tarkan'ı aç" with no apostrophe ("tarkani") is left as said: the app's search copes.
        return kept.joinToString(" ")
    }

    private fun openIn(raw: String, n: String): DeviceAction? {
        OPEN_IN_APP_FIRST.matchEntire(n)?.let { m ->
            // "YouTube Müzik aç" opens the app itself.
            if (m.groupValues[1] == "youtube" && n.startsWith("youtube ") && Regex("^(?:muzik|music)$").matches(m.groupValues[2])) return null
            return DeviceAction.OpenIn(outsideApp(m.groupValues[1]), searchWords(raw, m.groupValues[2]))
        }
        OPEN_IN_APP_LAST.matchEntire(n)?.let { m ->
            return DeviceAction.OpenIn(outsideApp(m.groupValues[2]), searchWords(raw, m.groupValues[1]))
        }
        PLAY_SONG.matchEntire(n)?.let { m ->
            val video = Regex("^$VIDEO$").matches(m.groupValues[2])
            val q = searchWords(raw, m.groupValues[1])
            if (q.isEmpty() && !video) return DeviceAction.Media(MediaKey.PLAY) // "bir şarkı aç"
            return DeviceAction.OpenIn(if (video) OutsideApp.YOUTUBE else OutsideApp.MUSIC, q)
        }
        return null
    }

    private const val OPEN_VERB = "(?:ac|acar misin|acabilir misin|acsana|ac bakalim|goster|git|gir|baglan)(?:in|abilir misin|ir misin|sana)?"
    private val SITE_NAMED = Regex("^(.{2,40}?)\\s+(?:web\\s+)?(?:sitesi|sitesini|sitesine|web sitesini|internet sitesini|sayfasini|sayfasina)\\s+$OPEN_VERB$")
    private val SITE_DOMAIN = Regex("^(\\S+\\.\\S+)\\s+(?:sitesini\\s+|sitesine\\s+|adresini\\s+|adresine\\s+)?$OPEN_VERB$")
    private const val PURPOSE = "(rezervasyon|randevu|siparis|bilet)"
    private val BOOK_VIA = Regex("^$PURPOSE\\s+(?:yapmak\\s+|almak\\s+|vermek\\s+)?icin\\s+(.{2,40}?)(?:e|a|ye|ya|ne|na)?\\s+(?:baglan|git|gir|ac)\\w*$")
    private val BOOK_AT = Regex("^(.{2,40}?)(?:e|a|ye|ya|ne|na)\\s+$PURPOSE\\s+icin\\s+(?:baglan|git|gir)\\w*$")
    private val BOOK_FROM = Regex("^(.{2,40}?)(?:dan|den|tan|ten)\\s+$PURPOSE\\s+(?:yap|al|ver)\\w*$")
    /** Words that name a time or a device, not a place to book at ("yarından randevu al", "wifi'ye bağlan"). */
    private val NOT_SITES = Regex("^(?:yarin|bugun|aksam|sabah|haftaya|saat|wifi|wi fi|bluetooth|internet|bilgisayar|pc|kulaklik|hoparlor|telefon|rick)\\b")
    private val TLD = Regex("^([a-z0-9-]+(?:\\.[a-z0-9-]+)*?\\.(?:com\\.tr|gov\\.tr|edu\\.tr|org\\.tr|net\\.tr|bel\\.tr|com|net|org|io|app|dev|tr|co|me|info))(?:[a-z]{1,3})?$")

    /** "booking.comu" (the apostrophe is gone after normalising) → "booking.com"; null if not a domain. */
    fun domainOf(normalized: String): String? = TLD.matchEntire(normalized)?.groupValues?.get(1)?.takeIf { it.length in 4..80 }

    private val SHARE = Regex(
        "^(?:(?:bu|su|son|senin|verdigin|az onceki|onceki)\\s+)*(?:cevab\\w*|yanit\\w*|bunu|sunu|onu|metni|yaziyi)" +
            "\\s+(?:\\S+\\s+)?paylas\\w*(?:\\s+(?:misin|musun|lutfen))?$",
    )
    /** "Kasko poliçemde yazan telefon numarası kaç?" asks for a paper, not for a person (D143). */
    private val ON_PAPER = Regex("\\b(?:yazan|gecen|belirtilen|police\\w*|sozlesme\\w*|belge\\w*|fatura\\w*|kilavuz\\w*)\\b")
    private val SHOW_NUMBER = Regex(
        "^(?:bana\\s+)?(.+?)\\s+(telefon\\s+numara\\w*|cep\\s+numara\\w*|numara\\w*|telefonu|tel(?:efon)? no\\w*)" +
            "(?:\\s+(?:goster\\w*|ne|nedir|neydi|kac|kacti|soyle\\w*|ver\\w*|bul\\w*|getir\\w*|yaz\\w*|ac))?" +
            "(?:\\s+(?:misin|musun|mi|lutfen))?$",
    )
    private val NOT_OWNERS = Regex(
        "^(?:ben\\w*|sen\\w*|biz\\w*|rick\\w*|acil|polis\\w*|itfaiye\\w*|ambulans\\w*|ev\\w*|kapi\\w*|oda\\w*|siparis\\w*|kargo\\w*|" +
            "takip|hesab\\w*|hesap\\w*|iban\\w*|tc|kimlik\\w*|plaka\\w*|ayakkabi\\w*|beden\\w*|otobus\\w*|ucus\\w*|koltug\\w*|masa\\w*|bu|su|o|kac)$",
    )

    /** "Ahmet'in numarasını göster" → ShowNumber("Ahmet"); a call ("… numarasını ara") stays a call. */
    private fun showNumber(raw: String, n: String): DeviceAction.ShowNumber? {
        val m = SHOW_NUMBER.matchEntire(n) ?: return null
        val said = m.groupValues[1].trim()
        if (said.isEmpty() || said.any { it.isDigit() } || said.split(' ').size > 3 || NOT_OWNERS.matches(said) || ON_PAPER.containsMatchIn(said)) return null
        val word = original(raw, said).trim()
        val apostrophe = Regex("^(.+?)['’]\\S*$").matchEntire(word)
        val keyword = m.groupValues[2].let { it.startsWith("telefon") || it.startsWith("cep") || it.startsWith("tel ") }
        val stripped = apostrophe?.groupValues?.get(1)
            ?: Regex("^(.{3,}?)(?:[nN]?[iıuüİIUÜ][nN])$").matchEntire(word)?.groupValues?.get(1)
        if (stripped == null && !keyword) return null
        val name = (stripped ?: word).trim()
        return DeviceAction.ShowNumber(name, word.takeIf { apostrophe == null && it != name })
    }

    private fun openSite(raw: String, n: String): DeviceAction.OpenSite? {
        SITE_DOMAIN.matchEntire(n)?.let { m -> domainOf(m.groupValues[1])?.let { return DeviceAction.OpenSite(it) } }
        fun site(part: String): String? = part.trim().takeIf { it.length >= 2 && !NOT_SITES.containsMatchIn(it) }
            ?.let { contactName(upToApostrophe(raw, it)).trim().trimEnd('\'', '’') }?.takeIf { it.isNotBlank() }
        SITE_NAMED.matchEntire(n)?.let { m -> site(m.groupValues[1])?.let { return DeviceAction.OpenSite(it) } }
        BOOK_VIA.matchEntire(n)?.let { m -> site(m.groupValues[2])?.let { return DeviceAction.OpenSite(it, purposeWord(m.groupValues[1])) } }
        BOOK_AT.matchEntire(n)?.let { m -> site(m.groupValues[1])?.let { return DeviceAction.OpenSite(it, purposeWord(m.groupValues[2])) } }
        BOOK_FROM.matchEntire(n)?.let { m -> site(m.groupValues[1])?.let { return DeviceAction.OpenSite(it, purposeWord(m.groupValues[2])) } }
        return null
    }

    private fun purposeWord(w: String) = if (w == "siparis") "sipariş" else w

    /** [raw] keeps the user's own spelling for names, numbers and message text. */
    fun parse(raw: String, normalized: String = Turkish.normalize(raw).replace(Regex("[?.!]+$"), "").trim()): DeviceAction? {
        val n = normalized
        openIn(raw, n)?.let { return it }
        openSite(raw, n)?.let { return it }
        if (SHARE.matches(n)) return DeviceAction.Share()
        TORCH.matchEntire(n)?.let { return DeviceAction.Torch(on = Regex("^$ON").containsMatchIn(it.groupValues[1])) }
        if (SILENT.matches(n)) return DeviceAction.Volume(VolumeChange.SILENT_PHONE)
        VOLUME.matchEntire(n)?.let { m ->
            val w = m.groupValues[1]
            val change = when {
                w.startsWith("en yuksek") || w == "fulle" || w.startsWith("sonuna") -> VolumeChange.MAX
                w in setOf("ac", "artir", "yukselt") -> VolumeChange.UP
                w in setOf("kapat", "kapa", "sifirla") -> VolumeChange.MUTE
                else -> VolumeChange.DOWN
            }
            return DeviceAction.Volume(change)
        }
        if (PAUSE.matches(n)) return DeviceAction.Media(MediaKey.PAUSE)
        if (PLAY.matches(n)) return DeviceAction.Media(MediaKey.PLAY)
        if (NEXT.matches(n)) return DeviceAction.Media(MediaKey.NEXT)
        if (PREVIOUS.matches(n)) return DeviceAction.Media(MediaKey.PREVIOUS)
        PANEL.matchEntire(n)?.let { m ->
            val p = when (val w = m.groupValues[1]) {
                "bluetooth" -> SettingsPanel.BLUETOOTH
                "mobil veri", "internet" -> SettingsPanel.INTERNET
                "konum", "gps" -> SettingsPanel.LOCATION
                "ucak modu" -> SettingsPanel.AIRPLANE
                "parlaklik", "parlaklig", "ekran parlakligi" -> SettingsPanel.DISPLAY
                "pil tasarrufu", "guc tasarrufu" -> SettingsPanel.BATTERY_SAVER
                "ses ayarlari" -> SettingsPanel.SOUND
                else -> if (w.startsWith("rahatsiz")) SettingsPanel.DND else SettingsPanel.WIFI
            }
            val verb = m.groupValues[2]
            return DeviceAction.Panel(p, if (verb == "ac") true else if (verb.startsWith("kapa")) false else null)
        }
        if (BATTERY.matches(n)) return DeviceAction.Battery
        CALL_NUMBER.matchEntire(n)?.let { return DeviceAction.Call(it.groupValues[1].filter { c -> c.isDigit() || c == '+' }) }
        (SPOKEN_MESSAGE.matchEntire(raw.trim()) ?: SHORT_MESSAGE.matchEntire(raw.trim()))?.let { match ->
            val explicit = CONTACT_MARKER.matchEntire(match.groupValues[1] + " " + match.groupValues[2])
            val who = (explicit?.groupValues?.get(1) ?: match.groupValues[1]).trim()
            val body = (explicit?.groupValues?.get(2) ?: match.groupValues[2]).trim().trim('"', '“', '”', '«', '»')
            if (who.isNotBlank() && body.isNotBlank()) return DeviceAction.Message(who, body)
        }
        MESSAGE.matchEntire(n)?.let { m ->
            // "… mesaj at: …": what follows the colon is the message, word for word (its lines and its "lütfen" too).
            val colon = raw.indexOf(':')
            val dictated = colon > 0 && MESSAGE_VERB.containsMatchIn(Turkish.normalize(raw.take(colon)).trim())
            val text = (if (dictated) raw.substring(colon + 1) else original(raw, m.groupValues[2])).trim()
            val who = m.groupValues[1].takeIf { it.isNotBlank() }?.let { original(raw, it).trim().trimEnd('\'', '’') }
            if (text.isNotEmpty()) return DeviceAction.Message(who, text)
        }
        CALL_NAME.matchEntire(n)?.let { m ->
            val who = m.groupValues[1]
            // "beni ara", "Wikipedia'da kedi ara", "belgelerimde vergi ara" are not calls; "Ahmet'e
            // telefon et" names the person in the dative ("-e"), which is not a place.
            val dative = m.groupValues[2].startsWith("telefon")
            if (looksLikePerson(who, dative)) {
                return DeviceAction.Call(contactName(original(raw, who)))
            }
        }
        showNumber(raw, n)?.let { return it }
        NAVIGATE.matchEntire(n)?.let { m ->
            val place = m.groupValues[1].takeIf { it.isNotBlank() }?.let { upToApostrophe(raw, it).trim().trimEnd('\'', '’') }
                ?: contactName(original(raw, m.groupValues[2])) // "Kızılay'ı" → "Kızılay"
            if (place.isNotBlank()) return DeviceAction.Navigate(place)
        }
        return null
    }

    private val NOT_PEOPLE = setOf("beni", "bunu", "sunu", "onu", "bunlari", "internette", "googleda", "wikipediada", "kutuphanede", "kitaplikta", "hafizada", "belgelerde", "belgelerimde", "dosyalarda")

    private fun looksLikePerson(who: String, dative: Boolean = false): Boolean {
        val words = who.split(' ')
        if (words.size > 2 || words.first() in NOT_PEOPLE || " ve " in who) return false
        if (dative) return words.none { it in NOT_PEOPLE }
        // A place in the sentence ("Ankara'da otel ara") means searching, not calling: a person to call
        // carries the object ending ("Ahmet'i", "annemi") instead.
        return words.none { (it.length > 3 && Regex("(?:da|de|ta|te)$").containsMatchIn(it)) || it in NOT_PEOPLE }
    }

    /** "Annemi" → "Annem", "Ahmet'i" → "Ahmet": the accusative ending of a contact name. */
    fun contactName(said: String): String {
        val s = said.trim()
        val apo = s.indexOfAny(charArrayOf('\'', '’'))
        if (apo > 0) return s.substring(0, apo)
        val lower = Turkish.normalize(s)
        val vowels = "aeiou"
        return when {
            lower.length > 4 && (lower.endsWith("yi") || lower.endsWith("yu")) && lower[lower.length - 3] in vowels -> s.dropLast(2)
            lower.length > 3 && lower.last() in "iu" && lower[lower.length - 2] !in vowels -> s.dropLast(1)
            else -> s
        }
    }

    /**
     * The contact meant by [said] ("annemi", "Ahmet'e", "babam", "ahmete") among [contacts] (display
     * name → number), read on the device: case endings and "my" are tried off one by one, then the
     * name is matched whole, by one of its words, by its start, by a part.
     */
    fun findContact(said: String, contacts: List<Pair<String, String>>): Pair<String, String>? =
        findContacts(said, contacts).firstOrNull()

    /** A message draft must ask when the strongest match still has multiple numbers. */
    fun findContacts(said: String, contacts: List<Pair<String, String>>): List<Pair<String, String>> {
        val all = contacts.map { Triple(Turkish.normalize(it.first).replace(Regex("[^a-z0-9 ]"), " ").trim(), it.first, it.second) }
        for (want in nameForms(said)) {
            val tiers = listOf(
                all.filter { it.first == want },
                all.filter { it.first.split(Regex(" +")).any { w -> w == want } },
                all.filter { want.length >= 3 && it.first.startsWith(want) }.sortedBy { it.first.length },
                all.filter { want.length >= 4 && it.first.contains(want) }.sortedBy { it.first.length },
            )
            val hits = tiers.firstOrNull { it.isNotEmpty() } ?: continue
            return hits.map { it.second to it.third }.distinctBy { if ("@" in it.second) it.second else it.second.filter(Char::isDigit) }
        }
        return emptyList()
    }

    /** "annemi" → annemi, annem, anne; "ahmete" → ahmete, ahmet; "Ahmet'i" → ahmet. */
    fun nameForms(said: String): List<String> {
        val base = Turkish.normalize(said.substringBefore('\'').substringBefore('’')).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()
        if (base.isEmpty()) return emptyList()
        val out = linkedSetOf(base)
        fun strip(s: String): List<String> = listOf("yi", "yu", "ye", "ya", "ni", "nu", "ne", "na", "i", "u", "e", "a")
            .filter { s.length - it.length >= 3 && s.endsWith(it) }.map { s.dropLast(it.length) }
        val endings = strip(base)
        out += endings
        // "my": annem → anne, babam → baba, kardesim → kardes, ablam → abla.
        (listOf(base) + endings).forEach { s ->
            if (s.length >= 4 && s.endsWith("m")) {
                out += s.dropLast(1)
                if (s.length >= 5 && s[s.length - 2] in "iu") out += s.dropLast(2)
            }
        }
        return out.toList()
    }

    private fun original(raw: String, normalizedPart: String): String = Turkish.cutOriginal(raw, normalizedPart)

    /**
     * [part] in the user's own spelling, up to their apostrophe: a case ending the pattern took off
     * too much ("Kadıköy'e" → "kadiko" + "ye") is put back, because the apostrophe marks the name's end.
     */
    private fun upToApostrophe(raw: String, part: String): String {
        val o = original(raw, part)
        val at = raw.indexOf(o)
        if (o.isEmpty() || at < 0) return o
        val m = Regex("^(\\p{L}{0,3})['’]").find(raw.substring(at + o.length)) ?: return o
        return o + m.groupValues[1]
    }

    /** What Rick says while doing it. */
    fun describe(a: DeviceAction): String = when (a) {
        is DeviceAction.Torch -> if (a.on) "Fener açıldı." else "Fener kapatıldı."
        is DeviceAction.Volume -> when (a.change) {
            VolumeChange.UP -> "Sesi açtım."
            VolumeChange.DOWN -> "Sesi kıstım."
            VolumeChange.MUTE -> "Sesi kapattım."
            VolumeChange.MAX -> "Ses en yüksekte."
            VolumeChange.SILENT_PHONE -> "Telefon titreşime alındı."
        }
        is DeviceAction.Media -> when (a.key) {
            MediaKey.PLAY -> "Müzik çalıyor."
            MediaKey.PAUSE -> "Müzik durduruldu."
            MediaKey.NEXT -> "Sonraki şarkı."
            MediaKey.PREVIOUS -> "Önceki şarkı."
        }
        is DeviceAction.Panel -> "${a.panel.label} ayarı açılıyor" + when (a.wantOn) {
            true -> "; açmak için tek dokunuş yeter."
            false -> "; kapatmak için tek dokunuş yeter."
            null -> "."
        }
        DeviceAction.Battery -> "Pil durumuna bakıyorum."
        is DeviceAction.Call -> "${a.target} aranıyor."
        is DeviceAction.Message -> "Mesaj hazır" + (a.target?.let { ", alıcı $it" } ?: "") + "; göndermek için gönder tuşuna basın."
        is DeviceAction.Navigate -> "${a.place} için harita açılıyor."
        is DeviceAction.OpenIn -> when {
            a.query.isEmpty() -> "Hangisini açayım? Adını söyleyin."
            a.app == OutsideApp.GOOGLE -> "Google'da \"${a.query}\" aramasını açıyorum."
            a.app == OutsideApp.MUSIC -> "\"${a.query}\" açılıyor."
            a.app == OutsideApp.YOUTUBE -> "YouTube'da \"${a.query}\" sonuçlarını açıyorum; istediğinize dokunun."
            else -> "${a.app.inIt} \"${a.query}\" açılıyor."
        }
        is DeviceAction.Share -> "Paylaşma ekranını açıyorum; uygulamayı ve kişiyi siz seçip gönderirsiniz."
        is DeviceAction.ShowNumber -> "${a.name} rehberde aranıyor."
        is DeviceAction.OpenSite -> when {
            a.purpose != null && a.domain == null -> "${a.site} için ${a.purpose} sayfasını tarayıcıda arıyorum; ${a.purpose} işlemini orada siz yaparsınız."
            a.purpose != null -> "${a.site} tarayıcıda açılıyor; ${a.purpose} işlemini orada siz yaparsınız."
            a.domain == null -> "${a.site} sitesini tarayıcıda arıyorum."
            else -> "${a.site} tarayıcıda açılıyor."
        }
    }
}

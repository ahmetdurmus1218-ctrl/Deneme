package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * The phone's side of Rick's hands (D151): which apps are never read or touched, and what is said instead.
 * On the phone [PcWindow.exe] is the app's package name and [PcWindow.label] its name on the home screen.
 */
object PhoneApps {
    private val BROWSERS = setOf(
        "com.android.chrome", "org.mozilla.firefox", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native", "com.brave.browser", "com.sec.android.app.sbrowser",
        "com.yandex.browser", "com.duckduckgo.mobile.android", "com.vivaldi.browser", "com.mi.globalbrowser", "com.huawei.browser",
    )

    /** Money, passwords, codes and the state's own services: Rick does not even look there. */
    private val MONEY = Regex(
        "bank|finans|kredi|\\bkart(?:im|larim)?\\b|\\bcard\\b|wallet|cuzdan|payment|paypal|papara|ininal|tosla|paycell|hepsipay|paisa|param\\b|" +
            "(?:^|[.\\s])pay(?:[.\\s]|$)|odeme|binance|btcturk|paribu|crypto|kripto|coin|borsa|yatirim|getmidas|" +
            "ziraat|vakif|isbank|garanti|akbank|yapikredi|enpara|kuveyt|albaraka|fibabanka|hsbc|iscep|pozitron|\\bykb\\b|\\bteb\\b|cepteteb|cepsube|mobildeniz|spay\\b|gpay|sipay|pokus|\\bmoka\\b|juzdan|bonusflas|colendi|" +
            "istanbulkart|ankarakart|izmirimkart|kentkart|multinet|sodexo|pluxee|setcard|edenred|moneygram|western union|\\bwise\\b|revolut|metamask|ledger\\.live",
    )
    private val SECRETS = Regex("password|sifre|parola|authenticator|dogrulayici|bitwarden|keepass|lastpass|1password|dashlane|enpass|nordpass|proton\\.android\\.pass|azure\\.authenticator|\\bvault\\b")
    private val STATE = Regex("turkiye\\.gov|gov\\.tr|\\be-?devlet\\b|\\be-?nabiz\\b|enabiz|\\bmhrs\\b")
    private val SYSTEM = Regex("(?:^|\\.)settings(?:\\.|\\s|$)|packageinstaller|permissioncontroller|com\\.android\\.vending|com\\.google\\.android\\.gms|com\\.samsung\\.android\\.(?:lool|sm)|securitycenter|com\\.android\\.credentialmanager")

    fun isBrowser(pkg: String): Boolean = pkg in BROWSERS

    /** Why Rick neither reads nor touches this app; null: it may. */
    fun handsOff(pkg: String, label: String = ""): String? {
        val n = Turkish.normalize("$pkg $label")
        return when {
            pkg.isEmpty() -> "Öndeki uygulamanın ne olduğunu göremiyorum, o yüzden dokunmuyorum."
            SECRETS.containsMatchIn(n) -> "Şifre ve kod uygulamalarına bakmıyorum, dokunmuyorum."
            MONEY.containsMatchIn(n) -> "Banka, ödeme ve yatırım uygulamalarına bakmıyorum, dokunmuyorum; orayı siz kullanın."
            STATE.containsMatchIn(n) -> "e-Devlet ve e-Nabız gibi resmî uygulamalara dokunmuyorum; orayı siz kullanın."
            SYSTEM.containsMatchIn(n) -> "Telefonun ayar, izin ve mağaza ekranlarına dokunmuyorum; orayı siz kullanın."
            else -> null
        }
    }

    /** Apps where "Ara" rings someone; elsewhere it searches. */
    private val CALLS = Regex("dialer|contacts|incallui|com\\.whatsapp|telegram|\\bviber\\b|com\\.skype|securesms|\\bphone\\b|facebook\\.orca")
    private val CALL_WORDS = setOf("ara", "sesli arama", "goruntulu arama", "arama yap", "call", "voice call", "video call", "yeniden ara")

    fun rings(pkg: String, name: String): Boolean = CALLS.containsMatchIn(pkg.lowercase()) && PcNames.fold(name).let { n -> n in CALL_WORDS || n.startsWith("ara ") || n.startsWith("sesli arama") || n.startsWith("goruntulu arama") }

    private val LENGTH = Regex("\\b\\d+ (?:saat|dakika|saniye|dk|sn|hours?|minutes?|seconds?)\\b")

    /** A row of a video app: its name says how long it is ("… 4 dakika, 20 saniye … videoyu oynat"). */
    fun isVideo(name: String): Boolean = PcNames.fold(name).let { n -> LENGTH.containsMatchIn(n) && n.split(' ').size >= 5 || n.endsWith("videoyu oynat") || n.endsWith("play video") }

    /** The app the user means, when it is not on the screen: Rick's ordinary "… aç" opens it. */
    const val NO_KEYS = "Telefonda bu tuşun karşılığı yok. Ekrandaki düğmenin adını söylerseniz ona basarım."
}

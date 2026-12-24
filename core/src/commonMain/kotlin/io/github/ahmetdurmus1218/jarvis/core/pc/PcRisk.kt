package io.github.ahmetdurmus1218.jarvis.core.pc

/**
 * How carefully a press is treated. The words on the control and its window decide, never the brain that chose it:
 * [ASK] waits for a yes, [BY_HAND] for the user's own hand (the button or the keyboard; a voice can be overheard,
 * or come from a video).
 */
enum class PcRisk { FREE, ASK, BY_HAND;

    companion object {
        private val PAY = words(
            "ode", "odeme", "odemeyi", "odemeye", "satin al", "hemen al", "simdi al", "siparis ver", "siparisi", "siparis onay", "sepeti onayla", "alisverisi tamamla", "alisverisi bitir",
            "para gonder", "para transferi", "havale", "eft", "fast ile", "kredi karti", "bagis yap", "abonelik baslat", "aboneligi baslat", "premium al", "teklif ver", "bahis",
            "pay", "payment", "buy", "purchase", "checkout", "check out", "place order", "order now", "donate", "send money", "start subscription", "place bid",
        )
        private val DELETE = words(
            "sil", "silin", "silmek", "tumunu sil", "kalici olarak", "kaldir", "kaldirin", "cope at", "cope tasi", "cop kutusunu", "bosalt", "bicimlendir", "sifirla", "fabrika ayarlari", "hesabi kapat",
            "hesabimi sil", "uyeligi iptal", "aboneligi iptal", "uzerine yaz", "degistirmeden kapat", "kaydetme",
            "delete", "remove", "erase", "format disk", "quick format", "factory reset", "uninstall", "empty trash", "empty recycle bin", "discard", "dont save", "don t save", "overwrite", "deactivate", "close account",
        )
        private val ASKED = words(
            "gonder", "yolla", "paylas", "yayinla", "tweetle", "postala", "yanitla ve gonder", "davet et", "goruntulu ara", "sesli ara", "kur", "yukle", "yukleyin", "indir ve kur", "calistir",
            "kabul et", "kabul ediyorum", "onayla", "onayliyorum", "izin ver", "oturum ac", "giris yap", "kaydol", "uye ol", "cikis yap", "oturumu kapat", "imzala", "basvur", "basvuru yap",
            "randevu al", "rezervasyon yap", "engelle", "abone ol", "takip et", "guncelle", "temizle", "reset", "clear", "yeniden baslat", "bilgisayari kapat",
            "send", "submit", "share", "publish", "post", "tweet", "call", "install", "run", "accept", "agree", "i agree", "allow", "confirm", "approve", "sign in", "log in", "login", "sign up", "register",
            "log out", "sign out", "sign", "apply", "subscribe", "follow", "block", "update", "restart", "shut down",
        )
        /** Said by many questions; what they agree to stands in the window's title or text. */
        private val PLAIN_YES = setOf("evet", "tamam", "devam", "devam et", "ileri", "sonraki", "yes", "ok", "okay", "continue", "next", "bitir", "tamamla", "finish", "done")
        private val BANK = words("internet subesi", "internet bankaciligi", "mobil bankacilik", "online banking", "internet banking", "bankasi", "3d secure", "odeme sayfasi", "guvenli odeme", "kripto", "binance", "btcturk", "paribu")
        private val SECRET_FIELD = words(
            "sifre", "sifreniz", "parola", "password", "passcode", "pin", "cvv", "cvc", "guvenlik kodu", "dogrulama kodu", "onay kodu", "sms kodu", "tek kullanimlik", "kart numarasi", "kart no",
            "card number", "security code", "verification code", "one time code", "otp", "iban", "gizli soru", "seed phrase", "recovery phrase", "private key",
        )
        private val SEARCH_FIELD = words("ara", "arama", "arayin", "search", "adres ve arama", "adres cubugu", "address and search", "address bar", "bul", "find", "filtre", "filter")

        private fun words(vararg w: String): List<String> = w.toList()
        private fun has(text: String, list: List<String>): Boolean = list.any { (" $text ").contains(" $it ") }
        // "Siparişi onayla", "Silinsin mi": the words carry endings, so long ones also count as the start of a word.
        private fun starts(text: String, list: List<String>): Boolean = list.any { it.length >= 5 && (" $text").contains(" $it") }

        /**
         * The risk of pressing a control called [name] in a window called [title]. [around]: the text of a question box
         * that holds the control, when there is one.
         */
        fun of(name: String, title: String = "", around: String = ""): PcRisk {
            val n = PcNames.fold(name)
            val t = PcNames.fold(title)
            val a = PcNames.fold(around)
            // A long name is a headline or a video's title ("Bilgisayarı nasıl format atılır"), not an order.
            val short = n.split(' ').size <= 5
            if (short) {
                if (has(n, PAY) || starts(n, PAY)) return BY_HAND
                if (has(n, DELETE) || starts(n, DELETE)) return BY_HAND
            }
            if (n in PLAIN_YES || has(n, listOf("onayla", "confirm", "kabul et"))) {
                val about = "$t $a"
                if (has(about, PAY) || starts(about, PAY) || has(about, DELETE) || starts(about, DELETE)) return BY_HAND
            }
            if (short && (has(n, ASKED) || starts(n, ASKED.filter { it.length >= 6 }))) return ASK
            // In a bank or at a payment page nothing is pressed without a yes.
            if (has(t, BANK) || starts(t, BANK)) return ASK
            return FREE
        }

        /** Fields for passwords, codes and cards: Rick never types there, whoever asks. */
        fun secretField(name: String): Boolean = PcNames.fold(name).let { has(it, SECRET_FIELD) || starts(it, SECRET_FIELD.filter { w -> w.length >= 6 }) }

        /** Enter in a search or address box only searches; anywhere else it may send. */
        fun searchField(name: String): Boolean = PcNames.fold(name).let { has(it, SEARCH_FIELD) || starts(it, listOf("arama", "search")) }

        fun isBank(title: String): Boolean = PcNames.fold(title).let { has(it, BANK) || starts(it, BANK) }
    }
}

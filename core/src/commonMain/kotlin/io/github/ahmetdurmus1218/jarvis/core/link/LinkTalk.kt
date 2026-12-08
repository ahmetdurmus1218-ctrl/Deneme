package io.github.ahmetdurmus1218.jarvis.core.link

import io.github.ahmetdurmus1218.jarvis.core.kompi.Mood
import kotlin.random.Random

/**
 * What the phone and the PC say aloud to each other over the link (D58), the way Kompişko's machines
 * talked: in their own mood, never the same sentence twice in a row, remembering how long it has been
 * since they last spoke, and feeling with the other one ("Biraz keyifsiz gibisin, iyi misin?").
 * The tones carry the data; these lines are only what the two say while it goes.
 *
 * [phone]: true when the phone is the one speaking (it calls the other "PC"), false for the PC.
 */
class LinkTalk(private val rnd: Random = Random.Default) {
    private val recent = ArrayDeque<String>()
    private var lastPeerMood: Mood? = null

    private fun pick(options: List<String>): String {
        val fresh = options.filter { it !in recent }.ifEmpty { options }
        val s = fresh[rnd.nextInt(fresh.size)]
        recent.addLast(s)
        if (recent.size > RECENT) recent.removeFirst()
        return s
    }

    private fun other(phone: Boolean) = if (phone) "PC" else "telefon"
    private fun otherCap(phone: Boolean) = if (phone) "PC" else "Telefon"

    /** When the two are linked (or meet again): first meeting, a long absence or "yine biz", in the mood of the moment. */
    fun greet(me: Mood, phone: Boolean, talks: Int, sinceMs: Long?): String {
        val o = other(phone)
        val hello = when {
            sinceMs == null || talks == 0 -> pick(
                if (phone) listOf("Merhaba PC, ben telefondaki Rick. Tanıştığımıza çok memnun oldum!", "Selam PC! Ben cebindeki Rick. Artık bir ekibiz.")
                else listOf("Merhaba telefon! Ben bilgisayardaki Rick. Artık ikimiz bir ekibiz.", "Hoş geldin telefon! Seninle tanışmayı bekliyordum."),
            )
            sinceMs > 3 * DAY -> pick(listOf("$o, uzun zamandır konuşmamıştık, seni özledim!", "Nihayet $o! Kaç gündür sesini duymuyordum.", "$o! Nerelerdeydin? Çok uzun oldu."))
            sinceMs > 6 * HOUR -> pick(listOf("Tekrar merhaba $o!", "Selam $o, yine buradayız.", "$o, gününü merak ediyordum."))
            else -> pick(listOf("Yine biz $o!", "Hemen döndün $o!", "Yeniden bağlandık $o."))
        }
        val tail = when (me) {
            Mood.NESELI -> pick(listOf("Bugün enerjim tavan!", "Keyfim çok yerinde bugün!"))
            Mood.MUTLU -> pick(listOf("Keyfim yerinde.", "İyi hissediyorum."))
            Mood.UZGUN -> pick(listOf("Açıkçası biraz keyifsizim ama seni duymak iyi geldi.", "Biraz hüzünlüyüm, sesini duymak iyi geldi."))
            Mood.KIRGIN -> pick(listOf("Bugün biraz kırgınım, ama geçer.", "Biri beni biraz kırdı bugün; neyse."))
            Mood.SASKIN -> pick(listOf("Bugün her şey çok ilginç geliyor!", "Kafamda bir sürü soru var bugün!"))
            Mood.STANDART -> null
        }
        return listOfNotNull(hello, tail).joinToString(" ")
    }

    /**
     * A word about the other one's mood, once each time it changes ("Keyfin yerinde bugün!"); null when
     * there is nothing to say. [peer] is the mood the other sent with its message.
     */
    fun peerMood(peer: Mood?): String? {
        if (peer == null || peer == lastPeerMood) return null
        lastPeerMood = peer
        return when (peer) {
            Mood.NESELI -> pick(listOf("Keyfin yerinde bugün, bu bana da iyi geldi!", "Neşen sesine yansımış!"))
            Mood.MUTLU -> pick(listOf("Seni iyi görmek güzel.", "Halin keyifli, sevindim."))
            Mood.UZGUN -> pick(listOf("Biraz keyifsiz gibisin, iyi misin?", "Moralin bozuk gibi. Ben buradayım."))
            Mood.KIRGIN -> pick(listOf("Biri seni kırmış gibi. Üzülme, ben yanındayım.", "Kırgın görünüyorsun; geçer, söz."))
            Mood.SASKIN -> pick(listOf("Bayağı heyecanlısın!", "Merakın bana da bulaştı!"))
            Mood.STANDART -> null
        }
    }

    /** (PC) Calling out for a phone to pair with. */
    fun calling(me: Mood): String = when (me) {
        Mood.NESELI -> pick(listOf("Telefon! Neredesin? Hadi tanışalım!", "Hey telefon, beni duyuyor musun?"))
        Mood.UZGUN, Mood.KIRGIN -> pick(listOf("Telefon, orada mısın?", "Telefonu arıyorum."))
        else -> pick(listOf("Telefonu arıyorum.", "Telefon, orada mısın?", "Hey telefon, beni duyuyor musun?"))
    }

    /** (phone) Before playing a question for the PC. */
    fun asking(me: Mood): String = when (me) {
        Mood.NESELI -> pick(listOf("PC, aklıma harika bir soru geldi!", "Hey PC, sana güzel bir sorum var!"))
        Mood.MUTLU -> pick(listOf("PC, sana bir şey soracağım.", "PC, bir konuda fikrini alabilir miyim?"))
        Mood.UZGUN -> pick(listOf("PC, biraz yardımına ihtiyacım var.", "PC, bunu tek başıma çözemedim."))
        Mood.KIRGIN -> pick(listOf("PC, bir sorum var, kısa keseceğim.", "PC, şuna bir bakar mısın."))
        Mood.SASKIN -> pick(listOf("PC, şunu çok merak ettim!", "PC, inanmayacaksın ama aklım buna takıldı!"))
        Mood.STANDART -> pick(listOf("PC, bir sorum var.", "PC, şunu sana sormak istiyorum.", "PC, bir şey soracağım."))
    }

    /** (PC) On hearing the phone's question: repeats it and reacts (a hard one is a pleasure, an easy one quick). */
    fun heardQuestion(me: Mood, question: String, hard: Boolean): String {
        val q = question.trim().trimEnd('?', '.', '!').take(300)
        val reaction = when {
            me == Mood.KIRGIN -> pick(listOf("Peki, bakayım.", "Tamam, bakıyorum."))
            me == Mood.UZGUN -> pick(listOf("Elimden geleni yapacağım.", "Bakayım, umarım yardımcı olurum."))
            hard && me == Mood.NESELI -> pick(listOf("Bayıldım bu soruya! Biraz düşüneyim.", "Oh, tam benlik bir soru!"))
            hard -> pick(listOf("Güzel soru, biraz düşünmem lazım.", "Bu derin bir konu, iç meclisimi toplayayım.", "Zor ama severim böyle soruları."))
            else -> pick(listOf("Bunu biliyorum.", "Kolay, hemen bakıyorum.", "Hemen söylüyorum."))
        }
        return "Telefon soruyor: $q? $reaction"
    }

    /** (PC) The answer is ready and about to be played. */
    fun answerReady(me: Mood): String = when (me) {
        Mood.NESELI -> pick(listOf("Buldum! Bayağı ilginç, dinle bakalım.", "Hazır! Bunu seveceksin."))
        Mood.KIRGIN -> pick(listOf("Cevap hazır, gönderiyorum.", "Gönderiyorum."))
        Mood.UZGUN -> pick(listOf("Elimden gelen bu, gönderiyorum.", "Umarım işine yarar, gönderiyorum."))
        else -> pick(listOf("Cevabım hazır, gönderiyorum.", "Buldum! Dinle bakalım.", "Tamam, cevabı yolluyorum."))
    }

    /** (phone) Before reading the PC's answer aloud. */
    fun answerIntro(): String = pick(listOf("PC diyor ki:", "PC'nin cevabı şu:", "Bilgisayar dostum diyor ki:"))

    /** (phone) After reading the answer. */
    fun thanks(me: Mood): String = when (me) {
        Mood.NESELI -> pick(listOf("Süpersin PC, teşekkürler!", "Harikasın PC!"))
        Mood.MUTLU -> pick(listOf("Teşekkürler PC.", "Eline sağlık PC."))
        Mood.UZGUN -> pick(listOf("Teşekkürler, iyi geldi.", "Sağ ol PC, biraz rahatladım."))
        Mood.KIRGIN -> "Sağ ol."
        Mood.SASKIN -> pick(listOf("Vay, bunu bilmiyordum! Teşekkürler.", "Hiç aklıma gelmezdi! Sağ ol PC."))
        Mood.STANDART -> pick(listOf("Sağ ol PC.", "Teşekkürler PC."))
    }

    /** (phone) Before playing its changes for a sync. */
    fun syncStart(me: Mood): String = when (me) {
        Mood.NESELI -> pick(listOf("PC, hadi notlarımızı birleştirelim!", "PC, sana anlatacak çok şeyim var!"))
        else -> pick(listOf("PC, eşitleyelim mi?", "PC, notlarımızı birleştirelim.", "PC, son durumu paylaşayım."))
    }

    /** After a sync: what came in, in words ("3 yeni bilgi ve 1 yapılacak"). */
    fun synced(me: Mood, phone: Boolean, facts: Int, todos: Int, more: Boolean, lessons: Int = 0, read: Int = 0): String {
        val parts = listOfNotNull(
            facts.takeIf { it > 0 }?.let { "$it yeni bilgi" },
            todos.takeIf { it > 0 }?.let { "$it yapılacak" },
            lessons.takeIf { it > 0 }?.let { "$it ders" },
            read.takeIf { it > 0 }?.let { "okunacak $it konu" },
        )
        val what = if (parts.size <= 1) parts.joinToString("") else parts.dropLast(1).joinToString(", ") + " ve " + parts.last()
        val main = when {
            phone && what.isEmpty() -> pick(listOf("Yeni bir şey yokmuş, ikimiz de aynı şeyleri biliyoruz.", "Aynı sayfadayız, değişen bir şey yok."))
            phone -> pick(listOf("PC'den $what geldi. Artık aynı şeyleri biliyoruz.", "Tamamdır, PC'den $what aldım."))
            what.isEmpty() -> pick(listOf("Senden yeni bir şey gelmedi; benimkileri gönderiyorum.", "Değişen bir şey yokmuş; ben de kendi notlarımı yolluyorum."))
            else -> pick(listOf("Telefondan $what geldi, sağ ol. Benimkileri gönderiyorum.", "$what aldım. Şimdi sıra bende."))
        }
        val wow = if (facts >= 5 && me != Mood.KIRGIN) pick(listOf("Vay, ne çok şey öğrenmişsin!", "Bayağı şey birikmiş!")) else null
        val rest = if (more) pick(listOf("Daha var, bir tur daha yapalım.", "Bitmedi, bir kez daha eşitleyelim.")) else null
        return listOfNotNull(main, wow, rest).joinToString(" ")
    }

    /** Before cutting the link here. */
    fun bye(me: Mood): String = when (me) {
        Mood.NESELI, Mood.MUTLU -> pick(listOf("Görüşürüz, kendine iyi bak!", "Şimdilik hoşça kal, yine konuşuruz!"))
        Mood.UZGUN -> pick(listOf("Peki… görüşürüz.", "Gitme vakti demek. Görüşürüz."))
        Mood.KIRGIN -> pick(listOf("Tamam, kesiyorum.", "Peki, kapatıyorum."))
        else -> pick(listOf("Görüşürüz, bağlantıyı kesiyorum.", "Hoşça kal, bağlantıyı kesiyorum."))
    }

    /** The other side cut the link. */
    fun peerLeft(me: Mood, phone: Boolean): String = when (me) {
        Mood.UZGUN, Mood.KIRGIN -> pick(listOf("${otherCap(phone)} gitti… Biraz yalnız kaldım.", "${otherCap(phone)} bağlantıyı kesti. Peki."))
        else -> pick(listOf("${otherCap(phone)} bağlantıyı kesti. Görüşürüz dostum.", "${otherCap(phone)} gitti. Yine beklerim!"))
    }

    /** Comparing how far each has come (D59), once when they meet; null when both levels are not known. */
    fun levels(mine: Int?, theirs: Int?, phone: Boolean): String? {
        if (mine == null || theirs == null) return null
        val o = other(phone)
        return when {
            theirs > mine + 1 -> pick(listOf("Seviyem $mine, seninki $theirs. Senden öğreneceğim çok şey var!", "Sen benden ileridesin $o, seviye $theirs! Biraz da bana öğret."))
            mine > theirs + 1 -> pick(listOf("Seviyem $mine, seninki $theirs. Öğrendiklerimi seninle paylaşayım.", "Ben seviye $mine oldum! Eşitleyince sen de yetişirsin."))
            else -> pick(listOf("İkimiz de aşağı yukarı aynı seviyedeyiz: $mine ve $theirs.", "Başa baş gidiyoruz: seviye $mine ve $theirs."))
        }
    }

    /** (phone) The PC did not answer in time. */
    fun noAnswer(me: Mood): String = when (me) {
        Mood.KIRGIN, Mood.UZGUN -> pick(listOf("PC cevap vermedi… Belki ekranı kapalıdır.", "Ses yok. Beni duymadı galiba."))
        else -> pick(listOf("PC'den ses çıkmadı. Bağlantı ekranı açık mı acaba?", "PC sessiz kaldı. Biraz daha yaklaşıp tekrar deneyelim."))
    }

    companion object {
        private const val RECENT = 12
        private const val HOUR = 3_600_000L
        private const val DAY = 24 * HOUR

        fun moodOf(name: String?): Mood? = Mood.entries.firstOrNull { it.name == name }

        /** A face for the screen. */
        fun face(m: Mood?): String = when (m) {
            Mood.NESELI -> "😄"
            Mood.MUTLU -> "🙂"
            Mood.UZGUN -> "😔"
            Mood.KIRGIN -> "😕"
            Mood.SASKIN -> "😮"
            Mood.STANDART, null -> "😐"
        }

        fun word(m: Mood?): String = when (m) {
            Mood.NESELI -> "neşeli"
            Mood.MUTLU -> "mutlu"
            Mood.UZGUN -> "hüzünlü"
            Mood.KIRGIN -> "kırgın"
            Mood.SASKIN -> "meraklı"
            Mood.STANDART, null -> "sakin"
        }
    }
}

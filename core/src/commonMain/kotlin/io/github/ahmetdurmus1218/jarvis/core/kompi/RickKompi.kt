package io.github.ahmetdurmus1218.jarvis.core.kompi

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Kompi inside Rick (D57). Every message is heard by Kompi first, which costs under a millisecond and
 * gives Rick three things the language model cannot give quickly:
 * - family and people facts ("Kızımın adı Elif") are learned at once, without the model;
 * - "Kızımın adı ne?" is answered at once from memory, before the model is even asked;
 * - a mood that follows the conversation (pleased by thanks, hurt by insults) and fades with time.
 * Without a language model, Kompi is also the one who chats.
 *
 * Its state is fixed in size (holographic memory, D54): about 350 KB saved, however much it learns.
 */
class RickKompi(private val store: TextStore? = null, seed: Long = 7L) {
    private val kompi = Kompi(seed)
    private val lock = Mutex()

    init {
        store?.read(FILE)?.let { kompi.load(it) }
    }

    val mood: Mood get() = kompi.duygu.mood

    /** Kompi's answer to [text]. With [learn] false (memory off) nothing is written to memory. */
    suspend fun hear(text: String, now: Long, learn: Boolean): Reply = lock.withLock {
        val r = kompi.reply(text, now = now, learn = learn)
        store?.write(FILE, kompi.save())
        r
    }

    /** The user emptied Rick's memory: Kompi forgets too. */
    suspend fun forgetAll() = lock.withLock {
        kompi.clearMemory()
        store?.write(FILE, kompi.save())
    }

    companion object {
        const val FILE = "kompi.json"

        /**
         * [r] answered from memory, surely, and Rick's own memory list (what the user sees and can
         * delete) still says the same: only then is it said without the model.
         */
        fun instantAnswer(r: Reply, facts: List<Fact>): String? {
            if (r.kind != ReplyKind.HAFIZA_CEVAP) return null
            val rec = r.recall ?: return null
            if (rec.strength < Kompi.WEAK) return null
            val word = Turkish.normalize(rec.word)
            if (word.length < 2 || facts.none { Turkish.normalize(it.text).contains(word) }) return null
            return r.text
        }

        /** The mood as a line for the language model (null when there is nothing to say). */
        fun moodLine(m: Mood): String? = when (m) {
            Mood.STANDART -> null
            Mood.MUTLU -> "mutlu"
            Mood.NESELI -> "neşeli"
            Mood.UZGUN -> "biraz hüzünlü"
            Mood.KIRGIN -> "biraz kırgın (kullanıcı sert konuştu)"
            Mood.SASKIN -> "şaşkın ve meraklı"
        }?.let { "Ruh hâlin: $it. Tonuna hafifçe yansısın; abartma, cevabın doğruluğunu etkilemesin." }
    }
}

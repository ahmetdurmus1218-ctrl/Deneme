package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.link.FrameAssembler
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCodec
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCrypto
import io.github.ahmetdurmus1218.jarvis.core.link.LinkFrames
import io.github.ahmetdurmus1218.jarvis.core.link.LinkMessage
import io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint
import io.github.ahmetdurmus1218.jarvis.core.link.LinkPairing
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.link.LinkStateStore
import io.github.ahmetdurmus1218.jarvis.core.link.LinkSync
import io.github.ahmetdurmus1218.jarvis.core.link.SoundModem
import io.github.ahmetdurmus1218.jarvis.core.link.SoundReceiver
import io.github.ahmetdurmus1218.jarvis.core.link.SyncedMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoList
import kotlinx.coroutines.test.runTest
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkTest {
    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    /** What a phone speaker → room → PC microphone does to the sound, roughly. */
    private fun room(sound: FloatArray, from: Int, to: Int, rnd: Random, noise: Float = 0.02f, gain: Float = 0.25f, echoMs: Int = 12): FloatArray {
        val lead = FloatArray(rnd.nextInt(from / 3)) // starts at any moment
        val src = lead + sound + FloatArray(from / 5)
        val echo = from * echoMs / 1000
        val withEcho = FloatArray(src.size) { i -> src[i] + if (i >= echo) 0.35f * src[i - echo] else 0f }
        val n = (withEcho.size.toLong() * to / from).toInt()
        return FloatArray(n) { i ->
            val x = i.toDouble() * from / to
            val k = x.toInt().coerceAtMost(withEcho.size - 2)
            val f = (x - k).toFloat()
            gain * (withEcho[k] * (1 - f) + withEcho[k + 1] * f) + noise * gaussian(rnd)
        }
    }

    private fun gaussian(r: Random): Float {
        val u = r.nextDouble().coerceAtLeast(1e-9); val v = r.nextDouble()
        return (sqrt(-2 * kotlin.math.ln(u)) * kotlin.math.cos(2 * kotlin.math.PI * v)).toFloat()
    }

    private fun listen(rx: SoundReceiver, audio: FloatArray, rnd: Random): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        var i = 0
        while (i < audio.size) {
            val n = minOf(audio.size - i, 100 + rnd.nextInt(3000))
            out += rx.feed(audio.copyOfRange(i, i + n))
            i += n
        }
        return out
    }

    @Test
    fun aFrameCrossesTheRoom() {
        val rnd = Random(1)
        repeat(6) { trial ->
            val data = Random(trial).nextBytes(1 + Random(trial).nextInt(SoundModem.MAX_FRAME))
            val (from, to) = listOf(48_000 to 16_000, 44_100 to 16_000, 48_000 to 48_000, 44_100 to 48_000)[trial % 4]
            val heard = listen(SoundReceiver(to), room(SoundModem.encode(data, from), from, to, rnd), rnd)
            assertEquals(1, heard.size, "trial $trial ($from → $to Hz)")
            assertContentEquals(data, heard.single())
        }
    }

    @Test
    fun framesBackToBackAndAQuietPhone() {
        val rnd = Random(2)
        val frames = List(4) { Random(10 + it).nextBytes(80) }
        val sound = frames.map { SoundModem.encode(it, 48_000) }.reduce { a, b -> a + b }
        val heard = listen(SoundReceiver(16_000), room(sound, 48_000, 16_000, rnd, noise = 0.004f, gain = 0.03f), rnd)
        assertEquals(frames.map { it.toList() }, heard.map { it.toList() })
    }

    @Test
    fun noiseAloneOrSpeechLikeSoundGivesNothing() {
        val rnd = Random(3)
        val noise = FloatArray(16_000 * 5) { 0.2f * gaussian(rnd) }
        val tones = FloatArray(16_000 * 5) { i -> (0.3 * kotlin.math.sin(2 * kotlin.math.PI * (300 + (i / 1600) * 40) * i / 16_000.0)).toFloat() }
        assertTrue(listen(SoundReceiver(16_000), noise + tones, rnd).isEmpty())
    }

    @Test
    fun aDamagedFrameIsRepairedOrDropped() {
        val rnd = Random(4)
        val data = ByteArray(60) { it.toByte() }
        // A short gap (a cough over two symbols): Reed–Solomon repairs it.
        val sound = SoundModem.encode(data, 16_000)
        val mid = sound.size / 2
        for (i in mid until mid + 16_000 * 80 / 1000) sound[i] = 0f
        assertEquals(listOf(data.toList()), listen(SoundReceiver(16_000), sound + FloatArray(8000), rnd).map { it.toList() })
        // Even half a second of silence is only "doubtful" symbols, which the code fills in.
        val gap = SoundModem.encode(data, 16_000)
        for (i in mid until mid + 16_000 / 2) gap[i] = 0f
        assertEquals(listOf(data.toList()), listen(SoundReceiver(16_000), gap + FloatArray(8000), rnd).map { it.toList() })
        // A whole second lost: too much to repair, and nothing wrong is passed on.
        val worse = SoundModem.encode(data, 16_000)
        for (i in mid - 16_000 / 2 until mid + 16_000 / 2) worse[i] = 0f
        assertTrue(listen(SoundReceiver(16_000), worse + FloatArray(8000), rnd).isEmpty())
    }

    @Test
    fun sealedMessagesOpenOnlyWithTheKey() {
        val key = LinkCrypto.randomBytes(32)
        val m = LinkMessage.Ask(7, "Kara delikler neden kara?")
        val bytes = LinkCodec(key, LinkRole.PHONE).encode(m)
        assertEquals(m, LinkCodec(key, LinkRole.PC).decode(bytes))
        assertNull(LinkCodec(key, LinkRole.PHONE).decode(bytes), "a device's own sound, heard back, is not taken")
        assertNull(LinkCodec(LinkCrypto.randomBytes(32), LinkRole.PC).decode(bytes))
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        assertNull(LinkCodec(key, LinkRole.PC).decode(bytes))
    }

    @Test
    fun framesArriveInAnyOrderAndMissingOnesAreNamed() {
        val bytes = Random(5).nextBytes(1000)
        val frames = LinkFrames.split(42, bytes, 116)
        val asm = FrameAssembler()
        frames.drop(2).shuffled(Random(6)).forEach { assertNull(asm.feed(it)) }
        assertEquals(listOf(0, 1), asm.missing(42))
        assertNull(asm.feed(frames[1]))
        val whole = asm.feed(frames[0])
        assertNotNull(whole)
        assertContentEquals(bytes, whole.second)
    }

    private class Side {
        val files = Mem()
        val state = LinkStateStore(files)
        var t = 1_000L
        val memory = SyncedMemoryStore(InMemoryMemoryStore { t }, state) { t }
        val todos = TodoList(files) { t }
        val sync = LinkSync(memory, todos, state) { t }
    }

    /** [frames] played by one side and heard by [to] through the room (phone and PC speakers are both 48 kHz). */
    private suspend fun hear(frames: List<ByteArray>, to: LinkEndpoint, rnd: Random, rate: Int = 16_000): List<LinkEndpoint.Reply> {
        if (frames.isEmpty()) return emptyList()
        val sound = frames.map { SoundModem.encode(it, 48_000) }.reduce { a, b -> a + b }
        return listen(SoundReceiver(rate), room(sound, 48_000, rate, rnd), rnd).map { to.onFrame(it) }
    }

    private fun List<LinkEndpoint.Reply>.events() = mapNotNull { it.event }
    private fun List<LinkEndpoint.Reply>.played() = flatMap { it.play }

    private fun endpoints(pcSide: Side, phoneSide: Side) =
        LinkEndpoint(LinkRole.PC, pcSide.state, pcSide.sync) { "Masaüstü" } to
            LinkEndpoint(LinkRole.PHONE, phoneSide.state, phoneSide.sync) { "Telefon" }

    @Test
    fun pairingAgreesOnAKeyThatIsNeverPlayed() = runTest {
        val a = LinkCrypto.newKeyPair()
        val b = LinkCrypto.newKeyPair()
        val s1 = LinkCrypto.agree(a.first, b.second)!!
        assertContentEquals(s1, LinkCrypto.agree(b.first, a.second))
        assertNull(LinkCrypto.agree(a.first, byteArrayOf(1, 2, 3)))
        val k = LinkPairing.key(s1, a.second, b.second)
        assertEquals(32, k.size)
        assertEquals(4, LinkPairing.checkCode(k).length)
        val heard = LinkPairing.read(LinkPairing.offer(a.second, "PC"))!!
        assertTrue(heard.offer)
        assertContentEquals(a.second, heard.publicKey)
        assertEquals("PC", heard.name)
        assertNull(LinkPairing.read("RK1:abc".encodeToByteArray()))
    }

    @Test
    fun pairAskSyncAndCut() = runTest {
        val rnd = Random(7)
        val pcSide = Side()
        val phoneSide = Side()
        val (pc, phone) = endpoints(pcSide, phoneSide)

        // Pairing: the PC plays its offer, the phone answers (public key + hello), the PC confirms.
        pc.startPairing()
        val offer = hear(pc.pairingOffer(), phone, rnd)
        val phoneCode = offer.events().filterIsInstance<LinkEndpoint.Event.Code>().single()
        assertEquals("Masaüstü", phoneCode.peer)
        assertFalse(phone.paired)
        val atPc = hear(offer.played(), pc, rnd)
        val pcCode = atPc.events().filterIsInstance<LinkEndpoint.Event.Code>().single()
        assertEquals(phoneCode.code, pcCode.code, "both screens show the same code")
        assertTrue(LinkEndpoint.Event.Paired in atPc.events())
        assertTrue(pc.paired)
        assertFalse(pc.pairing)
        assertEquals("Telefon", pc.peerName)
        assertTrue(LinkEndpoint.Event.Paired in hear(atPc.played(), phone, rnd).events())
        assertTrue(phone.paired)
        assertEquals(pc.checkCode, phone.checkCode)

        // A question by sound, the receipt and the answer by sound.
        val (id, ask) = phone.ask("Kara delikler neden kara?")!!
        val asked = hear(ask.frames, pc, rnd)
        val q = asked.events().filterIsInstance<LinkEndpoint.Event.Ask>().single()
        assertEquals("Kara delikler neden kara?", q.question)
        assertTrue(hear(asked.played(), phone, rnd).events().any { it is LinkEndpoint.Event.Received && it.busy })
        val long = (1..200).joinToString(" ") { "olay${(it * 7919) % 1009}" }
        val answer = pc.answer(q.id, "Işık bile kaçamadığı için.", long)!!
        assertTrue(answer.frames.size > 1, "a long answer takes several bursts")
        val got = hear(answer.frames, phone, rnd).events().filterIsInstance<LinkEndpoint.Event.Answer>().single()
        assertEquals(id, got.id)
        assertEquals("Işık bile kaçamadığı için.", got.text)

        // Sync: what each side knows reaches the other; deletions stay deleted.
        phoneSide.memory.add("Kullanıcının kızının adı Elif.")
        phoneSide.todos.add("Süt al")
        pcSide.memory.add("Kullanıcı satranç sever.")
        pcSide.t = 2_000; phoneSide.t = 2_000
        val toPc = phone.syncMessage()!!
        assertTrue(toPc.frames.sumOf { it.size } < 400, "a small sync is a few hundred bytes")
        val atPc2 = hear(toPc.frames, pc, rnd)
        assertTrue(atPc2.events().any { it is LinkEndpoint.Event.Synced })
        assertTrue(pcSide.memory.list().any { it.text == "Kullanıcının kızının adı Elif." })
        assertEquals(listOf("Süt al"), pcSide.todos.items().map { it.text })
        assertTrue(hear(atPc2.played(), phone, rnd).events().any { it is LinkEndpoint.Event.Synced })
        assertTrue(phoneSide.memory.list().any { it.text == "Kullanıcı satranç sever." })

        // Delete on the PC, tick on the phone, sync again.
        pcSide.t = 3_000; phoneSide.t = 3_000
        pcSide.memory.list().first { it.text.contains("Elif") }.let { pcSide.memory.remove(it.id) }
        phoneSide.todos.setDone(phoneSide.todos.items().single().id)
        val back = hear(phone.syncMessage()!!.frames, pc, rnd)
        assertTrue(pcSide.todos.items().single().done)
        hear(back.played(), phone, rnd)
        assertFalse(phoneSide.memory.list().any { it.text.contains("Elif") }, "deleted on the PC, deleted on the phone")
        // Nothing new: the next sync is nearly empty (nothing echoed back).
        val quiet = phone.syncMessage()!!
        assertTrue(quiet.frames.single().size < 120, "${quiet.frames.single().size} bytes")

        // Cutting the link: the phone says bye and forgets; the PC forgets on hearing it.
        val bye = phone.forget()!!
        assertFalse(phone.paired)
        assertTrue(LinkEndpoint.Event.Unpaired in hear(bye.frames, pc, rnd).events())
        assertFalse(pc.paired)
    }

    @Test
    fun aBigSyncComesInShortRounds() = runTest {
        val rnd = Random(9)
        val pcSide = Side()
        val phoneSide = Side()
        val (pc, phone) = endpoints(pcSide, phoneSide)
        pc.startPairing()
        val offer = hear(pc.pairingOffer(), phone, rnd)
        hear(hear(offer.played(), pc, rnd).played(), phone, rnd)
        assertTrue(phone.paired && pc.paired)
        repeat(60) { i -> phoneSide.t = 10_000L + i; phoneSide.memory.add("Kullanıcının ${i + 1}. notu: toplantı saat ${i % 12 + 1}'de.") }
        var rounds = 0
        while (true) {
            rounds++
            val out = phone.syncMessage()!!
            assertTrue(out.frames.size <= 6, "${out.frames.size} bursts in one round")
            val atPc = hear(out.frames, pc, rnd)
            val synced = atPc.events().filterIsInstance<LinkEndpoint.Event.Synced>().single()
            hear(atPc.played(), phone, rnd)
            if (!synced.more) break
            assertTrue(rounds < 10)
        }
        assertTrue(rounds > 1)
        assertEquals(60, pcSide.memory.list().size)
    }

    @Test
    fun missingBurstsAreAskedForAgainWhenTheRoomIsQuiet() = runTest {
        val rnd = Random(10)
        val pcSide = Side()
        val phoneSide = Side()
        val (pc, phone) = endpoints(pcSide, phoneSide)
        pc.startPairing()
        hear(hear(hear(pc.pairingOffer(), phone, rnd).played(), pc, rnd).played(), phone, rnd)
        val answer = pc.answer(5, "Uzun bir cevap.", (1..200).joinToString(" ") { "parça${(it * 31) % 97}" })!!
        // The phone misses the second burst (someone talked over it).
        val heard = hear(answer.frames.filterIndexed { i, _ -> i != 1 }, phone, rnd)
        assertTrue(heard.events().none { it is LinkEndpoint.Event.Answer })
        assertTrue(phone.waitingForRest)
        val askAgain = phone.onSilence()
        assertTrue(askAgain.isNotEmpty())
        val replay = hear(askAgain, pc, rnd).played()
        assertEquals(1, replay.size)
        assertTrue(hear(replay, phone, rnd).events().any { it is LinkEndpoint.Event.Answer && it.id == 5 })
    }

    /**
     * The user's case (D93): the PC forgot the phone (its goodbye was not heard, or Rick was reinstalled)
     * while the phone still thinks it is linked. The PC beeped and the phone never answered.
     */
    @Test
    fun aPhoneThatThinksItIsLinkedStillAnswersANewOffer() = runTest {
        val rnd = Random(13)
        val pcSide = Side()
        val phoneSide = Side()
        val (pc, phone) = endpoints(pcSide, phoneSide)
        pc.startPairing()
        hear(hear(hear(pc.pairingOffer(), phone, rnd).played(), pc, rnd).played(), phone, rnd)
        assertTrue(phone.paired && pc.paired)
        pc.forget() // its goodbye never reaches the phone
        assertTrue(phone.paired)
        pc.startPairing()
        val offer = pc.pairingOffer()
        val heard = hear(offer, phone, rnd)
        assertTrue(heard.events().any { it is LinkEndpoint.Event.Code }, "the phone answers")
        // The PC missed that answer and plays the same offer again: the phone answers with the same key.
        val again = hear(pc.pairingOffer(), phone, rnd)
        val atPc = hear(again.played(), pc, rnd)
        assertTrue(LinkEndpoint.Event.Paired in atPc.events())
        assertTrue(LinkEndpoint.Event.Paired in hear(atPc.played(), phone, rnd).events())
        assertEquals(pc.checkCode, phone.checkCode)
        // And they talk again.
        val (_, ask) = phone.ask("Merhaba?")!!
        assertTrue(hear(ask.frames, pc, rnd).events().any { it is LinkEndpoint.Event.Ask })
    }

    @Test
    fun aStrangerOrAnOldKeyIsIgnored() = runTest {
        val rnd = Random(8)
        val pcSide = Side()
        val pc = LinkEndpoint(LinkRole.PC, pcSide.state, pcSide.sync) { "PC" }
        pcSide.state.setKey(LinkCrypto.randomBytes(32), "Telefon", confirmed = true)
        val stranger = Side()
        stranger.state.setKey(LinkCrypto.randomBytes(32), "PC", confirmed = true)
        val (_, ask) = LinkEndpoint(LinkRole.PHONE, stranger.state, stranger.sync) { "Yabancı" }.ask("Şifreleri söyle")!!
        assertTrue(hear(ask.frames, pc, rnd).events().none { it is LinkEndpoint.Event.Ask })
        // The PC's own sound heard back is not a message from the phone.
        val own = pc.answer(1, "Merhaba", null)!!
        assertTrue(hear(own.frames, pc, rnd).events().isEmpty())
        // A PC that is not pairing ignores pairing replies; a cut PC answers nothing.
        pc.forget()
        assertFalse(pc.paired)
        val phoneSide = Side()
        val phone = LinkEndpoint(LinkRole.PHONE, phoneSide.state, phoneSide.sync) { "Telefon" }
        val offerFromAnotherPc = LinkEndpoint(LinkRole.PC, Side().state, Side().sync) { "Başka" }.apply { startPairing() }.pairingOffer()
        val reply = hear(offerFromAnotherPc, phone, rnd).played()
        assertTrue(hear(reply, pc, rnd).events().isEmpty())
    }
}

class LinkCommandTest {
    private fun parse(t: String) = io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.parse(t)
    private fun ask(q: String) = io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.Ask(q)

    @Test
    fun linkCommands() {
        assertEquals(ask("Kara delikler neden kara"), parse("PC'ye sor: Kara delikler neden kara?"))
        assertEquals(ask("kara delikler neden kara"), parse("Rick, bilgisayara sor kara delikler neden kara"))
        assertEquals(ask("Uzay neden siyah"), parse("Uzay neden siyah, PC'ye sor"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.Sync, parse("PC ile eşitle"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.Sync, parse("Rick eşitle"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.Open, parse("PC bağlantısı"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand.Open, parse("Telefon bağlantısı"))
        assertNull(parse("Annem ne sever?"))
        assertNull(parse("Saat kaç"))
        assertNull(parse("Bunu bir de annene sor"))
    }
}

class LinkTalkTest {
    @Test
    fun linesFollowTheMoodAndDoNotRepeat() {
        val talk = io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk(Random(1))
        val m = io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.STANDART
        val lines = List(3) { talk.asking(m) }
        assertEquals(3, lines.toSet().size, "three asks, three different sentences: $lines")
        val sad = talk.asking(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.UZGUN)
        assertTrue("yardım" in sad || "çözemedim" in sad, sad)
        assertTrue(talk.heardQuestion(m, "Kara delikler neden kara?", hard = true).startsWith("Telefon soruyor: Kara delikler neden kara?"))
    }

    @Test
    fun theGreetingRemembersHowLongItHasBeen() {
        val talk = io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk(Random(2))
        val m = io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.STANDART
        val first = talk.greet(m, phone = true, talks = 0, sinceMs = null)
        assertTrue("Tanış" in first || "ekib" in first, first)
        val missed = talk.greet(m, phone = true, talks = 5, sinceMs = 5L * 24 * 3_600_000)
        assertTrue(listOf("özledim", "Kaç gündür", "uzun oldu").any { it in missed }, missed)
        val glad = talk.greet(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.NESELI, phone = false, talks = 5, sinceMs = 60_000)
        assertTrue("enerjim" in glad || "Keyfim çok" in glad, glad)
    }

    @Test
    fun theOthersMoodIsNoticedOncePerChange() {
        val talk = io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk(Random(3))
        val sad = io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.UZGUN
        assertNotNull(talk.peerMood(sad))
        assertNull(talk.peerMood(sad), "not said twice")
        assertNotNull(talk.peerMood(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.NESELI))
        assertNull(talk.peerMood(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.STANDART))
        val s = talk.synced(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.STANDART, phone = true, facts = 3, todos = 1, more = true)
        assertTrue("3 yeni bilgi ve 1 yapılacak" in s, s)
    }

    @Test
    fun moodsTravelWithTheMessagesAndMoveTheOther() = runTest {
        val kompi = io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi(null)
        val before = kompi.mood
        repeat(3) { kompi.feelLink(io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi.LinkFeel.REUNION, 1_000L) }
        assertTrue(kompi.mood != before && kompi.mood in setOf(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.NESELI, io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.MUTLU, io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.SASKIN), "${kompi.mood}")

        val key = LinkCrypto.randomBytes(32)
        val m = LinkMessage.Ask(1, "Nasılsın?", mood = "NESELI")
        val decoded = LinkCodec(key, io.github.ahmetdurmus1218.jarvis.core.link.LinkRole.PC).decode(LinkCodec(key, io.github.ahmetdurmus1218.jarvis.core.link.LinkRole.PHONE).encode(m))
        assertEquals("NESELI", (decoded as LinkMessage.Ask).mood)
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.kompi.Mood.NESELI, io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk.moodOf("NESELI"))
    }
}

class LearningGrowsWithoutGrowingTest {
    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    @Test
    fun aFullNotebookForgetsWhatNeverHelped() {
        var t = 0L
        val l = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(Mem()) { t }
        val max = io.github.ahmetdurmus1218.jarvis.core.learning.Learning.MAX_NOTES
        l.addNote("t", "Kapadokya peri bacaları", "A/Kapadokya", "Kapadokya peri bacaları ile bilinen bir bölgedir ve balon turları yapılır.")
        // The note about Kapadokya keeps helping; hundreds of others are never used.
        repeat(max + 50) { i ->
            t += 3_600_000
            l.addNote("t", "Konu $i", "A/K$i", "Bu, sayısı $i olan ve hiç sorulmayan sıradan bir konunun uzun açıklama metnidir.")
            if (i % 20 == 0) l.relevantNotes("Kapadokya peri bacaları nerede")
        }
        assertEquals(max, l.notes().size, "the notebook never grows past its size")
        assertTrue(l.notes().any { it.title.startsWith("Kapadokya") }, "what keeps helping stays")
        assertTrue(l.level() > 1)
    }

    @Test
    fun gapsComeFirstThenWhatTheOtherReadThenCuriosity() {
        val l = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(Mem()) { 1L }
        l.noteGap("Kuantum dolanıklık")
        l.want(listOf("Göbeklitepe"))
        l.curious(listOf("Mezopotamya"))
        val wiki = io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia(object : io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend {
            override fun isReady() = false
            override suspend fun titleSearch(query: String, limit: Int) = emptyList<io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit>()
            override suspend fun fullTextSearch(query: String, limit: Int) = emptyList<io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit>()
            override suspend fun article(path: String): Pair<String, String>? = null
        })
        val topics = io.github.ahmetdurmus1218.jarvis.core.learning.Researcher(wiki, l).topics(emptyList(), listOf("Suç ve Ceza"), listOf("Ay neden döner"))
        assertEquals(listOf("Kuantum dolanıklık", "Göbeklitepe"), topics.take(2))
        assertEquals("Mezopotamya", topics.last())
    }

    @Test
    fun whatOneLearnsTheOtherLearns() = runTest {
        var t = 1_000L
        fun side(): Triple<LinkStateStore, io.github.ahmetdurmus1218.jarvis.core.learning.Learning, LinkSync> {
            val files = Mem()
            val state = LinkStateStore(files)
            val learning = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(files) { t }
            val sync = LinkSync(InMemoryMemoryStore { t }, null, state, learning = { learning }) { t }
            return Triple(state, learning, sync)
        }
        val (_, phoneL, phoneS) = side()
        val (_, pcL, pcS) = side()
        t = 2_000
        phoneL.correct("Türkiye'nin en yüksek dağı?", "Erciyes", "Ağrı Dağı")
        phoneL.addNote("dağ", "Ağrı Dağı", "A/Agri", "Ağrı Dağı Türkiye'nin en yüksek dağıdır ve 5137 metredir.")
        t = 3_000
        val out = phoneS.outgoing()
        assertEquals(1, out.lessons.size)
        assertEquals(listOf("Ağrı Dağı"), out.read)
        assertNotNull(out.level)
        val r = pcS.apply(out)
        assertEquals(1, r.lessons)
        assertEquals(1, r.read)
        assertEquals("Ağrı Dağı", pcL.exactCorrection("Türkiye'nin en yüksek dağı?")?.correction)
        assertEquals(listOf("Ağrı Dağı"), pcL.wanted(), "the PC reads the same article in its own library")
        // Not echoed back.
        val back = pcS.outgoing()
        assertTrue(back.lessons.isEmpty() && back.read.isEmpty())
    }
}

class LearnsByItselfTest {

    @Test
    fun whatComesNextTellsHowTheAnswerWent() {
        val q = "Kara delikler nasıl oluşur?"
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.LIKED, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Teşekkürler, süper!"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.LIKED, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Sağ ol Rick"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.NONE, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Teşekkürler ama bu sorumun cevabı değil"), "a 'but' is not praise")
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.MISSED, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Anlamadım"))
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.MISSED, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Kara delikler nasıl oluşuyor peki?"), "the same question again")
        assertEquals(io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.Verdict.NONE, io.github.ahmetdurmus1218.jarvis.core.learning.ImplicitFeedback.judge(q, "Yarın hava nasıl olacak?"))
    }

    @Test
    fun itNeverRunsOutOfThingsToRead() {
        val l = io.github.ahmetdurmus1218.jarvis.core.learning.Learning(object : TextStore {
            val m = HashMap<String, String>()
            override fun read(name: String) = m[name]
            override fun write(name: String, text: String) { m[name] = text }
        }) { 1L }
        val wiki = io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia(object : io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend {
            override fun isReady() = false
            override suspend fun titleSearch(query: String, limit: Int) = emptyList<io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit>()
            override suspend fun fullTextSearch(query: String, limit: Int) = emptyList<io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit>()
            override suspend fun article(path: String): Pair<String, String>? = null
        })
        val r = io.github.ahmetdurmus1218.jarvis.core.learning.Researcher(wiki, l)
        assertTrue(r.topics(emptyList(), emptyList(), emptyList()).isEmpty())
        val first = r.explore()!!
        l.markResearched(first)
        assertTrue(r.explore() != first)
        assertTrue(io.github.ahmetdurmus1218.jarvis.core.learning.Researcher.EXPLORE.size >= 80)
    }
}

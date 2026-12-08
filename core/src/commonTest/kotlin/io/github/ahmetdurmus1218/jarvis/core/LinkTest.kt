package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.link.FrameAssembler
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCodec
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCrypto
import io.github.ahmetdurmus1218.jarvis.core.link.LinkFrames
import io.github.ahmetdurmus1218.jarvis.core.link.LinkMessage
import io.github.ahmetdurmus1218.jarvis.core.link.LinkQr
import io.github.ahmetdurmus1218.jarvis.core.link.LinkStateStore
import io.github.ahmetdurmus1218.jarvis.core.link.LinkSync
import io.github.ahmetdurmus1218.jarvis.core.link.PcLink
import io.github.ahmetdurmus1218.jarvis.core.link.PhoneLink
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
    fun aDamagedFrameIsDropped() {
        val rnd = Random(4)
        val sound = SoundModem.encode(ByteArray(60) { it.toByte() }, 16_000)
        // Silence the middle of the payload: the CRC must catch it.
        val mid = sound.size / 2
        for (i in mid until mid + 16_000 * 60 / 1000) sound[i] = 0f
        assertTrue(listen(SoundReceiver(16_000), sound + FloatArray(8000), rnd).isEmpty())
    }

    @Test
    fun sealedMessagesOpenOnlyWithTheKey() {
        val key = LinkCrypto.randomBytes(32)
        val m = LinkMessage.Ask(7, "Kara delikler neden kara?")
        val bytes = LinkCodec(key).encode(m)
        assertEquals(m, LinkCodec(key).decode(bytes))
        assertNull(LinkCodec(LinkCrypto.randomBytes(32)).decode(bytes))
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        assertNull(LinkCodec(key).decode(bytes))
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

    /** The phone plays [frames]; the PC hears them through the room. */
    private suspend fun play(frames: List<ByteArray>, pc: PcLink, rnd: Random): List<PcLink.Event> {
        val rx = SoundReceiver(16_000)
        val sound = frames.map { SoundModem.encode(it, 48_000) }.reduce { a, b -> a + b }
        return listen(rx, room(sound, 48_000, 16_000, rnd), rnd).mapNotNull { pc.onFrame(it) }
    }

    /** The phone's camera reads every code the PC shows. */
    private suspend fun look(pc: PcLink, phone: PhoneLink): List<PhoneLink.Event> =
        pc.screen.qr.mapNotNull { phone.onQr(it, "Telefon") }

    @Test
    fun pairAskSyncAndCut() = runTest {
        val rnd = Random(7)
        val pcSide = Side()
        val phoneSide = Side()
        val pc = PcLink(pcSide.state, pcSide.sync)
        val phone = PhoneLink(phoneSide.state, phoneSide.sync)

        // Pairing: the PC shows a code, the phone reads it and says hello by sound.
        val code = pc.startPairing("Masaüstü")
        val paired = phone.onQr(code, "Telefon")
        assertIs<PhoneLink.Event.Paired>(paired)
        assertEquals("Masaüstü", paired.pcName)
        assertFalse(pc.paired)
        assertTrue(play(paired.sound, pc, rnd).any { it is PcLink.Event.Paired })
        assertTrue(pc.paired)

        // A question by sound, the answer by QR.
        val (id, ask) = phone.ask("Kara delikler neden kara?")!!
        val asked = play(ask.frames, pc, rnd).filterIsInstance<PcLink.Event.Ask>().single()
        assertEquals("Kara delikler neden kara?", asked.question)
        assertTrue(look(pc, phone).any { it is PhoneLink.Event.Received && it.busy })
        pc.answer(asked.id, "Işık bile kaçamadığı için.", (1..400).joinToString(" ") { "olay${(it * 7919) % 1009}" })
        assertTrue(pc.screen.qr.size > 1, "a long answer takes several codes")
        val answer = look(pc, phone).filterIsInstance<PhoneLink.Event.Answer>().single()
        assertEquals(id, answer.id)
        assertEquals("Işık bile kaçamadığı için.", answer.text)

        // Sync: what each side knows reaches the other; deletions stay deleted.
        phoneSide.memory.add("Kullanıcının kızının adı Elif.")
        phoneSide.todos.add("Süt al")
        pcSide.memory.add("Kullanıcı satranç sever.")
        pcSide.t = 2_000; phoneSide.t = 2_000
        val toPc = phone.syncMessage()!!
        assertTrue(toPc.frames.sumOf { it.size } < 400, "a small sync is a few hundred bytes")
        assertTrue(play(toPc.frames, pc, rnd).any { it is PcLink.Event.Synced })
        assertTrue(pcSide.memory.list().any { it.text == "Kullanıcının kızının adı Elif." })
        assertEquals(listOf("Süt al"), pcSide.todos.items().map { it.text })
        assertTrue(look(pc, phone).any { it is PhoneLink.Event.Synced })
        assertTrue(phoneSide.memory.list().any { it.text == "Kullanıcı satranç sever." })

        // Delete on the PC, tick on the phone, sync again.
        pcSide.t = 3_000; phoneSide.t = 3_000
        pcSide.memory.list().first { it.text.contains("Elif") }.let { pcSide.memory.remove(it.id) }
        phoneSide.todos.setDone(phoneSide.todos.items().single().id)
        val again = phone.syncMessage()!!
        play(again.frames, pc, rnd)
        assertTrue(pcSide.todos.items().single().done)
        look(pc, phone)
        assertFalse(phoneSide.memory.list().any { it.text.contains("Elif") }, "deleted on the PC, deleted on the phone")
        // Nothing new: the next sync is nearly empty (nothing echoed back).
        val quiet = phone.syncMessage()!!
        assertTrue(quiet.frames.single().size < 120, "${quiet.frames.single().size} bytes")

        // Cutting the link: the phone says bye and forgets; the PC forgets on hearing it.
        val bye = phone.forget()!!
        assertFalse(phone.paired)
        assertTrue(play(bye.frames, pc, rnd).any { it is PcLink.Event.Unpaired })
        assertFalse(pc.paired)
    }

    @Test
    fun aStrangerOrAnOldKeyIsIgnored() = runTest {
        val rnd = Random(8)
        val pcSide = Side()
        val pc = PcLink(pcSide.state, pcSide.sync)
        pc.startPairing("PC")
        val stranger = Side()
        stranger.state.setKey(LinkCrypto.randomBytes(32), "PC", confirmed = true)
        val (_, ask) = PhoneLink(stranger.state, stranger.sync).ask("Şifreleri söyle")!!
        assertTrue(play(ask.frames, pc, rnd).isEmpty())
        // A cut PC answers nothing, even to the phone that was paired.
        pc.forget()
        assertNull(pc.onFrame(ask.frames.first()))
        assertNull(LinkQr.readPairing("RK1:abc"))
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

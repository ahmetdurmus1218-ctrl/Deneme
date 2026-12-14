package io.github.ahmetdurmus1218.jarvis.core.link

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReedSolomonTest {
    @Test
    fun repairsWrongBytesAndErasuresUpToItsLimit() {
        val rnd = Random(11)
        repeat(300) { trial ->
            val data = rnd.nextBytes(1 + rnd.nextInt(122))
            val word = ReedSolomon.encode(data, 16)
            val errors = rnd.nextInt(0, 9)
            val erasures = rnd.nextInt(0, 16 - 2 * errors + 1)
            val bad = word.copyOf()
            val picks = word.indices.shuffled(rnd).take(errors + erasures)
            picks.forEach { bad[it] = (bad[it].toInt() xor (1 + rnd.nextInt(255))).toByte() }
            val fixed = ReedSolomon.decode(bad, 16, picks.drop(errors))
            assertContentEquals(data, fixed, "trial $trial: $errors errors, $erasures erasures")
        }
    }

    @Test
    fun tooMuchDamageIsNotPassedOffAsData() {
        val rnd = Random(12)
        var wrong = 0
        repeat(200) {
            val data = rnd.nextBytes(80)
            val bad = ReedSolomon.encode(data, 16)
            bad.indices.shuffled(rnd).take(12).forEach { bad[it] = (bad[it].toInt() xor (1 + rnd.nextInt(255))).toByte() }
            val out = ReedSolomon.decode(bad, 16)
            if (out != null && !out.contentEquals(data)) wrong++
        }
        // RS alone may miscorrect rarely; the frame's CRC-16 catches those.
        assertTrue(wrong < 10, "$wrong miscorrections")
        assertNull(ReedSolomon.decode(ByteArray(10), 16))
    }
}

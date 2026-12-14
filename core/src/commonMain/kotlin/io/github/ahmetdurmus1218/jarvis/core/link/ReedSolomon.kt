package io.github.ahmetdurmus1218.jarvis.core.link

/**
 * Reed–Solomon over GF(256) (primitive polynomial 0x11d, first root α⁰) for the sound link (D93):
 * [parity] extra bytes repair up to parity/2 wrong bytes, or up to [parity] bytes known to be
 * doubtful (erasures), or a mix (2·errors + erasures ≤ parity). In the room a tone lost to an echo or
 * a word spoken over it is one wrong byte; without this one such byte lost the whole burst.
 */
internal object ReedSolomon {
    private val exp = IntArray(512)
    private val log = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11d
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    private fun mul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]
    private fun div(a: Int, b: Int): Int {
        require(b != 0)
        return if (a == 0) 0 else exp[(log[a] + 255 - log[b]) % 255]
    }
    private fun pow(x: Int, power: Int): Int = exp[((log[x] * power) % 255 + 255) % 255]
    private fun inverse(x: Int): Int = exp[255 - log[x]]

    // Polynomials: highest degree first.
    private fun scale(p: IntArray, x: Int) = IntArray(p.size) { mul(p[it], x) }
    private fun add(p: IntArray, q: IntArray): IntArray {
        val r = IntArray(maxOf(p.size, q.size))
        for (i in p.indices) r[i + r.size - p.size] = p[i]
        for (i in q.indices) r[i + r.size - q.size] = r[i + r.size - q.size] xor q[i]
        return r
    }
    private fun times(p: IntArray, q: IntArray): IntArray {
        val r = IntArray(p.size + q.size - 1)
        for (j in q.indices) for (i in p.indices) r[i + j] = r[i + j] xor mul(p[i], q[j])
        return r
    }
    private fun eval(p: IntArray, x: Int): Int {
        var y = p[0]
        for (i in 1 until p.size) y = mul(y, x) xor p[i]
        return y
    }

    private val generators = HashMap<Int, IntArray>()
    private fun generator(parity: Int): IntArray = generators.getOrPut(parity) {
        var g = intArrayOf(1)
        for (i in 0 until parity) g = times(g, intArrayOf(1, pow(2, i)))
        g
    }

    /** [data] followed by [parity] check bytes. */
    fun encode(data: ByteArray, parity: Int): ByteArray {
        require(data.size + parity <= 255)
        val gen = generator(parity)
        val out = IntArray(data.size + parity)
        for (i in data.indices) out[i] = data[i].toInt() and 0xff
        for (i in data.indices) {
            val c = out[i]
            if (c != 0) for (j in 1 until gen.size) out[i + j] = out[i + j] xor mul(gen[j], c)
        }
        for (i in data.indices) out[i] = data[i].toInt() and 0xff
        return ByteArray(out.size) { out[it].toByte() }
    }

    private fun syndromes(msg: IntArray, parity: Int): IntArray = IntArray(parity + 1) { if (it == 0) 0 else eval(msg, pow(2, it - 1)) }

    /**
     * The data part of [word] (data + [parity] bytes) repaired, or null when there is more damage than
     * the code can repair. [erasures]: indexes of bytes known to be doubtful.
     */
    fun decode(word: ByteArray, parity: Int, erasures: List<Int> = emptyList()): ByteArray? = runCatching {
        if (word.size <= parity || word.size > 255) return null
        val erase = erasures.distinct().filter { it in word.indices }
        if (erase.size > parity) return null
        val msg = IntArray(word.size) { word[it].toInt() and 0xff }
        for (e in erase) msg[e] = 0
        var synd = syndromes(msg, parity)
        if (synd.all { it == 0 }) return ByteArray(word.size - parity) { msg[it].toByte() }
        val fsynd = forneySyndromes(synd, erase, msg.size)
        val loc = errorLocator(fsynd, parity, erase.size) ?: return null
        val found = findErrors(loc.reversedArray(), msg.size) ?: return null
        val fixed = correct(msg, synd, erase + found)
        synd = syndromes(fixed, parity)
        if (synd.any { it != 0 }) return null
        ByteArray(word.size - parity) { fixed[it].toByte() }
    }.getOrNull()

    private fun forneySyndromes(synd: IntArray, pos: List<Int>, n: Int): IntArray {
        val f = synd.copyOfRange(1, synd.size)
        for (p in pos) {
            val x = pow(2, n - 1 - p)
            for (j in 0 until f.size - 1) f[j] = mul(f[j], x) xor f[j + 1]
        }
        return f
    }

    private fun errorLocator(synd: IntArray, parity: Int, erased: Int): IntArray? {
        var errLoc = intArrayOf(1)
        var oldLoc = intArrayOf(1)
        val shift = if (synd.size > parity) synd.size - parity else 0
        for (i in 0 until parity - erased) {
            val k = i + shift
            var delta = synd[k]
            for (j in 1 until errLoc.size) delta = delta xor mul(errLoc[errLoc.size - 1 - j], synd[k - j])
            oldLoc += 0
            if (delta != 0) {
                if (oldLoc.size > errLoc.size) {
                    val newLoc = scale(oldLoc, delta)
                    oldLoc = scale(errLoc, inverse(delta))
                    errLoc = newLoc
                }
                errLoc = add(errLoc, scale(oldLoc, delta))
            }
        }
        val start = errLoc.indexOfFirst { it != 0 }.takeIf { it >= 0 } ?: return null
        errLoc = errLoc.copyOfRange(start, errLoc.size)
        val errs = errLoc.size - 1
        return if (errs * 2 + erased > parity) null else errLoc
    }

    private fun findErrors(locReversed: IntArray, n: Int): List<Int>? {
        val errs = locReversed.size - 1
        val pos = (0 until n).filter { eval(locReversed, pow(2, it)) == 0 }.map { n - 1 - it }
        return if (pos.size == errs) pos else null
    }

    private fun correct(msg: IntArray, synd: IntArray, errPos: List<Int>): IntArray {
        val coefPos = errPos.map { msg.size - 1 - it }
        var loc = intArrayOf(1)
        for (i in coefPos) loc = times(loc, add(intArrayOf(1), intArrayOf(pow(2, i), 0)))
        // Error evaluator: (reversed syndromes × locator) mod x^(loc.size), i.e. its last loc.size coefficients.
        val product = times(synd.reversedArray(), loc)
        val evaluator = product.copyOfRange(product.size - loc.size, product.size)
        val xs = coefPos.map { pow(2, -(255 - it)) }
        val e = IntArray(msg.size)
        for ((i, xi) in xs.withIndex()) {
            val xiInv = inverse(xi)
            var prime = 1
            for ((j, xj) in xs.withIndex()) if (j != i) prime = mul(prime, 1 xor mul(xiInv, xj))
            if (prime == 0) throw IllegalStateException("no unique fix")
            val y = mul(xi, eval(evaluator, xiInv))
            e[errPos[i]] = div(y, prime)
        }
        return IntArray(msg.size) { msg[it] xor e[it] }
    }
}

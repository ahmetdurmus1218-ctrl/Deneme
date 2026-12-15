package io.github.ahmetdurmus1218.jarvis.packager

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

/**
 * The key that signs the programs a user makes, made once on their own device and never leaving it.
 * Android installs an update of a program only when it is signed with the same key, so it is kept
 * (the apps store [encoded] in their private, encrypted storage).
 */
class SigningKey(val privateKey: PrivateKey, val certificate: X509Certificate) {

    /** Private key (PKCS#8) and certificate (DER), each with a 4-byte length in front. */
    fun encoded(): ByteArray {
        val out = ByteArrayOutputStream()
        for (part in listOf(privateKey.encoded, certificate.encoded)) {
            out.write(byteArrayOf((part.size ushr 24).toByte(), (part.size ushr 16).toByte(), (part.size ushr 8).toByte(), part.size.toByte()))
            out.write(part)
        }
        return out.toByteArray()
    }

    companion object {
        /** A new 3072-bit RSA key with a self-signed certificate for [name], valid for 50 years. */
        fun generate(name: String, now: Long = System.currentTimeMillis()): SigningKey {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072, SecureRandom()) }.generateKeyPair()
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val alg = seq(oid(SHA256_RSA), byteArrayOf(0x05, 0x00))
            val dn = seq(set(seq(oid(COMMON_NAME), der(0x0C, name.toByteArray(Charsets.UTF_8)))))
            val from = Date(now - 24L * 3600_000)
            val until = Date(now + 50L * 365 * 24 * 3600_000)
            val tbs = seq(
                der(0x02, serial.toByteArray()),
                alg, dn,
                seq(time(from), time(until)),
                dn,
                pair.public.encoded, // SubjectPublicKeyInfo, already DER
            )
            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(pair.private); update(tbs) }.sign()
            val cert = seq(tbs, alg, der(0x03, byteArrayOf(0) + sig))
            val x509 = CertificateFactory.getInstance("X.509").generateCertificate(cert.inputStream()) as X509Certificate
            x509.verify(pair.public)
            return SigningKey(pair.private, x509)
        }

        fun decode(bytes: ByteArray): SigningKey {
            var at = 0
            fun part(): ByteArray {
                val n = ((bytes[at].toInt() and 0xFF) shl 24) or ((bytes[at + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF)
                at += 4
                return bytes.copyOfRange(at, at + n).also { at += n }
            }
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(part()))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(part().inputStream()) as X509Certificate
            return SigningKey(key, cert)
        }

        private const val SHA256_RSA = "1.2.840.113549.1.1.11"
        private const val COMMON_NAME = "2.5.4.3"

        private fun time(d: Date): ByteArray {
            // UTCTime until 2049, GeneralizedTime after (RFC 5280).
            val year = SimpleDateFormat("yyyy").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(d).toInt()
            val (tag, pattern) = if (year < 2050) 0x17 to "yyMMddHHmmss'Z'" else 0x18 to "yyyyMMddHHmmss'Z'"
            return der(tag, SimpleDateFormat(pattern).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(d).toByteArray(Charsets.US_ASCII))
        }

        private fun oid(dotted: String): ByteArray {
            val p = dotted.split('.').map { it.toLong() }
            val out = ByteArrayOutputStream()
            out.write((p[0] * 40 + p[1]).toInt())
            for (v in p.drop(2)) {
                val groups = ArrayList<Int>()
                var x = v
                do { groups.add((x and 0x7F).toInt()); x = x shr 7 } while (x > 0)
                for (i in groups.indices.reversed()) out.write(groups[i] or if (i > 0) 0x80 else 0)
            }
            return der(0x06, out.toByteArray())
        }

        private fun seq(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
        private fun set(vararg parts: ByteArray) = der(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })

        private fun der(tag: Int, content: ByteArray): ByteArray {
            val n = content.size
            val len = when {
                n < 0x80 -> byteArrayOf(n.toByte())
                n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
                n < 0x10000 -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
                else -> byteArrayOf(0x83.toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
            }
            return byteArrayOf(tag.toByte()) + len + content
        }
    }
}

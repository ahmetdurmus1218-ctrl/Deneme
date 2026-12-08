package io.github.ahmetdurmus1218.jarvis.core.link

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val random = SecureRandom()

internal actual fun platformRandomBytes(n: Int): ByteArray = ByteArray(n).also(random::nextBytes)

internal actual fun platformSeal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
    val nonce = platformRandomBytes(12)
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
    c.updateAAD(aad)
    return nonce + c.doFinal(plain)
}

internal actual fun platformOpen(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? = if (sealed.size < 12 + 16) null else runCatching {
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
    c.updateAAD(aad)
    c.doFinal(sealed, 12, sealed.size - 12)
}.getOrNull()

internal actual fun platformDeflate(data: ByteArray): ByteArray {
    val d = Deflater(Deflater.BEST_COMPRESSION, true)
    d.setInput(data); d.finish()
    val out = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (!d.finished()) out.write(buf, 0, d.deflate(buf))
    d.end()
    return out.toByteArray()
}

internal actual fun platformInflate(data: ByteArray, max: Int): ByteArray? = runCatching inflate@{
    val inf = Inflater(true)
    inf.setInput(data)
    val out = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (!inf.finished()) {
        val n = inf.inflate(buf)
        if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
        out.write(buf, 0, n)
        if (out.size() > max) { inf.end(); return@inflate null }
    }
    inf.end()
    out.toByteArray()
}.getOrNull()

internal actual fun platformSha256(data: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(data)

internal actual fun platformKeyPair(): Pair<ByteArray, ByteArray> {
    val g = java.security.KeyPairGenerator.getInstance("EC")
    g.initialize(java.security.spec.ECGenParameterSpec("secp256r1"), random)
    val kp = g.generateKeyPair()
    return kp.private.encoded to kp.public.encoded
}

internal actual fun platformAgree(myPrivate: ByteArray, theirPublic: ByteArray): ByteArray? = runCatching {
    val f = java.security.KeyFactory.getInstance("EC")
    val priv = f.generatePrivate(java.security.spec.PKCS8EncodedKeySpec(myPrivate))
    val pub = f.generatePublic(java.security.spec.X509EncodedKeySpec(theirPublic))
    val ka = javax.crypto.KeyAgreement.getInstance("ECDH")
    ka.init(priv)
    ka.doPhase(pub, true)
    ka.generateSecret()
}.getOrNull()

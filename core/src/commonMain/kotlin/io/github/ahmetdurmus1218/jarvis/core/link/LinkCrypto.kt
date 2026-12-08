package io.github.ahmetdurmus1218.jarvis.core.link

/**
 * The phone–PC link's sealing (D58): AES-256-GCM with the key the two devices shared when they were
 * paired (agreed with ECDH, never sent), and deflate before it (smaller is faster over sound). Platform code (javax.crypto, java.util.zip).
 */
object LinkCrypto {
    fun randomBytes(n: Int): ByteArray = platformRandomBytes(n)

    /** [nonce] (12 bytes) + ciphertext + tag. */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray = platformSeal(key, plain, aad)

    /** null when the key is wrong or the bytes were changed. */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? = platformOpen(key, sealed, aad)

    fun deflate(data: ByteArray): ByteArray = platformDeflate(data)

    /** null when [data] is not valid or would inflate past [max] bytes. */
    fun inflate(data: ByteArray, max: Int): ByteArray? = platformInflate(data, max)

    fun sha256(data: ByteArray): ByteArray = platformSha256(data)

    /** A new P-256 key pair for pairing: private (PKCS#8) to public (X.509). Never stored. */
    fun newKeyPair(): Pair<ByteArray, ByteArray> = platformKeyPair()

    /** ECDH: the secret both sides compute from their own private and the other's public key; null if invalid. */
    fun agree(myPrivate: ByteArray, theirPublic: ByteArray): ByteArray? = platformAgree(myPrivate, theirPublic)
}

internal expect fun platformRandomBytes(n: Int): ByteArray
internal expect fun platformSeal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray
internal expect fun platformOpen(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray?
internal expect fun platformDeflate(data: ByteArray): ByteArray
internal expect fun platformInflate(data: ByteArray, max: Int): ByteArray?
internal expect fun platformSha256(data: ByteArray): ByteArray
internal expect fun platformKeyPair(): Pair<ByteArray, ByteArray>
internal expect fun platformAgree(myPrivate: ByteArray, theirPublic: ByteArray): ByteArray?

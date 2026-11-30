package app.nfcfocus.core

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Format des signierten Tag-Payloads (NDEF External Record, Typ [TagFormat.NDEF_TYPE]).
 *
 * Payload v1 (69 Byte):
 *   [0]      Version (0x01)
 *   [1..4]   Seriennummer (uint32, big endian)
 *   [5..68]  Ed25519-Signatur über [signedMessage]
 *
 * Signierte Nachricht: "NFCF" | version | uidLen | uid | serial(4 BE)
 * Die Signatur ist an die Hardware-UID gebunden -> Kopieren auf einen anderen Tag schlägt fehl.
 */
object TagFormat {
    const val NDEF_DOMAIN = "nfcfocus.app"
    const val NDEF_TYPE = "tag"
    const val VERSION: Byte = 1
    const val SIGNATURE_LEN = 64
    const val PAYLOAD_LEN = 1 + 4 + SIGNATURE_LEN
    private val MAGIC = "NFCF".toByteArray(Charsets.US_ASCII)

    fun signedMessage(uid: ByteArray, serial: Long): ByteArray {
        require(uid.isNotEmpty() && uid.size <= 16) { "UID-Länge ungültig: ${uid.size}" }
        require(serial in 0..0xFFFF_FFFFL) { "Seriennummer außerhalb uint32: $serial" }
        return ByteBuffer.allocate(MAGIC.size + 2 + uid.size + 4)
            .put(MAGIC).put(VERSION).put(uid.size.toByte()).put(uid)
            .putInt(serial.toInt())
            .array()
    }
}

sealed interface TagVerification {
    data class Valid(val serial: Long) : TagVerification
    data class Invalid(val reason: String) : TagVerification
}

class TagVerifier(publicKey: ByteArray) {
    private val key = Ed25519PublicKeyParameters(publicKey.also {
        require(it.size == 32) { "Ed25519 Public Key muss 32 Byte haben" }
    }, 0)

    fun verify(uid: ByteArray, payload: ByteArray?): TagVerification {
        if (payload == null) return TagVerification.Invalid("Kein Signatur-Record auf dem Tag")
        if (payload.size != TagFormat.PAYLOAD_LEN) {
            return TagVerification.Invalid("Payload-Länge ${payload.size}, erwartet ${TagFormat.PAYLOAD_LEN}")
        }
        if (payload[0] != TagFormat.VERSION) return TagVerification.Invalid("Unbekannte Version ${payload[0]}")
        if (uid.isEmpty() || uid.size > 16) return TagVerification.Invalid("Ungültige UID")
        val serial = ByteBuffer.wrap(payload, 1, 4).int.toLong() and 0xFFFF_FFFFL
        val sig = payload.copyOfRange(5, 5 + TagFormat.SIGNATURE_LEN)
        val signer = Ed25519Signer().apply {
            init(false, key)
            val msg = TagFormat.signedMessage(uid, serial)
            update(msg, 0, msg.size)
        }
        return if (signer.verifySignature(sig)) TagVerification.Valid(serial)
        else TagVerification.Invalid("Signatur ungültig (kein Original-Tag oder kopiert)")
    }
}

class TagSigner(privateKey: ByteArray) {
    private val key = Ed25519PrivateKeyParameters(privateKey.also {
        require(it.size == 32) { "Ed25519 Private Key muss 32 Byte haben" }
    }, 0)

    val publicKey: ByteArray get() = key.generatePublicKey().encoded

    fun sign(uid: ByteArray, serial: Long): ByteArray {
        val msg = TagFormat.signedMessage(uid, serial)
        val sig = Ed25519Signer().run {
            init(true, key)
            update(msg, 0, msg.size)
            generateSignature()
        }
        return ByteBuffer.allocate(TagFormat.PAYLOAD_LEN)
            .put(TagFormat.VERSION).putInt(serial.toInt()).put(sig).array()
    }

    companion object {
        fun generatePrivateKey(random: SecureRandom = SecureRandom()): ByteArray =
            Ed25519PrivateKeyParameters(random).encoded
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it) }
fun String.hexToBytes(): ByteArray {
    val clean = replace(":", "").replace(" ", "")
    require(clean.length % 2 == 0) { "Ungerade Hex-Länge" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

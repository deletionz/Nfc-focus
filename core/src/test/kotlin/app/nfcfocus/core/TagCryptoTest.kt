package app.nfcfocus.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.SecureRandom

class TagCryptoTest {
    private val priv = TagSigner.generatePrivateKey(SecureRandom.getInstance("SHA1PRNG").apply { setSeed(42) })
    private val signer = TagSigner(priv)
    private val verifier = TagVerifier(signer.publicKey)
    private val uid = "04A1B2C3D4E5F6".hexToBytes()

    @Test fun `gueltiger Tag wird akzeptiert`() {
        val payload = signer.sign(uid, 1234)
        assertEquals(TagFormat.PAYLOAD_LEN, payload.size)
        assertEquals(TagVerification.Valid(1234), verifier.verify(uid, payload))
    }

    @Test fun `grosse Seriennummer uint32`() {
        val payload = signer.sign(uid, 0xFFFF_FFFFL)
        assertEquals(TagVerification.Valid(0xFFFF_FFFFL), verifier.verify(uid, payload))
    }

    @Test fun `kopierter Payload auf anderem Tag wird abgelehnt`() {
        val payload = signer.sign(uid, 1)
        val other = "04FFFFFFFFFFFF".hexToBytes()
        assertInstanceOf(TagVerification.Invalid::class.java, verifier.verify(other, payload))
    }

    @Test fun `manipulierte Seriennummer wird abgelehnt`() {
        val payload = signer.sign(uid, 1).also { it[4] = 2 }
        assertInstanceOf(TagVerification.Invalid::class.java, verifier.verify(uid, payload))
    }

    @Test fun `fremder Schluessel wird abgelehnt`() {
        val foreign = TagSigner(TagSigner.generatePrivateKey())
        assertInstanceOf(TagVerification.Invalid::class.java, verifier.verify(uid, foreign.sign(uid, 1)))
    }

    @Test fun `kaputte Payloads crashen nicht`() {
        for (p in listOf(null, ByteArray(0), ByteArray(68), ByteArray(70), ByteArray(69) { 9 })) {
            assertInstanceOf(TagVerification.Invalid::class.java, verifier.verify(uid, p))
        }
        assertInstanceOf(TagVerification.Invalid::class.java, verifier.verify(ByteArray(0), signer.sign(uid, 1)))
    }

    @Test fun `ungueltige Schluessellaengen`() {
        assertThrows<IllegalArgumentException> { TagVerifier(ByteArray(31)) }
        assertThrows<IllegalArgumentException> { TagSigner(ByteArray(33)) }
    }

    @Test fun `hex roundtrip`() {
        assertEquals("04A1B2C3D4E5F6", uid.toHex())
        assertEquals("04A1", "04:a1".hexToBytes().toHex())
    }
}

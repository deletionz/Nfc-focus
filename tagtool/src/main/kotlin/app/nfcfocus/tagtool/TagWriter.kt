package app.nfcfocus.tagtool

import app.nfcfocus.core.Ndef
import app.nfcfocus.core.TagSigner
import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.toHex
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class WriteResult(val uid: String, val serial: Long, val type: NtagType, val bytes: Int, val locked: Boolean)

data class TagInfo(val uid: String, val type: NtagType?, val ndef: ByteArray?, val protectedFrom: Int?, val verification: TagVerification?)

/**
 * Beschreibt NTAGs mit signiertem Payload, prüft per Rücklesen und setzt optional einen Schreibschutz.
 * Das Passwort wird aus dem Private Key + UID abgeleitet -> nur du kannst den Tag später neu beschreiben.
 */
class TagWriter(private val tag: Ntag, private val privateKey: ByteArray) {
    private val signer = TagSigner(privateKey)

    fun write(serial: Long, aarPackage: String?, lock: Boolean): WriteResult {
        val uid = tag.uid()
        val type = tag.type()
        val (pwd, pack) = passwordFor(uid)
        val auth0 = tag.read4(type.cfg0)[3].toInt() and 0xFF
        if (auth0 <= 4 && !tag.pwdAuth(pwd, pack)) {
            throw NfcException("Tag ist mit fremdem Passwort geschützt – nicht beschreibbar")
        }

        val tlv = Ndef.toTlv(Ndef.focusTagMessage(signer.sign(uid, serial), aarPackage))
        if (tlv.size > type.userBytes) throw NfcException("Inhalt ${tlv.size} B > Kapazität ${type.userBytes} B")
        val padded = tlv.copyOf((tlv.size + 3) / 4 * 4)
        for (i in padded.indices step 4) tag.write(4 + i / 4, padded.copyOfRange(i, i + 4))

        // Rücklesen und mit dem Public Key prüfen – so wie es die App tut
        val check = verify(tag, signer.publicKey)
        if (check.verification !is TagVerification.Valid || (check.verification as TagVerification.Valid).serial != serial) {
            throw NfcException("Verifikation nach dem Schreiben fehlgeschlagen: ${check.verification}")
        }

        if (lock && auth0 > 4) {
            tag.write(type.pwd, pwd)
            tag.write(type.pack, pack + byteArrayOf(0, 0))
            // CFG1: PROT=0 (nur Schreiben geschützt), AUTHLIM=0, Rest unverändert
            val cfg1 = tag.read4(type.cfg1).copyOf(4)
            cfg1[0] = (cfg1[0].toInt() and 0x7F and 0xF8).toByte()
            tag.write(type.cfg1, cfg1)
            // AUTH0 zuletzt: ab Seite 4 schreibgeschützt
            val cfg0 = tag.read4(type.cfg0).copyOf(4)
            cfg0[3] = 0x04
            tag.write(type.cfg0, cfg0)
        }
        return WriteResult(uid.toHex(), serial, type, tlv.size, lock || auth0 <= 4)
    }

    fun passwordFor(uid: ByteArray): Pair<ByteArray, ByteArray> {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(privateKey, "HmacSHA256")) }
        val h = mac.doFinal("nfcfocus-pwd".toByteArray() + uid)
        return h.copyOfRange(0, 4) to h.copyOfRange(4, 6)
    }

    companion object {
        fun verify(tag: Ntag, publicKey: ByteArray?): TagInfo {
            val uid = tag.uid()
            val type = runCatching { tag.type() }.getOrNull()
            val mem = tag.readRange(4, type?.userBytes ?: 144)
            val ndef = Ndef.fromTlv(mem)
            val payload = ndef?.takeIf { it.isNotEmpty() }?.let { runCatching { Ndef.findFocusPayload(Ndef.decode(it)) }.getOrNull() }
            val v = publicKey?.let { TagVerifier(it).verify(uid, payload) }
            val auth0 = type?.let { runCatching { tag.read4(it.cfg0)[3].toInt() and 0xFF }.getOrNull() }
            return TagInfo(uid.toHex(), type, ndef, auth0?.takeIf { it < 0xFF }, v)
        }
    }
}

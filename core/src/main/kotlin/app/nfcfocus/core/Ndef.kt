package app.nfcfocus.core

import java.io.ByteArrayOutputStream

/**
 * Minimaler NDEF-Codec (NFC Forum NDEF 1.0), unabhängig von Android – fürs PC-Tool und Tests.
 * Unterstützt Short- und Long-Records, ohne ID-Feld beim Schreiben, mit ID beim Lesen.
 */
data class NdefRec(val tnf: Int, val type: ByteArray, val payload: ByteArray, val id: ByteArray = ByteArray(0)) {
    override fun equals(other: Any?) = other is NdefRec && tnf == other.tnf &&
        type.contentEquals(other.type) && payload.contentEquals(other.payload) && id.contentEquals(other.id)
    override fun hashCode() = 31 * (31 * tnf + type.contentHashCode()) + payload.contentHashCode()

    companion object {
        const val TNF_WELL_KNOWN = 1
        const val TNF_EXTERNAL = 4

        fun external(domain: String, type: String, payload: ByteArray) =
            NdefRec(TNF_EXTERNAL, "${domain.lowercase()}:${type.lowercase()}".toByteArray(Charsets.US_ASCII), payload)

        /** Android Application Record: Android öffnet beim Scan genau diese App. */
        fun androidApp(pkg: String) =
            NdefRec(TNF_EXTERNAL, "android.com:pkg".toByteArray(Charsets.US_ASCII), pkg.toByteArray(Charsets.US_ASCII))
    }
}

object Ndef {
    fun encode(records: List<NdefRec>): ByteArray {
        require(records.isNotEmpty())
        val out = ByteArrayOutputStream()
        records.forEachIndexed { i, r ->
            val short = r.payload.size < 256
            var hdr = r.tnf and 0x07
            if (i == 0) hdr = hdr or 0x80 // MB
            if (i == records.lastIndex) hdr = hdr or 0x40 // ME
            if (short) hdr = hdr or 0x10 // SR
            if (r.id.isNotEmpty()) hdr = hdr or 0x08 // IL
            out.write(hdr)
            out.write(r.type.size)
            if (short) out.write(r.payload.size)
            else { val n = r.payload.size; out.write(n ushr 24); out.write(n ushr 16 and 0xFF); out.write(n ushr 8 and 0xFF); out.write(n and 0xFF) }
            if (r.id.isNotEmpty()) out.write(r.id.size)
            out.write(r.type); out.write(r.id); out.write(r.payload)
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): List<NdefRec> {
        val recs = mutableListOf<NdefRec>()
        var p = 0
        fun u8(): Int { require(p < bytes.size) { "NDEF abgeschnitten" }; return bytes[p++].toInt() and 0xFF }
        fun take(n: Int): ByteArray {
            require(n >= 0 && p + n <= bytes.size) { "NDEF abgeschnitten" }
            return bytes.copyOfRange(p, p + n).also { p += n }
        }
        while (true) {
            val hdr = u8()
            val typeLen = u8()
            val payloadLen = if (hdr and 0x10 != 0) u8() else {
                val n = (u8().toLong() shl 24) or (u8().toLong() shl 16) or (u8().toLong() shl 8) or u8().toLong()
                require(n <= Int.MAX_VALUE) { "Record zu groß" }; n.toInt()
            }
            val idLen = if (hdr and 0x08 != 0) u8() else 0
            // Reihenfolge laut Spezifikation: TYPE, ID, PAYLOAD
            val type = take(typeLen); val id = take(idLen); val payload = take(payloadLen)
            recs += NdefRec(hdr and 0x07, type, payload, id)
            if (hdr and 0x40 != 0) break // ME
        }
        return recs
    }

    /** NDEF-Message in TLV verpacken (Type 2 Tag): 03 len msg FE */
    fun toTlv(message: ByteArray): ByteArray {
        val len = message.size
        val head = if (len < 0xFF) byteArrayOf(0x03, len.toByte())
        else byteArrayOf(0x03, 0xFF.toByte(), (len ushr 8).toByte(), len.toByte())
        return head + message + byteArrayOf(0xFE.toByte())
    }

    /** NDEF-Message aus dem Type-2-Tag-Speicher (ab Seite 4) extrahieren; null wenn keine. */
    fun fromTlv(mem: ByteArray): ByteArray? {
        var p = 0
        while (p < mem.size) {
            val t = mem[p].toInt() and 0xFF
            when (t) {
                0x00 -> { p++; continue } // NULL TLV
                0xFE -> return null       // Terminator
            }
            if (p + 1 >= mem.size) return null
            var len = mem[p + 1].toInt() and 0xFF
            var hdr = 2
            if (len == 0xFF) {
                if (p + 3 >= mem.size) return null
                len = ((mem[p + 2].toInt() and 0xFF) shl 8) or (mem[p + 3].toInt() and 0xFF); hdr = 4
            }
            if (t == 0x03) return if (p + hdr + len <= mem.size) mem.copyOfRange(p + hdr, p + hdr + len) else null
            p += hdr + len
        }
        return null
    }

    /** Fertiger Inhalt für einen Original-Tag. */
    fun focusTagMessage(payload: ByteArray, aarPackage: String?): ByteArray = encode(buildList {
        add(NdefRec.external(TagFormat.NDEF_DOMAIN, TagFormat.NDEF_TYPE, payload))
        if (aarPackage != null) add(NdefRec.androidApp(aarPackage))
    })

    fun findFocusPayload(records: List<NdefRec>): ByteArray? {
        val t = "${TagFormat.NDEF_DOMAIN}:${TagFormat.NDEF_TYPE}".toByteArray(Charsets.US_ASCII)
        return records.firstOrNull { it.tnf == NdefRec.TNF_EXTERNAL && it.type.contentEquals(t) }?.payload
    }
}

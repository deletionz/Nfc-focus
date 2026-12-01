package app.nfcfocus.tagtool

/**
 * Software-NTAG21x hinter einem ACR122U-artigen Leser – für Tests und `--simulate`.
 * Bildet ab: UID-Seiten schreibgeschützt, CC als OTP, PWD/PACK nicht lesbar, AUTH0-Schreibschutz.
 */
class SimulatedNtag(val uid: ByteArray = Ntag.hex("04A1B2C3D4E5F6"), val type: NtagType = NtagType.NTAG215) : Apdu {
    private val pages = type.pack + 1 + 0
    val mem = Array(pages) { ByteArray(4) }
    private var authenticated = false
    var present = true

    init {
        require(uid.size == 7)
        mem[0] = byteArrayOf(uid[0], uid[1], uid[2], (0x88 xor uid[0].toInt() xor uid[1].toInt() xor uid[2].toInt()).toByte())
        mem[1] = uid.copyOfRange(3, 7)
        mem[3] = byteArrayOf(0xE1.toByte(), 0x10, type.ccSize.toByte(), 0x00)
        mem[4] = byteArrayOf(0x03, 0x00, 0xFE.toByte(), 0x00) // leere NDEF (Werkszustand)
        mem[type.cfg0] = byteArrayOf(0x04, 0x00, 0x00, 0xFF.toByte()) // AUTH0=FF -> kein Schutz
        mem[type.pwd] = byteArrayOf(-1, -1, -1, -1)
    }

    private val ok = byteArrayOf(0x90.toByte(), 0x00)
    private val fail = byteArrayOf(0x63, 0x00)
    private fun auth0() = mem[type.cfg0][3].toInt() and 0xFF

    override fun transmit(cmd: ByteArray): ByteArray {
        if (!present) throw NfcException("Kein Tag auf dem Leser")
        val c = cmd.map { it.toInt() and 0xFF }
        return when {
            c.take(5) == listOf(0xFF, 0xCA, 0, 0, 0) -> uid + ok
            c.take(3) == listOf(0xFF, 0xB0, 0) -> {
                val p = c[3]
                if (p >= pages) fail
                else ByteArray(16) { i ->
                    val page = (p + i / 4) % pages
                    if (page == type.pwd || page == type.pack) 0 else mem[page][i % 4]
                } + ok
            }
            c.take(3) == listOf(0xFF, 0xD6, 0) -> {
                val p = c[3]; val d = cmd.copyOfRange(5, 9)
                when {
                    p < 3 || p >= pages -> fail
                    p >= auth0() && !authenticated -> fail
                    p == 3 -> { mem[3] = ByteArray(4) { (mem[3][it].toInt() or d[it].toInt()).toByte() }; ok }
                    else -> { mem[p] = d; ok }
                }
            }
            c.take(7) == listOf(0xFF, 0, 0, 0, c[4], 0xD4, 0x42) -> {
                val inner = cmd.copyOfRange(7, cmd.size)
                when (inner[0].toInt() and 0xFF) {
                    0x60 -> byteArrayOf(0xD5.toByte(), 0x43, 0, 0x00, 0x04, 0x04, 0x02, 0x01, 0x00,
                        when (type) { NtagType.NTAG213 -> 0x0F; NtagType.NTAG215 -> 0x11; NtagType.NTAG216 -> 0x13 }.toByte(), 0x03) + ok
                    0x1B -> if (inner.copyOfRange(1, 5).contentEquals(mem[type.pwd])) {
                        authenticated = true
                        byteArrayOf(0xD5.toByte(), 0x43, 0) + mem[type.pack].copyOf(2) + ok
                    } else byteArrayOf(0xD5.toByte(), 0x43, 0x01) + ok
                    else -> byteArrayOf(0xD5.toByte(), 0x43, 0x01) + ok
                }
            }
            else -> byteArrayOf(0x6A, 0x81.toByte())
        }
    }

    /** Neues Anlegen auf dem Leser = neue Session, Authentifizierung weg. */
    fun reconnect() { authenticated = false }
}

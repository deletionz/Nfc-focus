package app.nfcfocus.core.ntag

/**
 * Software-NTAG21x auf Befehlsebene – für Tests (PC-Tool, Admin-App) und Simulation.
 * Bildet ab: UID-Seiten schreibgeschützt, CC als OTP, PWD/PACK nicht lesbar, AUTH0-Schreibschutz.
 */
class SimulatedNtag(
    val uid: ByteArray = byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte(), 0xD4.toByte(), 0xE5.toByte(), 0xF6.toByte()),
    val type: NtagType = NtagType.NTAG215,
) : NtagIo {
    val mem = Array(type.pages) { ByteArray(4) }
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

    private fun check() { if (!present) throw NfcException("Tag entfernt") }
    private fun auth0() = mem[type.cfg0][3].toInt() and 0xFF

    override fun uid(): ByteArray { check(); return uid.copyOf() }

    override fun read4(page: Int): ByteArray {
        check()
        if (page !in 0 until type.pages) throw NfcException("Seite $page außerhalb")
        return ByteArray(16) { i ->
            val p = (page + i / 4) % type.pages
            if (p == type.pwd || p == type.pack) 0 else mem[p][i % 4]
        }
    }

    override fun write(page: Int, data: ByteArray) {
        check()
        when {
            page < 3 || page >= type.pages -> throw NfcException("Seite $page nicht beschreibbar")
            page >= auth0() && !authenticated -> throw NfcException("Seite $page geschützt (NAK)")
            page == 3 -> mem[3] = ByteArray(4) { (mem[3][it].toInt() or data[it].toInt()).toByte() } // OTP
            else -> mem[page] = data.copyOf()
        }
    }

    override fun transceive(cmd: ByteArray): ByteArray? {
        check()
        return when (cmd[0].toInt() and 0xFF) {
            0x60 -> byteArrayOf(0x00, 0x04, 0x04, 0x02, 0x01, 0x00,
                when (type) { NtagType.NTAG213 -> 0x0F; NtagType.NTAG215 -> 0x11; NtagType.NTAG216 -> 0x13 }.toByte(), 0x03)
            0x1B -> if (cmd.copyOfRange(1, 5).contentEquals(mem[type.pwd])) { authenticated = true; mem[type.pack].copyOf(2) } else null
            else -> null
        }
    }

    /** Neues Auflegen = neue Session, Authentifizierung weg. */
    fun reconnect() { authenticated = false }
}

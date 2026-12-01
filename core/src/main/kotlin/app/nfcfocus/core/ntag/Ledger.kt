package app.nfcfocus.core.ntag

import java.io.File
import java.time.Instant

/** Lokales Protokoll ausgegebener Tags (CSV neben dem Schlüssel). Verhindert doppelte Seriennummern. */
class Ledger(val file: File) {
    data class Entry(val serial: Long, val uid: String, val time: String, val locked: Boolean)

    fun entries(): List<Entry> = if (!file.exists()) emptyList() else file.readLines().drop(1).filter { it.isNotBlank() }.map {
        val f = it.split(",")
        Entry(f[0].toLong(), f[1], f[2], f.getOrNull(3) == "1")
    }

    fun serialFor(uid: String): Long? = entries().lastOrNull { it.uid == uid }?.serial
    fun nextSerial(): Long = (entries().maxOfOrNull { it.serial } ?: 0) + 1

    fun add(serial: Long, uid: String, locked: Boolean) {
        val other = entries().firstOrNull { it.serial == serial && it.uid != uid }
        require(other == null) { "Seriennummer $serial ist schon an ${other!!.uid} vergeben" }
        if (!file.exists()) file.writeText("serial,uid,time,locked\n")
        file.appendText("$serial,$uid,${Instant.now()},${if (locked) 1 else 0}\n")
    }
}

package app.nfcfocus.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.util.Log
import app.nfcfocus.core.Effect
import app.nfcfocus.core.Event
import app.nfcfocus.core.TagFormat
import app.nfcfocus.core.TagVerification
import app.nfcfocus.core.TagVerifier
import app.nfcfocus.core.toHex
import app.nfcfocus.data.StateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ergebnis eines Scans für die UI. */
sealed interface ScanResult {
    val message: String
    data class Locked(override val message: String) : ScanResult
    /** [focusedMs] = Dauer der gerade beendeten Sperre (für "Willkommen zurück – 1:23 h fokussiert"). */
    data class Unlocked(override val message: String, val focusedMs: Long? = null) : ScanResult
    data class Paired(override val message: String) : ScanResult
    data class Rejected(override val message: String) : ScanResult
}

data class PairingRequest(val profileId: String, val label: String)

class TagProcessor(
    private val repo: StateRepository,
    /** null = Build ohne gültigen Key -> nur unsignierte Tags, falls erlaubt. */
    private val verifier: TagVerifier?,
) {
    private val _pairing = MutableStateFlow<PairingRequest?>(null)
    val pairing: StateFlow<PairingRequest?> = _pairing.asStateFlow()

    private val _lastResult = MutableStateFlow<ScanResult?>(null)
    val lastResult: StateFlow<ScanResult?> = _lastResult.asStateFlow()

    fun startPairing(req: PairingRequest) { _pairing.value = req }
    fun cancelPairing() { _pairing.value = null }
    fun clearResult() { _lastResult.value = null }

    fun handle(tag: Tag): ScanResult {
        val msg = runCatching { Ndef.get(tag)?.cachedNdefMessage }.getOrNull()
        return handle(tag.id ?: ByteArray(0), msg)
    }

    fun handle(uid: ByteArray, message: NdefMessage?): ScanResult =
        handleRaw(uid, extractPayload(message?.records))

    @Synchronized
    fun handleRaw(uid: ByteArray, payload: ByteArray?): ScanResult {
        val result = process(uid, payload)
        Log.i(TAG, "Scan ${uid.toHex()} -> $result")
        _lastResult.value = result
        return result
    }

    private fun process(uid: ByteArray, payload: ByteArray?): ScanResult {
        if (uid.isEmpty()) return ScanResult.Rejected("Tag ohne UID – nicht unterstützt")
        val tagId = uid.toHex()
        val settings = repo.state.value.settings
        var serial: Long? = null
        if (settings.requireSignedTags || payload != null) {
            val v = verifier ?: return ScanResult.Rejected("App-Build ohne Tag-Schlüssel")
            when (val r = v.verify(uid, payload)) {
                is TagVerification.Valid -> serial = r.serial
                is TagVerification.Invalid ->
                    if (settings.requireSignedTags) return ScanResult.Rejected("Kein Original-Tag: ${r.reason}")
            }
        }

        _pairing.value?.let { req ->
            _pairing.value = null
            val out = repo.dispatch(Event.PairTag(tagId, serial, req.label, req.profileId))
            out.effects.filterIsInstance<Effect.Error>().firstOrNull()?.let { return ScanResult.Rejected(it.message) }
            return ScanResult.Paired("Tag „${req.label}“ gekoppelt")
        }

        val out = repo.dispatch(Event.TagScanned(tagId))
        val s = out.state
        for (e in out.effects) when (e) {
            is Effect.Locked -> return ScanResult.Locked("${s.profile(e.profileId)?.name ?: "Profil"} gesperrt")
            is Effect.Unlocked -> return ScanResult.Unlocked(
                e.profileIds.mapNotNull { s.profile(it)?.name }.joinToString() + " entsperrt",
                focusedMs = s.stats.sessions.lastOrNull()?.let { it.end - it.start },
            )
            Effect.TagNotPaired -> return ScanResult.Rejected("Tag ist nicht gekoppelt – zuerst in der App koppeln")
            is Effect.Error -> return ScanResult.Rejected(e.message)
            else -> Unit
        }
        return ScanResult.Rejected("Keine Aktion")
    }

    companion object {
        private const val TAG = "TagProcessor"
        val EXTERNAL_TYPE = "${TagFormat.NDEF_DOMAIN}:${TagFormat.NDEF_TYPE}".toByteArray(Charsets.US_ASCII)

        fun extractPayload(records: Array<NdefRecord>?): ByteArray? = records
            ?.firstOrNull { it.tnf == NdefRecord.TNF_EXTERNAL_TYPE && it.type.contentEquals(EXTERNAL_TYPE) }
            ?.payload

        /** Inhalt, der auf einen Original-Tag geschrieben wird (inkl. AAR, damit Android diese App öffnet). */
        fun buildMessage(payload: ByteArray, packageName: String): NdefMessage = NdefMessage(
            NdefRecord.createExternal(TagFormat.NDEF_DOMAIN, TagFormat.NDEF_TYPE, payload),
            NdefRecord.createApplicationRecord(packageName),
        )
    }
}

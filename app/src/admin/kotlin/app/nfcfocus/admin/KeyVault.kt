package app.nfcfocus.admin

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.nfcfocus.core.TagSigner
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Verschlüsselt Bytes mit einem nicht exportierbaren Schlüssel. */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(blob: ByteArray): ByteArray
}

/** AES-256-GCM im Android-Keystore (auf dem S24: hardwaregestützt, Schlüssel verlässt nie das Secure Element). */
class AndroidKeystoreWrapper(private val alias: String = "nfcfocus_admin_wrap") : KeyWrapper {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return c.iv + c.doFinal(plain) // iv(12) | ciphertext+tag
    }

    override fun unwrap(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        }
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

/** Speichert den Ed25519-Private-Key nur verschlüsselt. */
class KeyVault(private val prefs: SharedPreferences, private val wrapper: KeyWrapper) {
    fun hasKey() = prefs.contains(KEY)

    fun store(privateKey: ByteArray) {
        require(privateKey.size == 32) { "Schlüssel muss 32 Byte haben" }
        TagSigner(privateKey) // validiert
        prefs.edit().putString(KEY, Base64.encodeToString(wrapper.wrap(privateKey), Base64.NO_WRAP)).commit()
    }

    fun load(): ByteArray? = prefs.getString(KEY, null)?.let {
        runCatching { wrapper.unwrap(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull()
    }

    fun publicKey(): ByteArray? = load()?.let { TagSigner(it).publicKey }

    fun delete() { prefs.edit().remove(KEY).commit() }

    companion object {
        private const val KEY = "wrapped_private_key"

        /** Liest eine tagtool-Schlüsseldatei (Hex) – tolerant gegenüber Leerzeichen/Zeilenumbrüchen. */
        fun parseKeyFile(text: String): ByteArray {
            val hex = text.filter { !it.isWhitespace() }
            require(hex.length == 64 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                "Keine gültige Schlüsseldatei (erwartet 64 Hex-Zeichen)"
            }
            return ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
    }
}

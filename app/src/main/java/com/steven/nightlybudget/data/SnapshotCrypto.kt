package com.steven.nightlybudget.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Restore points are encrypted with a key that never leaves the Android Keystore, so a copy of the
 * app's private files is not a readable copy of the driver's finances.
 *
 * The live document is deliberately left as plain JSON: if the Keystore ever forgets its key, an
 * encrypted primary file would turn a budget that still exists into one nobody can open. A restore
 * point can be regenerated from the live document, so it is the half that can safely be sealed.
 *
 * [protect] falls back to plaintext whenever the Keystore is unavailable (a JVM test run, or a phone
 * with no secure hardware), and [reveal] accepts either form, so snapshots written by older builds
 * keep restoring.
 */
object SnapshotCrypto {
    private const val PREFIX = "enc:1:"
    private const val KEY_ALIAS = "nightly_budget_snapshot_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    /** Seals [plain]; returns it unchanged when no Keystore key can be used. */
    fun protect(plain: String): String = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        PREFIX + Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(body, Base64.NO_WRAP)
    }.getOrDefault(plain)

    /** Reads either form back, or null when a sealed copy cannot be opened on this phone. */
    fun reveal(stored: String): String? {
        if (!stored.startsWith(PREFIX)) return stored.takeIf { it.isNotBlank() }
        return runCatching {
            val parts = stored.removePrefix(PREFIX).split(":")
            if (parts.size != 2) return@runCatching null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val body = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }
}

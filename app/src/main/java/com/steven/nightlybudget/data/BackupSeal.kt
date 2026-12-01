package com.steven.nightlybudget.data

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * An export that leaves the phone carries the whole budget, so it is the one copy that has to be
 * sealed for real: a passphrase the driver chooses, stretched with PBKDF2, sealing the document
 * with AES-GCM. The envelope is still a JSON file, so a sealed backup can be recognised and opened
 * by the same Restore button — it just asks for the passphrase first.
 *
 * Plain exports stay available, because a backup nobody can open is worse than one that is merely
 * readable; the app warns instead of deciding for the driver.
 */
object BackupSeal {
    private const val FORMAT = "nightly-budget-sealed"
    private const val VERSION = 1
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun isSealed(text: String): Boolean = runCatching {
        JSONObject(text).optString("format") == FORMAT
    }.getOrDefault(false)

    /** Seals [plain] into the envelope; null when the passphrase is blank or encryption failed. */
    fun seal(plain: String, passphrase: String): String? {
        if (passphrase.isBlank()) return null
        return runCatching {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val key = derive(passphrase, salt, ITERATIONS)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            JSONObject().apply {
                put("format", FORMAT)
                put("version", VERSION)
                put("iterations", ITERATIONS)
                put("salt", Base64.getEncoder().encodeToString(salt))
                put("iv", Base64.getEncoder().encodeToString(cipher.iv))
                put("data", Base64.getEncoder().encodeToString(body))
            }.toString(2)
        }.getOrNull()
    }

    /** The document inside a sealed envelope, or null for a wrong passphrase or a damaged file. */
    fun open(text: String, passphrase: String): String? {
        if (passphrase.isBlank()) return null
        return runCatching {
            val envelope = JSONObject(text)
            if (envelope.optString("format") != FORMAT) return@runCatching null
            val iterations = envelope.optInt("iterations", ITERATIONS).coerceIn(10_000, 1_000_000)
            val salt = Base64.getDecoder().decode(envelope.getString("salt"))
            val iv = Base64.getDecoder().decode(envelope.getString("iv"))
            val body = Base64.getDecoder().decode(envelope.getString("data"))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                derive(passphrase, salt, iterations),
                GCMParameterSpec(128, iv),
            )
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun derive(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}

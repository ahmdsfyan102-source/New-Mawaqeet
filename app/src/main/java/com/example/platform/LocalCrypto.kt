package com.example.platform

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Standard Android JCA local cryptography helper (no third-party crypto, zero network):
 * - Salted PBKDF2WithHmacSHA256 password hashing (for Note locks, App Lock PIN, Backup password)
 * - AES-256-GCM authenticated encryption/decryption (no recovery possible if password is forgotten)
 */
object LocalCrypto {
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val SALT_BYTES = 16

    fun generateSaltBase64(): String {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    private fun deriveKeyBytes(password: String, saltBase64: String): ByteArray {
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun hashPassword(password: String, saltBase64: String): String {
        return Base64.encodeToString(deriveKeyBytes(password, saltBase64), Base64.NO_WRAP)
    }

    fun verifyPassword(password: String, saltBase64: String?, expectedHashBase64: String?): Boolean {
        if (saltBase64.isNullOrBlank() || expectedHashBase64.isNullOrBlank()) return false
        val actual = hashPassword(password, saltBase64)
        return constantTimeEquals(actual, expectedHashBase64)
    }

    fun encryptText(plainText: String, password: String, saltBase64: String): String {
        val key = SecretKeySpec(deriveKeyBytes(password, saltBase64), "AES")
        val iv = ByteArray(GCM_IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptText(cipherBase64: String, password: String, saltBase64: String): String? {
        return runCatching {
            val combined = Base64.decode(cipherBase64, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_BYTES) return null
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val data = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val key = SecretKeySpec(deriveKeyBytes(password, saltBase64), "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    fun encryptBytes(plain: ByteArray, password: String): ByteArray {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val key = SecretKeySpec(deriveKeyBytes(password, saltB64), "AES")
        val iv = ByteArray(GCM_IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(plain)
        // Header: MAGIC(4) + SALT(16) + IV(12) + DATA
        val magic = "MWQB".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(magic.size + salt.size + iv.size + encrypted.size)
        var pos = 0
        System.arraycopy(magic, 0, out, pos, magic.size); pos += magic.size
        System.arraycopy(salt, 0, out, pos, salt.size); pos += salt.size
        System.arraycopy(iv, 0, out, pos, iv.size); pos += iv.size
        System.arraycopy(encrypted, 0, out, pos, encrypted.size)
        return out
    }

    fun decryptBytes(payload: ByteArray, password: String): ByteArray? {
        return runCatching {
            if (payload.size <= 4 + SALT_BYTES + GCM_IV_BYTES) return null
            val magic = String(payload, 0, 4, Charsets.US_ASCII)
            if (magic != "MWQB") return null
            val salt = payload.copyOfRange(4, 4 + SALT_BYTES)
            val iv = payload.copyOfRange(4 + SALT_BYTES, 4 + SALT_BYTES + GCM_IV_BYTES)
            val data = payload.copyOfRange(4 + SALT_BYTES + GCM_IV_BYTES, payload.size)
            val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            val key = SecretKeySpec(deriveKeyBytes(password, saltB64), "AES")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(data)
        }.getOrNull()
    }

    fun isEncryptedBackup(payload: ByteArray): Boolean {
        return payload.size >= 4 && String(payload, 0, 4, Charsets.US_ASCII) == "MWQB"
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}

package com.omersusin.geckorium.core.portable

import java.security.MessageDigest

/**
 * How one Chromium browser hides passwords and cookies in its files.
 *
 * Android has one fixed key for all browsers ([ChromiumCrypto]). On a PC each
 * browser has its own key that belongs to the user account, see the module pc.
 */
interface ChromiumCipher {

    fun encrypt(plain: ByteArray): ByteArray

    /** Null when the value cannot be opened. A value without a version prefix is plain text. */
    fun decrypt(blob: ByteArray?): ByteArray?

    fun encryptCookie(value: String, host: String, schema: Int): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return encrypt(if (schema >= HOST_HASH_SCHEMA) sha256(host) + bytes else bytes)
    }

    /** Null when the cookie cannot be read or belongs to another host. */
    fun decryptCookie(blob: ByteArray, host: String, schema: Int): String? {
        val plain = decrypt(blob) ?: return null
        if (schema < HOST_HASH_SCHEMA) return String(plain, Charsets.UTF_8)
        if (plain.size < HASH_BYTES || !plain.copyOf(HASH_BYTES).contentEquals(sha256(host))) return null
        return String(plain, HASH_BYTES, plain.size - HASH_BYTES, Charsets.UTF_8)
    }

    companion object {
        /** From this cookie schema on, the value starts with SHA-256 of the host. */
        const val HOST_HASH_SCHEMA = 24
        private const val HASH_BYTES = 32

        private fun sha256(text: String): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    }
}

package com.omersusin.geckorium.core.portable

import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encryption that Chromium browsers use on Android for saved passwords and,
 * since cookie schema 24, for cookies.
 *
 * The key is the same constant in every browser and on every device
 * (PBKDF2-HMAC-SHA1 of "peanuts" with salt "saltysalt" and one round, see
 * components/os_crypt/sync/os_crypt_posix.cc). It hides data from a casual look
 * and nothing more. That is why a copy can be read here and written again for
 * another browser. Android Keystore is not involved.
 *
 * Checked with real profiles of Chrome 113 and Cromite 153.
 */
object ChromiumCrypto {

    /** From this cookie schema on, the value starts with SHA-256 of the host. */
    const val HOST_HASH_SCHEMA = 24

    private const val HASH_BYTES = 32
    private val PREFIX = "v10".toByteArray(Charsets.US_ASCII)
    private val KEY = SecretKeySpec(
        byteArrayOf(
            0xfd, 0x62, 0x1f, 0xe5, 0xa2, 0xb4, 0x02, 0x53,
            0x9d, 0xfa, 0x14, 0x7c, 0xa9, 0x27, 0x27, 0x78
        ),
        "AES"
    )
    private val IV = IvParameterSpec(ByteArray(16) { ' '.code.toByte() })

    private fun byteArrayOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    fun encrypt(plain: ByteArray): ByteArray {
        if (plain.isEmpty()) return plain
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, KEY, IV)
        return PREFIX + cipher.doFinal(plain)
    }

    /**
     * Null when the value uses another scheme or is damaged. Very old rows have
     * no prefix; Chromium reads them as plain text and so do we.
     */
    fun decrypt(blob: ByteArray?): ByteArray? {
        if (blob == null || blob.isEmpty()) return blob
        if (!startsWithVersion(blob)) return blob
        if (!blob.copyOf(PREFIX.size).contentEquals(PREFIX)) return null
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, KEY, IV)
            cipher.doFinal(blob, PREFIX.size, blob.size - PREFIX.size)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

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

    private fun startsWithVersion(blob: ByteArray): Boolean =
        blob.size > 3 && blob[0] == 'v'.code.toByte() &&
            blob[1] in '0'.code.toByte()..'9'.code.toByte() &&
            blob[2] in '0'.code.toByte()..'9'.code.toByte()

    private fun sha256(text: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
}

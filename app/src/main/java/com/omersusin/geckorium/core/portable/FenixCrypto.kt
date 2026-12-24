package com.omersusin.geckorium.core.portable

import org.json.JSONException
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encryption that Firefox for Android and its forks use for saved logins.
 *
 * Each login row holds a compact JWE ("dir" + A256GCM). The key is a random
 * 256 bit value that the browser stores as a JWK in its own preferences, so it
 * can be read with root. Sources: application-services components/support/
 * jwcrypto and components/logins, android-components LoginsCrypto.
 */
object FenixCrypto {

    /** The browser encrypts this text once to notice a lost or wrong key. */
    const val CANARY = "a string for checking validity of the key"

    private const val HEADER = "{\"alg\":\"dir\",\"enc\":\"A256GCM\"}"
    private const val TAG_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BYTES = 32
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

    /** The JWK document that the browser keeps under "loginsKey". */
    fun toJwk(key: ByteArray): String = "{\"kty\":\"oct\",\"k\":\"${encoder.encodeToString(key)}\"}"

    fun fromJwk(jwk: String?): ByteArray? = try {
        decoder.decode(JSONObject(jwk.orEmpty()).getString("k").trimEnd('='))
            .takeIf { it.size == KEY_BYTES }
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    fun encrypt(key: ByteArray, plain: String): String {
        val header = encoder.encodeToString(HEADER.toByteArray(Charsets.US_ASCII))
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val sealed = cipher(Cipher.ENCRYPT_MODE, key, iv, header).doFinal(plain.toByteArray(Charsets.UTF_8))
        val body = sealed.copyOf(sealed.size - TAG_BYTES)
        val tag = sealed.copyOfRange(sealed.size - TAG_BYTES, sealed.size)
        return listOf(header, "", encoder.encodeToString(iv), encoder.encodeToString(body), encoder.encodeToString(tag))
            .joinToString(".")
    }

    /** Null when the text is damaged or was made with another key. */
    fun decrypt(key: ByteArray, jwe: String?): String? {
        val parts = jwe?.split('.') ?: return null
        if (parts.size != 5) return null
        return try {
            val iv = decoder.decode(parts[2])
            val sealed = decoder.decode(parts[3]) + decoder.decode(parts[4])
            String(cipher(Cipher.DECRYPT_MODE, key, iv, parts[0]).doFinal(sealed), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray, header: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, iv))
            updateAAD(header.toByteArray(Charsets.US_ASCII))
        }
}

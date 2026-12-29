package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.ChromiumCipher
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.Win32Exception
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encryption of one Chromium browser on a PC.
 *
 * Windows: AES-GCM, "v10" + 12 bytes nonce. The key is in "Local State", sealed
 * for the Windows account (DPAPI). Newer Chrome uses "v20", which only Chrome
 * itself may open. Geckorium respects that: these values count as unreadable and
 * the user gets the way over a CSV file.
 * macOS and Linux: AES-CBC with a key from a password in the keychain.
 * Source: components/os_crypt
 */
class PcCipher private constructor(
    private val gcm: SecretKeySpec?,
    private val cbc: Map<String, SecretKeySpec>,
    private val writeWith: String
) : ChromiumCipher {

    /** Values that only the browser itself can open. */
    var appBound = 0
        private set

    val canWrite: Boolean get() = gcm != null || writeWith in cbc

    override fun encrypt(plain: ByteArray): ByteArray {
        if (plain.isEmpty()) return plain
        gcm?.let { key ->
            val nonce = ByteArray(12).also(random::nextBytes)
            return "v10".toByteArray() + nonce + run(Cipher.ENCRYPT_MODE, key, nonce, plain)
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(cbc[writeWith]) { "No key" }, SPACES)
        return writeWith.toByteArray() + cipher.doFinal(plain)
    }

    override fun decrypt(blob: ByteArray?): ByteArray? {
        if (blob == null || blob.isEmpty()) return blob
        val prefix = if (blob.size > 3) String(blob, 0, 3, Charsets.ISO_8859_1) else ""
        if (!VERSION.matches(prefix)) {
            // Before 2020 Windows sealed every value on its own. On other systems it is plain text.
            return if (gcm != null) unprotect(blob) else blob
        }
        if (prefix == "v20") appBound++
        return try {
            if (gcm != null) {
                if (prefix != "v10" || blob.size < 3 + 12 + 16) null
                else run(Cipher.DECRYPT_MODE, gcm, blob.copyOfRange(3, 15), blob.copyOfRange(15, blob.size))
            } else {
                val key = cbc[prefix] ?: return null
                Cipher.getInstance("AES/CBC/PKCS5Padding").run {
                    init(Cipher.DECRYPT_MODE, key, SPACES)
                    doFinal(blob, 3, blob.size - 3)
                }
            }
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun run(mode: Int, key: SecretKeySpec, nonce: ByteArray, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, key, GCMParameterSpec(128, nonce))
            doFinal(data)
        }

    companion object {
        private val random = SecureRandom()
        private val VERSION = Regex("v\\d\\d")
        private val SPACES = IvParameterSpec(ByteArray(16) { ' '.code.toByte() })

        fun open(browser: PcBrowser, os: Os, diary: Diary): PcCipher {
            val cipher = when (os) {
                Os.WINDOWS -> PcCipher(windowsKey(browser.root), emptyMap(), "v10")
                Os.MACOS -> {
                    val name = browser.known?.keychain?.ifEmpty { null } ?: browser.label
                    val word = output("security", "find-generic-password", "-w", "-s", "$name Safe Storage")
                    PcCipher(null, word?.let { mapOf("v10" to key(it, 1003)) }.orEmpty(), "v10")
                }
                Os.LINUX -> {
                    val word = linuxPassword(browser)
                    val keys = mapOf("v10" to key("peanuts", 1)) + word?.let { mapOf("v11" to key(it, 1)) }.orEmpty()
                    PcCipher(null, keys, if (word != null) "v11" else "v10")
                }
            }
            diary.add(DiaryCode.READ, "category" to "KEY", "ok" to cipher.canWrite, "write_with" to cipher.writeWith, "keys" to cipher.cbc.size)
            return cipher
        }

        fun forTest(password: String) = PcCipher(null, mapOf("v10" to key("peanuts", 1), "v11" to key(password, 1)), "v11")

        private fun key(password: String, rounds: Int): SecretKeySpec {
            val spec = PBEKeySpec(password.toCharArray(), "saltysalt".toByteArray(), rounds, 128)
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded, "AES")
        }

        private fun windowsKey(root: File): SecretKeySpec? = try {
            val sealed = JSONObject(File(root, "Local State").readText()).optJSONObject("os_crypt")?.optString("encrypted_key").orEmpty()
            val bytes = Base64.getDecoder().decode(sealed)
            if (bytes.size < 6 || String(bytes, 0, 5) != "DPAPI") null
            else unprotect(bytes.copyOfRange(5, bytes.size))?.let { SecretKeySpec(it, "AES") }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun unprotect(blob: ByteArray): ByteArray? = try {
            Crypt32Util.cryptUnprotectData(blob)
        } catch (_: Win32Exception) {
            null
        } catch (_: LinkageError) {
            null
        }

        /** GNOME Keyring and others through secret-tool, KDE through kwallet-query. */
        private fun linuxPassword(browser: PcBrowser): String? {
            val name = browser.known?.keyring?.ifEmpty { null } ?: browser.label.lowercase()
            output("secret-tool", "lookup", "application", name)?.let { return it }
            val folder = browser.known?.keychain?.ifEmpty { null } ?: browser.label
            return output("kwallet-query", "-r", "$folder Safe Storage", "-f", "$folder Keys", "kdewallet")
                ?.takeIf { !it.startsWith("Failed") }
        }

        /** Null when the program is missing, says no or finds nothing. The first call can ask the user for a password. */
        private fun output(vararg command: String): String? = try {
            val process = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            process.outputStream.close()
            val text = java.util.concurrent.CompletableFuture.supplyAsync { process.inputStream.readBytes().toString(Charsets.UTF_8) }
            if (!process.waitFor(90, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                null
            } else {
                text.get().trimEnd('\n').takeIf { process.exitValue() == 0 && it.isNotEmpty() }
            }
        } catch (_: IOException) {
            null
        }
    }
}

package com.omersusin.geckorium.transfer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.PasswordCsv
import com.omersusin.geckorium.core.portable.SavedLogin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Passwords that travel as a CSV file. Chrome keeps its passwords inside Google
 * Password Manager, where no other app can read or write. It exports and
 * imports files, though, so a file is the bridge in both directions.
 *
 * Passwords wait in memory and only for [KEEP_MILLIS]. Geckorium never writes
 * them to a place that the user did not pick, and it offers to delete the file
 * when it is no longer needed.
 */
class PasswordFiles(private val scope: CoroutineScope) {

    /** Passwords for a browser that takes them only from a file. */
    data class Waiting(val targetPackage: String, val targetLabel: String, val count: Int)

    /** A file on the phone that anyone can read. [importInto] is the browser that still has to read it. */
    data class Exposed(val uri: Uri, val importInto: String = "")

    private val _waiting = MutableStateFlow<Waiting?>(null)
    val waiting: StateFlow<Waiting?> = _waiting.asStateFlow()

    private val _exposed = MutableStateFlow<Exposed?>(null)
    val exposed: StateFlow<Exposed?> = _exposed.asStateFlow()

    private var outgoing: List<SavedLogin> = emptyList()
    private var incoming: LoginReadResult? = null
    private var timer: Job? = null

    // ---- From a browser into a file ------------------------------------------------

    @Synchronized
    fun put(targetPackage: String, targetLabel: String, logins: List<SavedLogin>) {
        outgoing = logins
        _waiting.value = Waiting(targetPackage, targetLabel, logins.size).takeIf { logins.isNotEmpty() }
        forgetLater()
    }

    /** Writes the file that Chrome and most other browsers import. */
    suspend fun save(resolver: ContentResolver, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val (logins, target) = synchronized(this@PasswordFiles) { outgoing to _waiting.value }
        if (logins.isEmpty() || target == null) return@withContext false
        val done = try {
            // "wt" also shortens a longer file that was there before.
            resolver.openOutputStream(uri, "wt")?.use { it.write(PasswordCsv.write(logins).toByteArray()) } != null
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (done) {
            _exposed.value = Exposed(uri, target.targetPackage)
            forget()
        }
        done
    }

    // ---- From a file into a browser ------------------------------------------------

    /** Reads a file that another browser or a password manager exported. Returns how many passwords it holds. */
    suspend fun load(resolver: ContentResolver, uri: Uri): Int = withContext(Dispatchers.IO) {
        val read = try {
            resolver.openInputStream(uri)?.use { input ->
                val bytes = input.readNBytesUpTo(MAX_BYTES)
                PasswordCsv.read(String(bytes, Charsets.UTF_8))
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        val found = read?.logins.orEmpty().size
        synchronized(this@PasswordFiles) {
            incoming = read.takeIf { found > 0 }
            if (found > 0) forgetLater()
        }
        if (found > 0) _exposed.value = Exposed(uri)
        found
    }

    /** Hands the loaded passwords to the engine, once. */
    @Synchronized
    fun take(): LoginReadResult? = incoming.also { incoming = null }

    // ---- Tidying up ------------------------------------------------------------------

    /** Deletes the file. False when its place does not allow that. */
    suspend fun delete(resolver: ContentResolver): Boolean = withContext(Dispatchers.IO) {
        val uri = _exposed.value?.uri ?: return@withContext true
        val done = try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // Every storage app has its own idea of an error here.
            false
        }
        _exposed.value = null
        done
    }

    /** Forgets the passwords, not the file. */
    @Synchronized
    fun forget() {
        outgoing = emptyList()
        incoming = null
        _waiting.value = null
        timer?.cancel()
        timer = null
    }

    private fun forgetLater() {
        timer?.cancel()
        timer = scope.launch {
            delay(KEEP_MILLIS)
            forget()
        }
    }

    private fun java.io.InputStream.readNBytesUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 16)
        while (out.size() <= limit) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
        }
        throw IOException("Too big for a password file")
    }

    companion object {
        /** Stands where a package name would be when the source is a file. */
        const val SOURCE = "password.file"

        private const val KEEP_MILLIS = 30 * 60 * 1_000L
        private const val MAX_BYTES = 16 * 1024 * 1024
    }
}

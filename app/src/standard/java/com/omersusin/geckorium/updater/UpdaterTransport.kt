package com.omersusin.geckorium.updater

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale

internal object UpdaterUrlPolicy {
    const val MAX_REDIRECTS = 5
    private val ALLOWED_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com"
    )
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    fun isRedirect(code: Int): Boolean = code in REDIRECT_CODES

    fun validate(raw: String): URI {
        val uri = try {
            URI(raw.trim())
        } catch (e: Exception) {
            throw IOException("untrusted-url", e)
        }
        if (uri.scheme != "https" || uri.userInfo != null) {
            throw IOException("untrusted-url")
        }
        if (uri.port != -1 && uri.port != 443) {
            throw IOException("untrusted-url")
        }
        val host = uri.host?.lowercase(Locale.US) ?: throw IOException("untrusted-url")
        if (host !in ALLOWED_HOSTS) {
            throw IOException("untrusted-host")
        }
        return uri
    }

    fun resolveRedirect(currentUrl: String, location: String?, redirectsSoFar: Int): String {
        if (redirectsSoFar >= MAX_REDIRECTS) throw IOException("too-many-redirects")
        val rawLocation = location?.trim().orEmpty()
        if (rawLocation.isEmpty() || rawLocation.any { it == '\r' || it == '\n' || it == '\\' }) {
            throw IOException("missing-redirect")
        }
        val resolved = try {
            validate(currentUrl).resolve(rawLocation)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("untrusted-url", e)
        }
        return validate(resolved.toString()).toString()
    }
}

internal class RedirectingHttpFetcher(
    private val fetch: (String, Map<String, String>) -> HttpReply
) {
    fun get(url: String, headers: Map<String, String>): HttpReply {
        var current = UpdaterUrlPolicy.validate(url).toString()
        var redirects = 0
        while (true) {
            val reply = fetch(current, headers)
            if (!UpdaterUrlPolicy.isRedirect(reply.code)) return reply
            val location = reply.headers.entries
                .firstOrNull { it.key.equals("location", ignoreCase = true) }
                ?.value
            current = UpdaterUrlPolicy.resolveRedirect(current, location, redirects)
            redirects += 1
        }
    }
}

internal class HttpUrlConnectionTransport(
    private val userAgent: String
) : HttpTransport {
    private val fetcher = RedirectingHttpFetcher { target, headers ->
        fetchOnce(target, headers)
    }

    override fun get(url: String, headers: Map<String, String>): HttpReply =
        fetcher.get(url, headers)

    private fun fetchOnce(url: String, headers: Map<String, String>): HttpReply {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = false
            requestMethod = "GET"
            setRequestProperty("User-Agent", userAgent)
            for ((name, value) in headers) setRequestProperty(name, value)
        }
        return try {
            val code = conn.responseCode
            val stream = when {
                code in 200..299 -> conn.inputStream
                UpdaterUrlPolicy.isRedirect(code) -> null
                else -> conn.errorStream
            }
            val body = stream?.use {
                readLimited(it, UpdaterConstants.MAX_API_BYTES.toInt())
            }.orEmpty()
            val replyHeaders = mutableMapOf<String, String>()
            for ((name, values) in conn.headerFields) {
                if (name == null) continue
                replyHeaders[name.lowercase(Locale.US)] = values.joinToString(",")
            }
            HttpReply(code, replyHeaders, body)
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw IOException("response-too-large")
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}

internal class DownloadCancelledException : IOException("cancelled")

internal class UpdaterDownloader(private val userAgent: String) {
    @Throws(IOException::class)
    fun download(
        url: String,
        destination: File,
        maxBytes: Long,
        onProgress: (bytes: Long, totalBytes: Long) -> Unit,
        shouldContinue: () -> Boolean
    ) {
        var current = UpdaterUrlPolicy.validate(url).toString()
        var redirects = 0
        while (true) {
            if (!shouldContinue()) throw DownloadCancelledException()
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/octet-stream")
            }
            var followRedirect = false
            try {
                val code = conn.responseCode
                if (UpdaterUrlPolicy.isRedirect(code)) {
                    current = UpdaterUrlPolicy.resolveRedirect(
                        current,
                        conn.getHeaderField("Location"),
                        redirects
                    )
                    redirects += 1
                    followRedirect = true
                } else {
                    if (code != 200) throw IOException("http-$code")
                    val contentLength = conn.contentLengthLong
                    val total = if (contentLength > 0L) contentLength else 0L
                    if (total > maxBytes) throw IOException("too-large")
                    destination.parentFile?.let { dir ->
                        if (!dir.exists() && !dir.mkdirs()) throw IOException("storage")
                    }
                    if (destination.exists() && !destination.delete()) throw IOException("storage")
                    var written = 0L
                    val buffer = ByteArray(64 * 1024)
                    try {
                        conn.inputStream.use { input ->
                            FileOutputStream(destination).use { output ->
                                while (true) {
                                    if (!shouldContinue()) throw DownloadCancelledException()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    written += read
                                    if (written > maxBytes) throw IOException("too-large")
                                    output.write(buffer, 0, read)
                                    onProgress(written, total)
                                }
                                output.flush()
                            }
                        }
                    } catch (e: FileNotFoundException) {
                        throw IOException("storage", e)
                    } catch (e: SecurityException) {
                        throw IOException("storage", e)
                    }
                    if (total > 0L && written != total) throw IOException("length-mismatch")
                    if (written <= 0L) throw IOException("empty-download")
                    return
                }
            } finally {
                conn.disconnect()
            }
            if (followRedirect) continue
        }
    }
}

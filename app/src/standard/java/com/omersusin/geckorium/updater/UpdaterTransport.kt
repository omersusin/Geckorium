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

internal class HttpUrlConnectionTransport(
    private val userAgent: String
) : HttpTransport {
    override fun get(url: String, headers: Map<String, String>): HttpReply {
        val uri = URI(url)
        if (uri.scheme != "https") throw IOException("https required")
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
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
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
        var current = url
        var redirects = 0
        while (true) {
            if (!shouldContinue()) throw DownloadCancelledException()
            validateDownloadUrl(current)
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    redirects += 1
                    if (redirects > 4) throw IOException("too-many-redirects")
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("missing-redirect")
                    current = URL(URL(current), location).toString()
                    continue
                }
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
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun validateDownloadUrl(raw: String) {
        val uri = URI(raw)
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) {
            throw IOException("untrusted-url")
        }
        val host = uri.host?.lowercase(Locale.US) ?: throw IOException("untrusted-url")
        val allowed = host == "github.com" ||
            host == "api.github.com" ||
            host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
        if (!allowed) throw IOException("untrusted-host")
    }
}

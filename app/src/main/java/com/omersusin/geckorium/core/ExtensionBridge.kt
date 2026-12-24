package com.omersusin.geckorium.core

import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.CancellationException
import org.iq80.leveldb.CompressionType
import org.iq80.leveldb.impl.Iq80DBFactory
import org.iq80.leveldb.Options
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Firefox -> Chromium extension bridge.
 *
 * The app cannot run an extension inside another extension's storage context.
 * It can, however, do the two pieces Chromium-compatible browsers need:
 *
 *  1. find the same extension in the Chrome Web Store,
 *  2. convert Firefox storage.local values into Chromium's LevelDB format.
 *
 * Installation is opened in the target browser because Chrome Web Store
 * installs require a user gesture. Downloaded packages stay app-private;
 * sharing or exporting them is an explicit user action.
 */
internal sealed interface StoreResolution {
    data class Found(val match: ExtensionBridge.StoreMatch) : StoreResolution
    data class Blocked(val reason: String) : StoreResolution
    data object NotFound : StoreResolution
}

internal object ExtensionBridge {

    data class StoreMatch(
        val id: String,
        val name: String,
        val storeUrl: String
    )

    sealed interface SearchClassification {
        data class Candidates(val ids: List<String>) : SearchClassification
        data object NoResults : SearchClassification
        data class Blocked(val reason: String) : SearchClassification
    }

    private val WELL_KNOWN_STORE_MATCHES: Map<String, StoreMatch> = listOf(
        Triple(
            "I still don't care about cookies",
            "edibdbjcniadpccecjdfdjjppcpchdlm",
            "I still don't care about cookies"
        ),
        Triple("Dark Reader", "eimadpbcbfnmbkopoojfekhnkhdbieeh", "Dark Reader"),
        Triple("Privacy Badger", "pkehgijcmpdhfbdbbnkijodmdjhbjlgp", "Privacy Badger")
    ).associate { (sourceName, id, title) ->
        normalizeName(sourceName) to StoreMatch(
            id = id,
            name = title,
            storeUrl = "https://chromewebstore.google.com/detail/$id"
        )
    }

    data class ImportResult(
        val targetId: String,
        val targetName: String,
        val valuesImported: Int,
        val source: String,
        val crxPath: String? = null,
        val warning: String? = null,
        val existingPreserved: Int = 0
    )

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

    /**
     * Find the Chrome Web Store counterpart by name. DuckDuckGo's HTML search
     * is used instead of the store's JS-only search endpoint. Anti-bot pages
     * and empty responses are reported as blocked rather than "no match".
     */
    suspend fun resolveStore(name: String): StoreResolution {
        if (name.isBlank()) return StoreResolution.NotFound
        val fallback = fallbackStoreMatch(name)
        val query = "site:chromewebstore.google.com/detail \"$name\""
        val encoded = try {
            URLEncoder.encode(query, "UTF-8")
        } catch (_: Exception) {
            query.replace(" ", "+")
        }
        val response = httpTextResult("https://html.duckduckgo.com/html/?q=$encoded")
        val classification = if (response == null) {
            SearchClassification.Blocked("network")
        } else {
            classifyStoreSearch(response.code, response.body)
        }
        if (classification is SearchClassification.Blocked) {
            return resolutionForBlockedSearch(name, classification.reason)
        }
        if (classification is SearchClassification.Candidates) {
            var titleFailures = 0
            for (id in classification.ids.take(8)) {
                val storeUrl = "https://chromewebstore.google.com/detail/$id"
                val title = storeTitle(id)
                if (title == null) {
                    titleFailures++
                    continue
                }
                if (namesMatch(name, title)) {
                    return StoreResolution.Found(StoreMatch(id, title, storeUrl))
                }
            }
            if (titleFailures > 0 && titleFailures == classification.ids.take(8).size) {
                return resolutionForBlockedSearch(name, "store-page-unavailable")
            }
        }
        fallback?.let { return StoreResolution.Found(it) }
        // Never fall back to the first search hit: a wrong extension ID would
        // write Firefox data into another extension's LevelDB, which is worse
        // than reporting that no counterpart was found.
        return StoreResolution.NotFound
    }

    internal fun classifyStoreSearch(code: Int, body: String): SearchClassification {
        if (code != 200) return SearchClassification.Blocked("http-$code")
        if (body.isBlank()) return SearchClassification.Blocked("empty")
        val lower = body.lowercase(Locale.US)
        if (lower.contains("anomaly.js") ||
            lower.contains("challenge-form") ||
            lower.contains("captcha") ||
            lower.contains("unusual traffic")
        ) {
            return SearchClassification.Blocked("anti-bot")
        }
        val ids = extractStoreIds(body)
        if (ids.isNotEmpty()) return SearchClassification.Candidates(ids)
        if (lower.contains("no results") || lower.contains("result__a")) {
            return SearchClassification.NoResults
        }
        return SearchClassification.Blocked("unexpected-page")
    }

    internal fun extractStoreIds(html: String): List<String> {
        val ids = LinkedHashSet<String>()
        for (match in Regex("uddg=([^&\"']+)").findAll(html)) {
            val url = try {
                URLDecoder.decode(match.groupValues[1], "UTF-8")
            } catch (_: Exception) {
                continue
            }
            extensionIdFromUrl(url)?.let { ids.add(it) }
        }
        for (match in Regex("https?://chromewebstore\\.google\\.com/detail/[^\\s\"'<>]+")
            .findAll(html)) {
            extensionIdFromUrl(match.value)?.let { ids.add(it) }
        }
        return ids.toList()
    }

    internal fun fallbackStoreMatch(name: String): StoreMatch? =
        WELL_KNOWN_STORE_MATCHES[normalizeName(name)]

    internal fun resolutionForBlockedSearch(name: String, reason: String): StoreResolution =
        fallbackStoreMatch(name)?.let { StoreResolution.Found(it) }
            ?: StoreResolution.Blocked(reason)

    /** Open the store's own search when there is no exact name match. */
    fun storeSearchUrl(name: String): String {
        val encoded = try {
            URLEncoder.encode(name, "UTF-8")
        } catch (_: Exception) {
            name.replace(" ", "+")
        }
        return "https://chromewebstore.google.com/search/$encoded"
    }

    private fun extensionIdFromUrl(url: String): String? {
        val match = Regex("/detail/(?:[^/]+/)?([a-p]{32})").find(url) ?: return null
        return match.groupValues[1]
    }

    private fun storeTitle(id: String): String? {
        val result = httpTextResult("https://chromewebstore.google.com/detail/$id?hl=en")
            ?: return null
        if (result.code != 200) return null
        val html = result.body
        Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?.let { raw ->
                return unescape(raw)
                    .replace(Regex("\\s*-\\s*Chrome Web Store\\s*$", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
        return null
    }

    private fun namesMatch(source: String, target: String): Boolean {
        val a = normalizeName(source)
        val b = normalizeName(target)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        val at = a.split(' ').filter { it.length > 2 }.toSet()
        val bt = b.split(' ').filter { it.length > 2 }.toSet()
        if (at.isEmpty() || bt.isEmpty()) return false
        val overlap = at.intersect(bt).size
        return overlap >= maxOf(1, minOf(at.size, bt.size) / 2)
    }

    internal fun normalizeName(value: String): String = value
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9]+"), " ")
        .replace(
            Regex("\\b(chrome|chromium|extension|addon|add on|for|the|official)\\b"),
            " "
        )
        .replace(Regex("\\s+"), " ")
        .trim()

    /**
     * Download the signed CRX and copy it to Downloads. Bare installs signed
     * CRX files from its extensions page, and also offers a downloaded CRX.
     */
    suspend fun downloadCrx(
        id: String,
        name: String,
        cacheDir: File
    ): String? {
        val url = "https://clients2.google.com/service/update2/crx" +
            "?response=redirect&prodversion=130.0&acceptformat=crx2,crx3" +
            "&x=id%3D$id%26uc"
        val conn = open(url) ?: return null
        val safe = name.replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_').ifBlank { id }.take(80)
        val temp = File(cacheDir, "$safe.crx")
        try {
            var total = 0L
            conn.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > 256L * 1024 * 1024) {
                            temp.delete()
                            return null
                        }
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (temp.length() < 4) return null
            val head = ByteArray(4)
            temp.inputStream().use { it.read(head) }
            if (String(head, StandardCharsets.US_ASCII) != "Cr24") {
                temp.delete()
                return null
            }
            // Keep the package app-private. Copying it to shared Downloads
            // is an explicit user action, never part of an automatic run.
            return if (temp.isFile && temp.length() >= 4L) {
                temp.absolutePath
            } else {
                temp.delete()
                null
            }
        } catch (_: Exception) {
            temp.delete()
            return null
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    /**
     * Open the exact store page. The final "Add to Chrome" tap is a user
     * gesture that Chrome/Chromium requires; the app cannot legally click it
     * through another app's UI without an accessibility service.
     */
    suspend fun openStore(pkg: String, url: String): Boolean {
        val result = RootHelper.exec(
            "am start -a android.intent.action.VIEW -d ${BrowserPaths.q(url)} " +
                "-p ${BrowserPaths.q(pkg)} >/dev/null 2>&1"
        )
        return result.success
    }

    /**
     * Write [values] into `Local Extension Settings/<targetId>`.
     *
     * The target profile is first copied into the app cache, merged with a
     * LevelDB writer, then copied back as the target UID. The browser must be
     * stopped (the caller force-stops it).
     */
    suspend fun importData(
        targetPkg: String,
        targetProfileDir: String,
        targetId: String,
        targetName: String,
        values: Map<String, Any?>,
        source: String,
        cacheDir: File,
        preserveExisting: Boolean = true
    ): ImportResult? {
        if (values.isEmpty()) return null
        val targetDir = "$targetProfileDir/Local Extension Settings/$targetId"
        val localDir = File(cacheDir, "ext_${targetId}_${System.currentTimeMillis()}")
        try {
            localDir.deleteRecursively()
            if (!localDir.mkdirs()) {
                return ImportResult(
                    targetId, targetName, 0, source,
                    warning = "Could not prepare the extension cache; target preserved."
                )
            }

            val uid = android.os.Process.myUid()
            val hasExisting = BrowserPaths.exists(targetDir)
            if (hasExisting) {
                val copied = RootHelper.exec(
                    "if [ -d ${BrowserPaths.q(targetDir)} ] && { " +
                        "cp -a ${BrowserPaths.q(targetDir)}/. ${BrowserPaths.q(localDir.absolutePath)}/ 2>/dev/null || " +
                        "cp -rf ${BrowserPaths.q(targetDir)}/. ${BrowserPaths.q(localDir.absolutePath)}/ 2>/dev/null; }; then " +
                        "chown -R $uid:$uid ${BrowserPaths.q(localDir.absolutePath)} 2>/dev/null || true; " +
                        "chmod -R u+rwX ${BrowserPaths.q(localDir.absolutePath)} 2>/dev/null || true; " +
                        "echo __COPIED__; else echo __COPY_FAILED__; fi"
                )
                if (!copied.stdout.contains("__COPIED__")) {
                    return ImportResult(
                        targetId, targetName, 0, source,
                        warning = "Could not read the existing extension database; target preserved."
                    )
                }
            }

            val options = Options()
                .createIfMissing(true)
                .compressionType(CompressionType.SNAPPY)
                .verifyChecksums(false)

            var db = try {
                Iq80DBFactory.factory.open(localDir, options)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (hasExisting) {
                    // Never replace an existing extension database with a new
                    // empty one when the existing LevelDB cannot be opened.
                    return ImportResult(
                        targetId, targetName, 0, source,
                        warning = "Existing extension database could not be opened; target preserved (${e.message})."
                    )
                }
                // A fresh target database that cannot be opened is recreated
                // cleanly; there is no existing user data to lose.
                localDir.deleteRecursively()
                if (!localDir.mkdirs()) {
                    return ImportResult(
                        targetId, targetName, 0, source,
                        warning = "Could not prepare a new extension database; target preserved."
                    )
                }
                try {
                    Iq80DBFactory.factory.open(
                        localDir,
                        Options().createIfMissing(true).compressionType(CompressionType.SNAPPY)
                    )
                } catch (e2: Exception) {
                    return ImportResult(
                        targetId, targetName, 0, source,
                        warning = "Could not create an extension database; target preserved (${e2.message})."
                    )
                }
            }

            var imported = 0
            var existingPreserved = 0
            var warning: String? = null
            try {
                val plan = ExtensionStorageMerge.plan(
                    values = values,
                    preserveExisting = preserveExisting
                ) { key ->
                    db.get(key.toByteArray(StandardCharsets.UTF_8)) != null
                }
                existingPreserved = plan.existingPreserved
                val batch = db.createWriteBatch()
                try {
                    for ((key, value) in plan.toImport) {
                        batch.put(
                            key.toByteArray(StandardCharsets.UTF_8),
                            jsonString(value).toByteArray(StandardCharsets.UTF_8)
                        )
                        imported++
                    }
                    if (imported > 0) db.write(batch)
                } finally {
                    try { batch.close() } catch (_: Exception) {}
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                imported = 0
                warning = "Could not merge the existing extension database: ${e.message}"
            } finally {
                try { db.close() } catch (_: Exception) {}
            }

            if (imported == 0) {
                return ImportResult(
                    targetId = targetId,
                    targetName = targetName,
                    valuesImported = 0,
                    source = source,
                    warning = warning ?: if (existingPreserved > 0) {
                        "existing target settings preserved; no new keys to import"
                    } else {
                        "Extension data conversion produced no values."
                    },
                    existingPreserved = existingPreserved
                )
            }

            val targetUid = BrowserPaths.uid(targetPkg)
            val stage = "$targetDir.geckorium-new"
            val old = "$targetDir.geckorium-old"
            val script = buildString {
                append("rm -rf ${BrowserPaths.q(stage)} ${BrowserPaths.q(old)} 2>/dev/null; ")
                append("mkdir -p ${BrowserPaths.q("$targetProfileDir/Local Extension Settings")} || { echo __STAGE_FAILED__; exit 0; }; ")
                append("mkdir -p ${BrowserPaths.q(stage)} || { echo __STAGE_FAILED__; exit 0; }; ")
                append("if ! { cp -a ${BrowserPaths.q(localDir.absolutePath)}/. ${BrowserPaths.q(stage)}/ 2>/dev/null || " +
                    "cp -rf ${BrowserPaths.q(localDir.absolutePath)}/. ${BrowserPaths.q(stage)}/ 2>/dev/null; }; then " +
                    "rm -rf ${BrowserPaths.q(stage)}; echo __STAGE_FAILED__; exit 0; fi; ")
                append("if [ ! -f ${BrowserPaths.q("$stage/CURRENT")} ]; then " +
                    "rm -rf ${BrowserPaths.q(stage)}; echo __STAGE_INVALID__; exit 0; fi; ")
                append("if [ -e ${BrowserPaths.q(targetDir)} ]; then " +
                    "mv ${BrowserPaths.q(targetDir)} ${BrowserPaths.q(old)} 2>/dev/null || { " +
                    "rm -rf ${BrowserPaths.q(stage)}; echo __TARGET_BUSY__; exit 0; }; fi; ")
                append("if ! mv ${BrowserPaths.q(stage)} ${BrowserPaths.q(targetDir)} 2>/dev/null; then " +
                    "rm -rf ${BrowserPaths.q(targetDir)}; " +
                    "if [ -e ${BrowserPaths.q(old)} ]; then " +
                    "mv ${BrowserPaths.q(old)} ${BrowserPaths.q(targetDir)} 2>/dev/null; fi; " +
                    "rm -rf ${BrowserPaths.q(stage)}; echo __SWAP_FAILED__; exit 0; fi; ")
                append("rm -rf ${BrowserPaths.q(old)} 2>/dev/null; ")
                if (!targetUid.isNullOrBlank()) {
                    append("chown -R $targetUid:$targetUid ${BrowserPaths.q(targetDir)} 2>/dev/null || true; ")
                }
                append("chmod -R u+rwX ${BrowserPaths.q(targetDir)} 2>/dev/null || true; ")
                append("command -v restorecon >/dev/null 2>&1 && " +
                    "restorecon -RF ${BrowserPaths.q(targetDir)} 2>/dev/null || true; ")
                append("echo __INSTALLED__")
            }
            val install = RootHelper.exec(script)
            if (!install.stdout.contains("__INSTALLED__")) {
                val reason = when {
                    install.stdout.contains("__STAGE_INVALID__") ->
                        "Chromium did not create a readable LevelDB; target preserved."
                    else ->
                        "Could not install the extension database; target preserved."
                }
                return ImportResult(
                    targetId, targetName, 0, source,
                    warning = reason
                )
            }
            return ImportResult(
                targetId = targetId,
                targetName = targetName,
                valuesImported = imported,
                source = source,
                warning = warning ?: if (existingPreserved > 0) {
                    "imported $imported new setting(s); preserved $existingPreserved " +
                        "existing target setting(s)"
                } else {
                    null
                },
                existingPreserved = existingPreserved
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ImportResult(
                targetId, targetName, 0, source,
                warning = "Extension data conversion failed: ${e.message}"
            )
        } finally {
            localDir.deleteRecursively()
        }
    }

    /**
     * Chromium's ValueStore writes each storage key as the LevelDB key and the
     * JSON serializer output as the value (see leveldb_value_store.cc).
     */
    private fun jsonString(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        is JSONObject, is JSONArray -> value.toString()
        is Map<*, *> -> JSONObject(value as Map<*, *>).toString()
        is List<*> -> JSONArray(value as List<*>).toString()
        else -> JSONObject.quote(value.toString())
    }

    private data class HttpTextResult(val code: Int, val body: String)

    private fun httpTextResult(url: String): HttpTextResult? {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 25_000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (stream == null) {
                ""
            } else {
                stream.use { input -> readLimitedText(input, 2 * 1024 * 1024) }
                    ?: return null
            }
            HttpTextResult(code, body)
        } catch (_: Exception) {
            null
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    private fun readLimitedText(input: InputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun open(url: String): HttpURLConnection? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 25_000
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "*/*")
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            if (conn.responseCode !in 200..399) {
                conn.disconnect()
                null
            } else conn
        } catch (_: Exception) {
            null
        }
    }

    private fun unescape(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}

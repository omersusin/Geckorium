package com.omersusin.geckorium.updater

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object UpdaterConstants {
    const val REPOSITORY_OWNER = "omersusin"
    const val REPOSITORY_NAME = "Geckorium"
    const val PACKAGE_NAME = "com.omersusin.geckorium"
    const val RELEASES_API = "https://api.github.com/repos/omersusin/Geckorium/releases"
    const val STABLE_API_URL = "$RELEASES_API/latest"
    const val NIGHTLY_API_URL = "$RELEASES_API/tags/nightly"
    const val NIGHTLY_TAG = "nightly"
    const val STABLE_TAG_PREFIX = "stable-"
    const val CHECKSUM_ASSET = "SHA256SUMS.txt"
    const val BASE_VERSION_CODE = 26_000_000
    const val BACKGROUND_INTERVAL_MS = 12L * 60L * 60L * 1000L
    const val CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    const val MAX_API_BYTES = 512L * 1024L
    const val MAX_APK_BYTES = 200L * 1024L * 1024L
    const val MAX_RELEASE_NOTES_CHARS = 1600
    const val MAX_TITLE_CHARS = 120
    const val USER_AGENT_PREFIX = "Geckorium/"

    fun assetName(versionCode: Int, abi: String = "universal"): String =
        "Geckorium-v$versionCode-$abi.apk"

    fun apiUrl(channel: UpdateChannel): String = when (channel) {
        UpdateChannel.STABLE -> STABLE_API_URL
        UpdateChannel.NIGHTLY -> NIGHTLY_API_URL
    }

    fun releasesPage(channel: UpdateChannel): String = when (channel) {
        UpdateChannel.STABLE -> "https://github.com/omersusin/Geckorium/releases"
        UpdateChannel.NIGHTLY -> "https://github.com/omersusin/Geckorium/releases/tag/nightly"
    }
}

enum class UpdateChannel(val key: String) {
    STABLE("stable"),
    NIGHTLY("nightly");

    companion object {
        fun fromKey(raw: String?): UpdateChannel =
            entries.firstOrNull { it.key == raw?.trim()?.lowercase(Locale.US) } ?: STABLE
    }
}

data class UpdateAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val digestSha256: String,
    val abi: String,
    val versionCode: Int
)

data class UpdateRelease(
    val channel: UpdateChannel,
    val tag: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val publishedAt: String,
    val versionCode: Int,
    val asset: UpdateAsset,
    val checksumUrl: String,
    val checksumDigestSha256: String?
)

sealed class ReleaseParse {
    data class Success(val release: UpdateRelease) : ReleaseParse()
    data class NoCompatibleRelease(val reason: String) : ReleaseParse()
    data class Invalid(val reason: String) : ReleaseParse()
}

object AbiSelector {
    val PREFERRED_ABI_ORDER = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    val SUPPORTED_ASSET_ABIS = PREFERRED_ABI_ORDER + "universal"

    fun select(assets: List<UpdateAsset>, supportedAbis: List<String>): UpdateAsset? {
        val normalized = supportedAbis
            .map { it.trim().lowercase(Locale.US) }
            .filter { it in PREFERRED_ABI_ORDER }
        for (abi in normalized) {
            assets.firstOrNull { it.abi == abi }?.let { return it }
        }
        return assets.firstOrNull { it.abi == "universal" }
    }
}

object UpdaterReleaseParser {
    private val ASSET_PATTERN = Regex("""^Geckorium-v(\d+)-([a-z0-9_-]+)\.apk$""")

    fun parse(channel: UpdateChannel, json: String, supportedAbis: List<String>): ReleaseParse {
        return try {
            val root = JSONObject(json)
            val draft = root.optBoolean("draft", false)
            val prerelease = root.optBoolean("prerelease", false)
            val tag = root.optString("tag_name", "").trim()
            if (draft) return ReleaseParse.NoCompatibleRelease("draft")
            when (channel) {
                UpdateChannel.STABLE -> {
                    if (prerelease) return ReleaseParse.NoCompatibleRelease("prerelease")
                    if (tag.isBlank()) return ReleaseParse.Invalid("missing-tag")
                }
                UpdateChannel.NIGHTLY -> {
                    if (!prerelease || tag != UpdaterConstants.NIGHTLY_TAG) {
                        return ReleaseParse.NoCompatibleRelease("not-nightly")
                    }
                }
            }

            val rawAssets = root.optJSONArray("assets") ?: JSONArray()
            val assets = mutableListOf<RawAsset>()
            for (i in 0 until rawAssets.length()) {
                val item = rawAssets.optJSONObject(i) ?: continue
                val name = item.optString("name", "").trim()
                if (name.isBlank()) continue
                val url = item.optString("browser_download_url", "").trim()
                val size = item.optLong("size", 0L)
                val digest = item.optString("digest", "").trim()
                if (!isTrustedDownloadUrl(url, tag, name)) continue
                assets += RawAsset(name, url, size, digest)
            }

            val checksumAsset = assets.firstOrNull { it.name == UpdaterConstants.CHECKSUM_ASSET }
                ?: return ReleaseParse.Invalid("missing-checksum")
            if (checksumAsset.size <= 0 || checksumAsset.size > UpdaterConstants.MAX_API_BYTES) {
                return ReleaseParse.Invalid("bad-checksum-size")
            }

            val candidates = mutableListOf<UpdateAsset>()
            for (asset in assets) {
                val match = ASSET_PATTERN.matchEntire(asset.name) ?: continue
                val code = match.groupValues[1].toIntOrNull() ?: continue
                val abi = match.groupValues[2]
                if (code <= 0 || abi !in AbiSelector.SUPPORTED_ASSET_ABIS) continue
                if (asset.size <= 0 || asset.size > UpdaterConstants.MAX_APK_BYTES) continue
                val digest = normalizeDigest(asset.digest) ?: continue
                candidates += UpdateAsset(
                    name = asset.name,
                    downloadUrl = asset.url,
                    sizeBytes = asset.size,
                    digestSha256 = digest,
                    abi = abi,
                    versionCode = code
                )
            }
            if (candidates.isEmpty()) {
                return ReleaseParse.NoCompatibleRelease("no-geckorium-asset")
            }
            val distinctCodes = candidates.map { it.versionCode }.distinct()
            if (distinctCodes.size != 1) return ReleaseParse.Invalid("mixed-version-codes")
            val versionCode = distinctCodes.first()
            val selected = AbiSelector.select(candidates, supportedAbis)
                ?: return ReleaseParse.NoCompatibleRelease("no-compatible-abi")

            val title = ReleaseNotes.sanitizeTitle(
                root.optString("name", "").ifBlank { tag }.ifBlank { "Geckorium" }
            )
            val notes = ReleaseNotes.sanitize(root.optString("body", ""))
            val htmlUrl = safeReleaseHtmlUrl(root.optString("html_url", ""), channel)
            val checksumDigest = normalizeDigest(checksumAsset.digest)
            val publishedAt = root.optString("published_at", "").trim()

            ReleaseParse.Success(
                UpdateRelease(
                    channel = channel,
                    tag = tag,
                    title = title,
                    notes = notes,
                    htmlUrl = htmlUrl,
                    publishedAt = publishedAt,
                    versionCode = versionCode,
                    asset = selected,
                    checksumUrl = checksumAsset.url,
                    checksumDigestSha256 = checksumDigest
                )
            )
        } catch (_: Exception) {
            ReleaseParse.Invalid("malformed-json")
        }
    }

    private data class RawAsset(
        val name: String,
        val url: String,
        val size: Long,
        val digest: String
    )

    private fun isTrustedDownloadUrl(url: String, tag: String, assetName: String): Boolean {
        if (!url.startsWith("https://github.com/")) return false
        if (url.contains('?') || url.contains('#') || url.contains(' ')) return false
        val expectedPrefix = "https://github.com/omersusin/Geckorium/releases/download/"
        if (!url.startsWith(expectedPrefix)) return false
        return try {
            val uri = URI(url)
            uri.scheme == "https" &&
                uri.host == "github.com" &&
                uri.userInfo == null &&
                uri.port == -1 &&
                uri.path == "/omersusin/Geckorium/releases/download/$tag/$assetName"
        } catch (_: Exception) {
            false
        }
    }

    private fun safeReleaseHtmlUrl(raw: String, channel: UpdateChannel): String {
        val candidate = raw.trim()
        val prefix = "https://github.com/omersusin/Geckorium/releases"
        return if (candidate.startsWith(prefix) && !candidate.contains(' ') && !candidate.contains('\\')) {
            candidate
        } else {
            UpdaterConstants.releasesPage(channel)
        }
    }

    fun normalizeDigest(raw: String?): String? {
        val value = raw?.trim()?.lowercase(Locale.US) ?: return null
        if (value.isEmpty()) return null
        val hex = if (value.startsWith("sha256:")) value.removePrefix("sha256:") else value
        return hex.takeIf { Regex("""^[0-9a-f]{64}$""").matches(it) }
    }
}

object ReleaseNotes {
    fun sanitize(raw: String): String {
        val cleaned = buildString {
            var index = 0
            while (index < raw.length) {
                val ch = raw[index]
                when (ch) {
                    '\r' -> {
                        append('\n')
                        if (index + 1 < raw.length && raw[index + 1] == '\n') index += 1
                    }
                    '\n' -> append('\n')
                    '\t' -> append(' ')
                    else -> {
                        if (ch.code >= 0x20 && ch.code != 0x7f) append(ch)
                    }
                }
                index += 1
            }
        }.trim()
        if (cleaned.length <= UpdaterConstants.MAX_RELEASE_NOTES_CHARS) return cleaned
        return cleaned.take(UpdaterConstants.MAX_RELEASE_NOTES_CHARS).trimEnd() + "..."
    }

    fun sanitizeTitle(raw: String): String {
        val cleaned = buildString {
            for (ch in raw) {
                if (ch == '\n' || ch == '\r' || ch == '\t') append(' ')
                else if (ch.code >= 0x20 && ch.code != 0x7f) append(ch)
            }
        }.trim().replace(Regex("""\s+"""), " ")
        return if (cleaned.length <= UpdaterConstants.MAX_TITLE_CHARS) {
            cleaned
        } else {
            cleaned.take(UpdaterConstants.MAX_TITLE_CHARS).trimEnd() + "..."
        }
    }
}

enum class VersionDecision { UPDATE_AVAILABLE, ALREADY_INSTALLED, DOWNGRADE_BLOCKED }

object VersionPolicy {
    fun decide(installedVersionCode: Int, candidateVersionCode: Int): VersionDecision = when {
        candidateVersionCode > installedVersionCode -> VersionDecision.UPDATE_AVAILABLE
        candidateVersionCode == installedVersionCode -> VersionDecision.ALREADY_INSTALLED
        else -> VersionDecision.DOWNGRADE_BLOCKED
    }
}

data class HttpReply(
    val code: Int,
    val headers: Map<String, String>,
    val body: String
)

interface HttpTransport {
    fun get(url: String, headers: Map<String, String>): HttpReply
}

data class CachedHttpResponse(
    val etag: String,
    val body: String,
    val fetchedAtMillis: Long
)

interface UpdaterCacheStore {
    fun read(channel: UpdateChannel): CachedHttpResponse?
    fun write(channel: UpdateChannel, value: CachedHttpResponse)
    fun clear(channel: UpdateChannel)
}

object CachePolicy {
    fun isFresh(
        cached: CachedHttpResponse,
        nowMillis: Long,
        ttlMillis: Long = UpdaterConstants.CACHE_TTL_MS
    ): Boolean = nowMillis >= cached.fetchedAtMillis &&
        nowMillis - cached.fetchedAtMillis < ttlMillis
}

enum class CheckMode { MANUAL, BACKGROUND }

sealed class CheckOutcome {
    data class UpdateAvailable(val release: UpdateRelease) : CheckOutcome()
    data class UpToDate(
        val channel: UpdateChannel,
        val installedVersionCode: Int,
        val latestVersionCode: Int,
        val installedIsNewer: Boolean
    ) : CheckOutcome()
    data class NoRelease(val channel: UpdateChannel) : CheckOutcome()
    data class NoCompatibleRelease(val channel: UpdateChannel) : CheckOutcome()
    data class RateLimited(val retryAtMillis: Long?) : CheckOutcome()
    data class InvalidRelease(val reason: String) : CheckOutcome()
    data class HttpError(val code: Int) : CheckOutcome()
    data object Offline : CheckOutcome()
}

object RateLimitParser {
    fun parseRetryAt(headers: Map<String, String>, nowMillis: Long): Long? {
        val retryAfter = header(headers, "retry-after")
        if (!retryAfter.isNullOrBlank()) {
            val trimmed = retryAfter.trim()
            val seconds = trimmed.toLongOrNull()
            if (seconds != null) {
                if (seconds <= 0L) return nowMillis
                val clamped = seconds.coerceAtMost(7L * 24L * 60L * 60L)
                return nowMillis + clamped * 1000L
            }
            val parsedDate = runCatching {
                ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
            if (parsedDate != null) return parsedDate
        }
        val reset = header(headers, "x-ratelimit-reset")?.trim()?.toLongOrNull()
        if (reset != null && reset > 0L) return reset * 1000L
        return null
    }

    private fun header(headers: Map<String, String>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

class UpdaterClient(
    private val transport: HttpTransport,
    private val cache: UpdaterCacheStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun check(
        channel: UpdateChannel,
        installedVersionCode: Int,
        supportedAbis: List<String>,
        mode: CheckMode = CheckMode.MANUAL
    ): CheckOutcome {
        val now = clock()
        val cached = cache.read(channel)
        if (mode == CheckMode.BACKGROUND && cached != null && CachePolicy.isFresh(cached, now)) {
            return evaluateBody(channel, cached.body, installedVersionCode, supportedAbis)
        }
        val headers = linkedMapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28"
        )
        if (cached != null && cached.etag.isNotBlank()) {
            headers["If-None-Match"] = cached.etag
        }
        val reply = try {
            transport.get(UpdaterConstants.apiUrl(channel), headers)
        } catch (_: Exception) {
            return CheckOutcome.Offline
        }
        return when (reply.code) {
            200 -> {
                if (reply.body.isNotBlank()) {
                    cache.write(channel, CachedHttpResponse(reply.headers.etag(), reply.body, now))
                }
                evaluateBody(channel, reply.body, installedVersionCode, supportedAbis)
            }
            304 -> {
                if (cached == null) {
                    CheckOutcome.InvalidRelease("not-modified-without-cache")
                } else {
                    cache.write(channel, cached.copy(fetchedAtMillis = now))
                    evaluateBody(channel, cached.body, installedVersionCode, supportedAbis)
                }
            }
            403, 429 -> CheckOutcome.RateLimited(RateLimitParser.parseRetryAt(reply.headers, now))
            404 -> CheckOutcome.NoRelease(channel)
            else -> CheckOutcome.HttpError(reply.code)
        }
    }

    private fun evaluateBody(
        channel: UpdateChannel,
        body: String,
        installedVersionCode: Int,
        supportedAbis: List<String>
    ): CheckOutcome {
        return when (val parsed = UpdaterReleaseParser.parse(channel, body, supportedAbis)) {
            is ReleaseParse.Invalid -> CheckOutcome.InvalidRelease(parsed.reason)
            is ReleaseParse.NoCompatibleRelease -> CheckOutcome.NoCompatibleRelease(channel)
            is ReleaseParse.Success -> {
                val release = parsed.release
                when (VersionPolicy.decide(installedVersionCode, release.versionCode)) {
                    VersionDecision.UPDATE_AVAILABLE -> CheckOutcome.UpdateAvailable(release)
                    VersionDecision.ALREADY_INSTALLED -> CheckOutcome.UpToDate(
                        channel = channel,
                        installedVersionCode = installedVersionCode,
                        latestVersionCode = release.versionCode,
                        installedIsNewer = false
                    )
                    VersionDecision.DOWNGRADE_BLOCKED -> CheckOutcome.UpToDate(
                        channel = channel,
                        installedVersionCode = installedVersionCode,
                        latestVersionCode = release.versionCode,
                        installedIsNewer = true
                    )
                }
            }
        }
    }

    private fun Map<String, String>.etag(): String =
        entries.firstOrNull { it.key.equals("etag", ignoreCase = true) }?.value?.trim().orEmpty()
}

object Sha256Utils {
    private const val HEX = "0123456789abcdef"

    fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            out.append(HEX[v ushr 4])
            out.append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    fun digestHex(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun fileHex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return hex(digest.digest())
    }
}

sealed class ChecksumResult {
    data object Valid : ChecksumResult()
    data object MissingSumsEntry : ChecksumResult()
    data object MissingApiDigest : ChecksumResult()
    data object Mismatch : ChecksumResult()
}

object ChecksumPolicy {
    private val SUM_LINE = Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""")

    fun parseSums(text: String, assetName: String): String? {
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd('\r').trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = SUM_LINE.matchEntire(line) ?: continue
            if (match.groupValues[2] == assetName) {
                return match.groupValues[1].lowercase(Locale.US)
            }
        }
        return null
    }

    fun verify(
        computedHex: String,
        sumsText: String,
        assetName: String,
        apiDigest: String?
    ): ChecksumResult {
        val computed = UpdaterReleaseParser.normalizeDigest(computedHex)
            ?: return ChecksumResult.Mismatch
        val api = UpdaterReleaseParser.normalizeDigest(apiDigest)
            ?: return ChecksumResult.MissingApiDigest
        val listed = parseSums(sumsText, assetName)
            ?: return ChecksumResult.MissingSumsEntry
        return if (api == computed && listed == computed) {
            ChecksumResult.Valid
        } else {
            ChecksumResult.Mismatch
        }
    }
}

data class ApkInfoData(
    val packageName: String,
    val versionCode: Int,
    val signerDigests: Set<String>,
    val signerHistoryDigests: Set<String>
)

enum class ApkVerifyFailure {
    INVALID_APK,
    PACKAGE_MISMATCH,
    VERSION_MISMATCH,
    NOT_NEWER,
    SIGNATURE_MISMATCH
}

sealed class ApkVerifyResult {
    data object Valid : ApkVerifyResult()
    data class Rejected(val failure: ApkVerifyFailure) : ApkVerifyResult()
}

object SignerPolicy {
    /**
     * Accepts the installed signing identity, or a forward certificate rotation
     * whose candidate signing history proves lineage back to every currently
     * trusted signer. Old rotated-out keys are rejected. Android's installer
     * still verifies the proof-of-rotation lineage when the session commits.
     */
    fun isTrustedUpdate(
        installedCurrent: Set<String>,
        installedHistory: Set<String>,
        candidateCurrent: Set<String>,
        candidateHistory: Set<String>
    ): Boolean {
        if (installedCurrent.isEmpty() || candidateCurrent.isEmpty()) return false
        if (installedCurrent == candidateCurrent) return true
        if (installedCurrent.size != 1 || candidateCurrent.size != 1) return false
        val installedKey = installedCurrent.first()
        val candidateKey = candidateCurrent.first()
        if (installedKey == candidateKey) return true
        if (installedHistory.isNotEmpty() && installedKey !in installedHistory) return false
        return installedKey in candidateHistory
    }
}

object ApkVerifyPolicy {
    fun verify(
        expectedPackage: String,
        installedVersionCode: Int,
        assetVersionCode: Int,
        installedCurrentSigners: Set<String>,
        installedSignerHistory: Set<String>,
        apk: ApkInfoData?
    ): ApkVerifyResult {
        if (apk == null) return ApkVerifyResult.Rejected(ApkVerifyFailure.INVALID_APK)
        if (apk.packageName != expectedPackage) {
            return ApkVerifyResult.Rejected(ApkVerifyFailure.PACKAGE_MISMATCH)
        }
        if (apk.versionCode != assetVersionCode) {
            return ApkVerifyResult.Rejected(ApkVerifyFailure.VERSION_MISMATCH)
        }
        if (apk.versionCode <= installedVersionCode) {
            return ApkVerifyResult.Rejected(ApkVerifyFailure.NOT_NEWER)
        }
        if (!SignerPolicy.isTrustedUpdate(
                installedCurrent = installedCurrentSigners,
                installedHistory = installedSignerHistory,
                candidateCurrent = apk.signerDigests,
                candidateHistory = apk.signerHistoryDigests
            )
        ) {
            return ApkVerifyResult.Rejected(ApkVerifyFailure.SIGNATURE_MISMATCH)
        }
        return ApkVerifyResult.Valid
    }
}

object PendingState {
    const val STARTED = "started"
    const val WAITING_USER = "waiting_user"
    const val SUCCESS = "success"
    const val FAILED = "failed"
}

data class PendingUpdateInfo(
    val versionCode: Int,
    val channel: UpdateChannel,
    val sessionId: Int,
    val apkPath: String,
    val sha256: String,
    val state: String
)

sealed class PendingRecovery {
    data object None : PendingRecovery()
    data class Installed(val versionCode: Int, val channel: UpdateChannel) : PendingRecovery()
    data class RestartRequired(val versionCode: Int, val channel: UpdateChannel) : PendingRecovery()
    data class ActiveSession(
        val versionCode: Int,
        val channel: UpdateChannel,
        val sessionId: Int
    ) : PendingRecovery()
    data class ReadyToInstall(
        val versionCode: Int,
        val channel: UpdateChannel,
        val apkPath: String,
        val sha256: String
    ) : PendingRecovery()
    data class Failed(
        val versionCode: Int,
        val channel: UpdateChannel,
        val resultKind: InstallResultKind
    ) : PendingRecovery()
    data class Interrupted(val versionCode: Int, val channel: UpdateChannel) : PendingRecovery()
}

object PendingUpdatePolicy {
    fun reconcile(
        currentVersionCode: Int,
        pending: PendingUpdateInfo?,
        sessionActive: Boolean,
        apkExists: Boolean,
        lastResultKind: InstallResultKind? = null
    ): PendingRecovery {
        if (pending == null || pending.versionCode <= 0) return PendingRecovery.None
        if (currentVersionCode >= pending.versionCode) {
            return PendingRecovery.Installed(pending.versionCode, pending.channel)
        }
        if (pending.state == PendingState.FAILED) {
            return PendingRecovery.Failed(
                pending.versionCode,
                pending.channel,
                lastResultKind ?: InstallResultKind.FAILED
            )
        }
        if (pending.state == PendingState.SUCCESS) {
            return PendingRecovery.RestartRequired(pending.versionCode, pending.channel)
        }
        if (sessionActive) {
            return PendingRecovery.ActiveSession(
                pending.versionCode,
                pending.channel,
                pending.sessionId
            )
        }
        if (apkExists && pending.apkPath.isNotBlank() && pending.sha256.isNotBlank()) {
            return PendingRecovery.ReadyToInstall(
                pending.versionCode,
                pending.channel,
                pending.apkPath,
                pending.sha256
            )
        }
        return PendingRecovery.Interrupted(pending.versionCode, pending.channel)
    }
}

enum class InstallResultKind {
    PENDING_USER_ACTION,
    SUCCESS,
    ABORTED,
    BLOCKED,
    CONFLICT,
    STORAGE,
    INCOMPATIBLE,
    INVALID,
    TIMEOUT,
    DEVELOPER_VERIFICATION,
    FAILED
}

object InstallStatus {
    const val PENDING_USER_ACTION = -1
    const val SUCCESS = 0
    const val FAILURE = 1
    const val FAILURE_BLOCKED = 2
    const val FAILURE_ABORTED = 3
    const val FAILURE_INVALID = 4
    const val FAILURE_CONFLICT = 5
    const val FAILURE_STORAGE = 6
    const val FAILURE_INCOMPATIBLE = 7
    const val FAILURE_TIMEOUT = 8
}

object InstallResultPolicy {
    fun classify(status: Int, developerVerificationFailure: Boolean): InstallResultKind {
        if (developerVerificationFailure &&
            status != InstallStatus.SUCCESS &&
            status != InstallStatus.PENDING_USER_ACTION
        ) {
            return InstallResultKind.DEVELOPER_VERIFICATION
        }
        return when (status) {
            InstallStatus.PENDING_USER_ACTION -> InstallResultKind.PENDING_USER_ACTION
            InstallStatus.SUCCESS -> InstallResultKind.SUCCESS
            InstallStatus.FAILURE_ABORTED -> InstallResultKind.ABORTED
            InstallStatus.FAILURE_BLOCKED -> InstallResultKind.BLOCKED
            InstallStatus.FAILURE_CONFLICT -> InstallResultKind.CONFLICT
            InstallStatus.FAILURE_STORAGE -> InstallResultKind.STORAGE
            InstallStatus.FAILURE_INCOMPATIBLE -> InstallResultKind.INCOMPATIBLE
            InstallStatus.FAILURE_INVALID -> InstallResultKind.INVALID
            InstallStatus.FAILURE_TIMEOUT -> InstallResultKind.TIMEOUT
            else -> InstallResultKind.FAILED
        }
    }
}

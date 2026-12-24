package com.omersusin.geckorium.updater

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal sealed class DownloadVerifyResult {
    data class Ready(
        val apkFile: File,
        val sha256: String,
        val versionCode: Int,
        val channel: UpdateChannel
    ) : DownloadVerifyResult()

    data class Failed(val reason: DownloadFailure) : DownloadVerifyResult()
}

internal enum class DownloadFailure {
    NETWORK,
    CANCELLED,
    TOO_LARGE,
    STORAGE,
    CHECKSUM_UNAVAILABLE,
    CHECKSUM_MISMATCH,
    INVALID_APK,
    PACKAGE_MISMATCH,
    VERSION_MISMATCH,
    SIGNATURE_MISMATCH
}

internal class UpdaterEngine(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = UpdaterPrefs(appContext)
    private val cache = SharedPrefsUpdaterCache(appContext)

    fun installed(): ApkInspector.InstalledApp = ApkInspector.installed(appContext)

    fun selectedChannel(): UpdateChannel = prefs.channel

    fun check(channel: UpdateChannel, mode: CheckMode = CheckMode.MANUAL): CheckOutcome {
        val installed = installed()
        val transport = HttpUrlConnectionTransport(
            "${UpdaterConstants.USER_AGENT_PREFIX}${installed.versionName}"
        )
        val client = UpdaterClient(transport, cache)
        val outcome = client.check(
            channel = channel,
            installedVersionCode = installed.versionCode,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            mode = mode
        )
        prefs.lastCheckAtMillis = System.currentTimeMillis()
        prefs.saveLastOutcome(channel, outcome)
        return outcome
    }

    suspend fun downloadAndVerify(
        release: UpdateRelease,
        onProgress: (bytes: Long, totalBytes: Long) -> Unit,
        shouldContinue: () -> Boolean,
        onVerifying: () -> Unit
    ): DownloadVerifyResult {
        val prepared = withContext(Dispatchers.IO) {
            prepareDownload(release, onProgress, shouldContinue)
        }
        if (prepared is PreparedDownload.Failed) {
            return DownloadVerifyResult.Failed(prepared.reason)
        }
        onVerifying()
        return withContext(Dispatchers.IO) {
            verifyDownloaded(release, prepared as PreparedDownload.Downloaded)
        }
    }

    private sealed class PreparedDownload {
        data class Downloaded(
            val partFile: File,
            val finalFile: File,
            val sumsText: String,
            val computedSha256: String
        ) : PreparedDownload()

        data class Failed(val reason: DownloadFailure) : PreparedDownload()
    }

    private fun prepareDownload(
        release: UpdateRelease,
        onProgress: (bytes: Long, totalBytes: Long) -> Unit,
        shouldContinue: () -> Boolean
    ): PreparedDownload {
        if (release.asset.sizeBytes <= 0L ||
            release.asset.sizeBytes > UpdaterConstants.MAX_APK_BYTES
        ) {
            return PreparedDownload.Failed(DownloadFailure.TOO_LARGE)
        }
        val userAgent = "${UpdaterConstants.USER_AGENT_PREFIX}${runCatching { installed().versionName }.getOrDefault("unknown")}"
        val apiTransport = HttpUrlConnectionTransport(userAgent)
        val sumsReply = try {
            apiTransport.get(release.checksumUrl, mapOf("Accept" to "text/plain"))
        } catch (_: Exception) {
            return PreparedDownload.Failed(DownloadFailure.NETWORK)
        }
        if (sumsReply.code != 200 || sumsReply.body.isBlank()) {
            return PreparedDownload.Failed(DownloadFailure.CHECKSUM_UNAVAILABLE)
        }
        release.checksumDigestSha256?.let { expectedChecksumDigest ->
            val actualChecksumDigest = Sha256Utils.digestHex(
                sumsReply.body.toByteArray(Charsets.UTF_8)
            )
            if (!actualChecksumDigest.equals(expectedChecksumDigest, ignoreCase = true)) {
                return PreparedDownload.Failed(DownloadFailure.CHECKSUM_MISMATCH)
            }
        }
        val sumsText = sumsReply.body
        if (ChecksumPolicy.parseSums(sumsText, release.asset.name) == null) {
            return PreparedDownload.Failed(DownloadFailure.CHECKSUM_UNAVAILABLE)
        }

        val dir = File(appContext.cacheDir, "updater")
        if (!dir.exists() && !dir.mkdirs()) {
            return PreparedDownload.Failed(DownloadFailure.STORAGE)
        }
        val finalFile = File(dir, "update-${release.versionCode}.apk")
        val partFile = File(dir, "update-${release.versionCode}.apk.part")
        if (finalFile.exists()) finalFile.delete()
        if (partFile.exists()) partFile.delete()

        val downloader = UpdaterDownloader(userAgent)
        try {
            downloader.download(
                url = release.asset.downloadUrl,
                destination = partFile,
                maxBytes = UpdaterConstants.MAX_APK_BYTES,
                onProgress = onProgress,
                shouldContinue = shouldContinue
            )
        } catch (_: DownloadCancelledException) {
            partFile.delete()
            return PreparedDownload.Failed(DownloadFailure.CANCELLED)
        } catch (_: FileNotFoundException) {
            partFile.delete()
            return PreparedDownload.Failed(DownloadFailure.STORAGE)
        } catch (e: IOException) {
            partFile.delete()
            val reason = when (e.message) {
                "too-large" -> DownloadFailure.TOO_LARGE
                "storage" -> DownloadFailure.STORAGE
                else -> DownloadFailure.NETWORK
            }
            return PreparedDownload.Failed(reason)
        } catch (_: Exception) {
            partFile.delete()
            return PreparedDownload.Failed(DownloadFailure.NETWORK)
        }

        if (!partFile.isFile || partFile.length() != release.asset.sizeBytes) {
            partFile.delete()
            return PreparedDownload.Failed(DownloadFailure.NETWORK)
        }
        val computed = try {
            Sha256Utils.fileHex(partFile)
        } catch (_: Exception) {
            partFile.delete()
            return PreparedDownload.Failed(DownloadFailure.STORAGE)
        }
        return PreparedDownload.Downloaded(partFile, finalFile, sumsText, computed)
    }

    private fun verifyDownloaded(
        release: UpdateRelease,
        prepared: PreparedDownload.Downloaded
    ): DownloadVerifyResult {
        val partFile = prepared.partFile
        val finalFile = prepared.finalFile
        when (ChecksumPolicy.verify(
            computedHex = prepared.computedSha256,
            sumsText = prepared.sumsText,
            assetName = release.asset.name,
            apiDigest = release.asset.digestSha256
        )) {
            ChecksumResult.Valid -> Unit
            ChecksumResult.Mismatch -> {
                partFile.delete()
                return DownloadVerifyResult.Failed(DownloadFailure.CHECKSUM_MISMATCH)
            }
            ChecksumResult.MissingApiDigest,
            ChecksumResult.MissingSumsEntry -> {
                partFile.delete()
                return DownloadVerifyResult.Failed(DownloadFailure.CHECKSUM_UNAVAILABLE)
            }
        }

        val installed = try {
            installed()
        } catch (_: Exception) {
            partFile.delete()
            return DownloadVerifyResult.Failed(DownloadFailure.INVALID_APK)
        }
        val archive = ApkInspector.archive(appContext, partFile)
        when (val verified = ApkVerifyPolicy.verify(
            expectedPackage = appContext.packageName,
            installedVersionCode = installed.versionCode,
            assetVersionCode = release.versionCode,
            installedCurrentSigners = installed.signerDigests,
            installedSignerHistory = installed.signerHistory,
            apk = archive
        )) {
            ApkVerifyResult.Valid -> Unit
            is ApkVerifyResult.Rejected -> {
                partFile.delete()
                val reason = when (verified.failure) {
                    ApkVerifyFailure.INVALID_APK -> DownloadFailure.INVALID_APK
                    ApkVerifyFailure.PACKAGE_MISMATCH -> DownloadFailure.PACKAGE_MISMATCH
                    ApkVerifyFailure.VERSION_MISMATCH,
                    ApkVerifyFailure.NOT_NEWER -> DownloadFailure.VERSION_MISMATCH
                    ApkVerifyFailure.SIGNATURE_MISMATCH -> DownloadFailure.SIGNATURE_MISMATCH
                }
                return DownloadVerifyResult.Failed(reason)
            }
        }

        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) {
            partFile.delete()
            return DownloadVerifyResult.Failed(DownloadFailure.STORAGE)
        }
        return DownloadVerifyResult.Ready(
            apkFile = finalFile,
            sha256 = prepared.computedSha256,
            versionCode = release.versionCode,
            channel = release.channel
        )
    }

    fun install(
        channel: UpdateChannel,
        versionCode: Int,
        apkFile: File,
        sha256: String
    ): InstallOutcome = UpdaterInstaller(appContext).install(channel, versionCode, apkFile, sha256)

    fun sessionActive(sessionId: Int): Boolean {
        if (sessionId < 0) return false
        return runCatching {
            appContext.packageManager.packageInstaller.getSessionInfo(sessionId) != null
        }.getOrDefault(false)
    }

    fun canRequestPackageInstalls(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()
}

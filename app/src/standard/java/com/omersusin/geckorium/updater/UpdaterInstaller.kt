package com.omersusin.geckorium.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileInputStream

internal sealed class InstallOutcome {
    data class Started(val sessionId: Int) : InstallOutcome()
    data object NeedsUnknownSources : InstallOutcome()
    data class Failed(val reason: InstallStartFailure) : InstallOutcome()
}

internal enum class InstallStartFailure {
    FILE_MISSING,
    HASH_MISMATCH,
    PERMISSION,
    SESSION,
    IO,
    COMMIT
}

internal class UpdaterInstaller(private val context: Context) {
    private val appContext = context.applicationContext

    fun install(
        channel: UpdateChannel,
        versionCode: Int,
        apkFile: File,
        sha256: String
    ): InstallOutcome {
        if (!apkFile.isFile) return InstallOutcome.Failed(InstallStartFailure.FILE_MISSING)
        val canonical = runCatching { apkFile.canonicalFile }.getOrNull()
            ?: return InstallOutcome.Failed(InstallStartFailure.FILE_MISSING)
        val cacheRoot = runCatching {
            File(appContext.cacheDir, "updater").canonicalFile
        }.getOrNull() ?: return InstallOutcome.Failed(InstallStartFailure.IO)
        if (!canonical.path.startsWith(cacheRoot.path + File.separator)) {
            return InstallOutcome.Failed(InstallStartFailure.FILE_MISSING)
        }
        val actualSha = runCatching { Sha256Utils.fileHex(canonical) }.getOrNull()
            ?: return InstallOutcome.Failed(InstallStartFailure.IO)
        if (!actualSha.equals(sha256, ignoreCase = true)) {
            return InstallOutcome.Failed(InstallStartFailure.HASH_MISMATCH)
        }
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            return InstallOutcome.NeedsUnknownSources
        }

        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setAppPackageName(appContext.packageName)
            setSize(canonical.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = try {
            installer.createSession(params)
        } catch (_: Exception) {
            return InstallOutcome.Failed(InstallStartFailure.PERMISSION)
        }

        val prefs = UpdaterPrefs(appContext)
        prefs.savePending(
            PendingUpdateInfo(
                versionCode = versionCode,
                channel = channel,
                sessionId = sessionId,
                apkPath = canonical.absolutePath,
                sha256 = actualSha.lowercase(),
                state = PendingState.STARTED
            )
        )

        var committed = false
        try {
            val pendingIntent = buildResultPendingIntent(sessionId)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, canonical.length()).use { output ->
                    FileInputStream(canonical).use { input ->
                        input.copyTo(output, 64 * 1024)
                    }
                    session.fsync(output)
                }
                session.commit(pendingIntent.intentSender)
                committed = true
            }
            return InstallOutcome.Started(sessionId)
        } catch (_: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            prefs.recordInstallResult(PendingState.FAILED, InstallResultKind.FAILED)
            return InstallOutcome.Failed(
                if (committed) InstallStartFailure.COMMIT else InstallStartFailure.IO
            )
        }
    }

    private fun buildResultPendingIntent(sessionId: Int): PendingIntent {
        val resultIntent = Intent(appContext, InstallResultReceiver::class.java).apply {
            action = InstallResultReceiver.ACTION_INSTALL_RESULT
            data = Uri.Builder()
                .scheme("geckorium")
                .authority("updater")
                .appendPath("install")
                .appendPath(sessionId.toString())
                .build()
            putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
        }
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        return PendingIntent.getBroadcast(appContext, sessionId, resultIntent, flags)
    }
}

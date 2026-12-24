package com.omersusin.geckorium.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentSanitizer

/**
 * Explicit, non-exported receiver for PackageInstaller session commit results.
 * The session id must match the persisted pending update; EXTRA_INTENT from
 * STATUS_PENDING_USER_ACTION is sanitized before the system installer UI is
 * launched.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_RESULT) return
        val prefs = UpdaterPrefs(context)
        val pending = prefs.pending() ?: return
        if (pending.sessionId < 0) return
        val reportedSessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (reportedSessionId != pending.sessionId) return

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val developerVerificationFailure =
            intent.hasExtra(EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON)
        val kind = InstallResultPolicy.classify(status, developerVerificationFailure)
        when (kind) {
            InstallResultKind.PENDING_USER_ACTION -> {
                val installerIntent = parcelableIntent(intent, Intent.EXTRA_INTENT)
                val sanitized = installerIntent?.let {
                    sanitizeInstallerIntent(it, pending.sessionId)
                }
                if (sanitized == null) {
                    prefs.recordInstallResult(PendingState.FAILED, InstallResultKind.FAILED)
                    return
                }
                prefs.markWaitingUser(pending.sessionId)
                try {
                    sanitized.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(sanitized)
                } catch (_: Exception) {
                    prefs.recordInstallResult(PendingState.FAILED, InstallResultKind.FAILED)
                }
            }
            InstallResultKind.SUCCESS -> {
                prefs.recordInstallResult(PendingState.SUCCESS, InstallResultKind.SUCCESS)
            }
            else -> {
                prefs.recordInstallResult(PendingState.FAILED, kind)
            }
        }
    }

    private fun sanitizeInstallerIntent(intent: Intent, sessionId: Int): Intent? {
        val action = intent.action ?: return null
        return try {
            IntentSanitizer.Builder()
                .allowAction(action)
                .allowExtra(PackageInstaller.EXTRA_SESSION_ID) { value -> value == sessionId }
                .allowAnyComponent()
                .allowPackage { true }
                .build()
                .sanitizeByFiltering(intent)
        } catch (_: Exception) {
            null
        }
    }

    private fun parcelableIntent(intent: Intent, key: String): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(key)
        }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.omersusin.geckorium.action.INSTALL_RESULT"
        private const val EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON =
            "android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON"
    }
}

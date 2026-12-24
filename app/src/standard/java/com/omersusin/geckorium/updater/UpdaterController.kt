package com.omersusin.geckorium.updater

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.RowUpdaterSettingsBinding
import com.omersusin.geckorium.databinding.SheetUpdaterBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

class UpdaterController(private val activity: AppCompatActivity) {
    private val engine = UpdaterEngine(activity)
    private val prefs = UpdaterPrefs(activity)
    private val scope: CoroutineScope get() = activity.lifecycleScope

    private var dialog: BottomSheetDialog? = null
    private var binding: SheetUpdaterBinding? = null
    private var settingsRow: RowUpdaterSettingsBinding? = null
    private var state: SheetState = SheetState.Idle
    private var lastRelease: UpdateRelease? = null
    private var prepared: PreparedUpdate? = null
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var installJob: Job? = null
    private var pollJob: Job? = null
    private var cancelDownload = false
    private var updatingUi = false
    private var destroyed = false
    private var lastProgressAt = 0L

    private data class PreparedUpdate(
        val versionCode: Int,
        val channel: UpdateChannel,
        val apkFile: File,
        val sha256: String,
        val title: String?,
        val notes: String?
    )

    private sealed class SheetState {
        data object Idle : SheetState()
        data object Checking : SheetState()
        data class UpdateAvailable(val release: UpdateRelease) : SheetState()
        data class UpToDate(
            val channel: UpdateChannel,
            val installedVersionCode: Int,
            val latestVersionCode: Int,
            val installedIsNewer: Boolean
        ) : SheetState()
        data class NoRelease(val channel: UpdateChannel) : SheetState()
        data class NoCompatibleRelease(val channel: UpdateChannel) : SheetState()
        data class RateLimited(val retryAtMillis: Long?) : SheetState()
        data object Offline : SheetState()
        data class HttpError(val code: Int) : SheetState()
        data object InvalidRelease : SheetState()
        data class Downloading(
            val release: UpdateRelease,
            val bytes: Long,
            val totalBytes: Long
        ) : SheetState()
        data class Verifying(val release: UpdateRelease) : SheetState()
        data class Ready(
            val versionCode: Int,
            val channel: UpdateChannel,
            val title: String?,
            val notes: String?
        ) : SheetState()
        data class NeedsUnknownSources(
            val versionCode: Int,
            val channel: UpdateChannel,
            val title: String?,
            val notes: String?
        ) : SheetState()
        data class Installing(val versionCode: Int, val channel: UpdateChannel) : SheetState()
        data class RestartRequired(
            val versionCode: Int,
            val channel: UpdateChannel
        ) : SheetState()
        data class Installed(val versionCode: Int, val channel: UpdateChannel) : SheetState()
        data class DownloadError(
            val reason: DownloadFailure,
            val versionCode: Int,
            val channel: UpdateChannel
        ) : SheetState()
        data class InstallError(val kind: InstallResultKind) : SheetState()
        data class InstallStartError(val reason: InstallStartFailure) : SheetState()
        data class Interrupted(val versionCode: Int, val channel: UpdateChannel) : SheetState()
    }

    fun attachSettings(container: ViewGroup) {
        if (destroyed) return
        val row = RowUpdaterSettingsBinding.inflate(
            LayoutInflater.from(activity),
            container,
            false
        )
        container.removeAllViews()
        container.addView(row.root)
        settingsRow = row
        row.rowUpdater.setOnClickListener { showSheet() }
        updateSettingsRow()
    }

    fun detachSettings() {
        settingsRow = null
    }

    fun onResume() {
        if (destroyed) return
        UpdaterScheduler.sync(activity, prefs.autoCheck)
        val sheetOpen = dialog?.isShowing == true && binding != null
        if (sheetOpen && state is SheetState.NeedsUnknownSources &&
            runCatching { engine.canRequestPackageInstalls() }.getOrDefault(false)
        ) {
            prepared?.let { p ->
                state = SheetState.Ready(p.versionCode, p.channel, p.title, p.notes)
            }
        }
        reconcilePending(updateSheet = sheetOpen)
        if (sheetOpen) render()
        updateSettingsRow()
    }

    fun onDestroy() {
        destroyed = true
        cancelActiveWork()
        dialog?.setOnDismissListener(null)
        runCatching { dialog?.dismiss() }
        dialog = null
        binding = null
        settingsRow = null
    }

    private fun cancelActiveWork() {
        checkJob?.cancel()
        checkJob = null
        if (downloadJob?.isActive == true) {
            cancelDownload = true
            downloadJob?.cancel()
        }
        downloadJob = null
        installJob?.cancel()
        installJob = null
        pollJob?.cancel()
        pollJob = null
        cancelDownload = false
    }

    private fun showSheet() {
        if (destroyed || activity.isFinishing || dialog?.isShowing == true) return
        val sheetBinding = SheetUpdaterBinding.inflate(activity.layoutInflater)
        val sheetDialog = BottomSheetDialog(activity)
        sheetDialog.setContentView(sheetBinding.root)
        binding = sheetBinding
        dialog = sheetDialog
        prepared = null
        cancelDownload = false
        val cached = runCatching { restoreCachedState() }.getOrNull() ?: SheetState.Idle
        state = cached
        lastRelease = (cached as? SheetState.UpdateAvailable)?.release
        setupSheetListeners(sheetBinding)
        reconcilePending(updateSheet = true)
        render()
        if (state is SheetState.Installing) startPendingPolling()
        sheetDialog.setOnDismissListener {
            if (dialog === sheetDialog) {
                cancelActiveWork()
                dialog = null
                binding = null
                prepared = null
                lastRelease = null
                state = SheetState.Idle
            }
        }
        sheetDialog.show()
        sheetDialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun setupSheetListeners(sheetBinding: SheetUpdaterBinding) {
        sheetBinding.radioStable.setOnClickListener { onChannelSelected(UpdateChannel.STABLE) }
        sheetBinding.radioNightly.setOnClickListener { onChannelSelected(UpdateChannel.NIGHTLY) }
        sheetBinding.switchAutoCheck.setOnCheckedChangeListener { _, checked ->
            if (updatingUi) return@setOnCheckedChangeListener
            prefs.autoCheck = checked
            UpdaterScheduler.sync(activity, checked)
            toast(
                if (checked) {
                    R.string.updater_auto_enabled_feedback
                } else {
                    R.string.updater_auto_disabled_feedback
                }
            )
        }
        sheetBinding.btnUpdaterClose.setOnClickListener { dialog?.dismiss() }
    }

    private fun updateSettingsRow() {
        settingsRow?.txtUpdaterSummary?.text = activity.getString(
            R.string.updater_settings_summary,
            channelLabel(prefs.channel)
        )
    }

    private fun reconcilePending(updateSheet: Boolean) {
        val pending = prefs.pending()
        val installed = runCatching { engine.installed() }.getOrNull()
        val sessionActive = pending?.let { engine.sessionActive(it.sessionId) } ?: false
        val apkExists = pending?.apkPath?.let { it.isNotBlank() && File(it).isFile } ?: false
        val recovery = PendingUpdatePolicy.reconcile(
            currentVersionCode = installed?.versionCode ?: 0,
            pending = pending,
            sessionActive = sessionActive,
            apkExists = apkExists,
            lastResultKind = prefs.lastInstallResultKind()
        )
        when (recovery) {
            PendingRecovery.None -> Unit
            is PendingRecovery.Installed -> {
                pending?.let { cleanupPendingApk(it.apkPath) }
                prefs.installedChannel = recovery.channel
                prefs.clearPending()
                if (updateSheet) {
                    prepared = null
                    state = SheetState.Installed(recovery.versionCode, recovery.channel)
                }
                updateSettingsRow()
            }
            is PendingRecovery.RestartRequired -> {
                if (updateSheet) {
                    prepared = null
                    state = SheetState.RestartRequired(recovery.versionCode, recovery.channel)
                }
            }
            is PendingRecovery.ActiveSession -> {
                if (updateSheet && checkJob?.isActive != true && downloadJob?.isActive != true) {
                    state = SheetState.Installing(recovery.versionCode, recovery.channel)
                }
            }
            is PendingRecovery.ReadyToInstall -> {
                val p = prepared?.takeIf {
                    it.apkFile.absolutePath == recovery.apkPath &&
                        it.sha256.equals(recovery.sha256, ignoreCase = true)
                } ?: PreparedUpdate(
                    versionCode = recovery.versionCode,
                    channel = recovery.channel,
                    apkFile = File(recovery.apkPath),
                    sha256 = recovery.sha256,
                    title = null,
                    notes = null
                )
                prepared = p
                if (updateSheet) {
                    state = SheetState.Ready(p.versionCode, p.channel, p.title, p.notes)
                }
            }
            is PendingRecovery.Failed -> {
                if (updateSheet) {
                    state = SheetState.InstallError(recovery.resultKind)
                }
            }
            is PendingRecovery.Interrupted -> {
                if (updateSheet) {
                    state = SheetState.Interrupted(recovery.versionCode, recovery.channel)
                }
            }
        }
    }

    private fun render() {
        val b = binding ?: return
        if (destroyed || activity.isFinishing || activity.isDestroyed) return
        updatingUi = true
        try {
            val channel = prefs.channel
            b.radioStable.isChecked = channel == UpdateChannel.STABLE
            b.radioNightly.isChecked = channel == UpdateChannel.NIGHTLY
            b.txtChannelDesc.setText(
                if (channel == UpdateChannel.STABLE) {
                    R.string.updater_channel_stable_desc
                } else {
                    R.string.updater_channel_nightly_desc
                }
            )
            val busy = state is SheetState.Downloading ||
                state is SheetState.Verifying ||
                state is SheetState.Installing ||
                checkJob?.isActive == true ||
                downloadJob?.isActive == true ||
                installJob?.isActive == true
            b.radioStable.isEnabled = !busy
            b.radioNightly.isEnabled = !busy
            b.switchAutoCheck.isChecked = prefs.autoCheck
            val current = state
            val showCaveat = channel == UpdateChannel.NIGHTLY ||
                (current is SheetState.UpToDate && current.installedIsNewer)
            b.groupChannelCaveat.visibility = if (showCaveat) View.VISIBLE else View.GONE
            val installed = runCatching { engine.installed() }.getOrNull()
            if (installed != null) {
                b.txtVersion.text = activity.getString(
                    R.string.updater_version,
                    installed.versionName,
                    installed.versionCode
                )
            }
            renderState(b)
            updateSettingsRow()
        } finally {
            updatingUi = false
        }
    }

    private fun renderState(b: SheetUpdaterBinding) {
        val cPrimary = ContextCompat.getColor(activity, R.color.md_primary)
        val cSuccess = ContextCompat.getColor(activity, R.color.md_success)
        val cWarning = ContextCompat.getColor(activity, R.color.md_warning)
        val cError = ContextCompat.getColor(activity, R.color.md_error)
        val openGithubText = activity.getString(R.string.updater_action_open_github)
        val openGithubAction: () -> Unit = { openGitHub() }

        fun applyStatus(
            iconRes: Int,
            tint: Int,
            title: String,
            detail: String,
            loading: Boolean = false,
            indeterminate: Boolean = false,
            percent: Int = 0,
            progressText: String? = null,
            notesTitle: String? = null,
            notes: String? = null,
            primaryText: String? = null,
            primaryEnabled: Boolean = true,
            primaryAction: (() -> Unit)? = null,
            secondaryText: String? = openGithubText,
            secondaryAction: (() -> Unit)? = openGithubAction
        ) {
            b.imgStatus.setImageResource(iconRes)
            b.imgStatus.setImageTintList(ColorStateList.valueOf(tint))
            b.txtStatusTitle.text = title
            b.txtStatusDetail.text = detail
            if (loading) {
                b.progressDownload.visibility = View.VISIBLE
                b.progressDownload.isIndeterminate = indeterminate
                if (!indeterminate) {
                    b.progressDownload.max = 100
                    b.progressDownload.progress = percent.coerceIn(0, 100)
                } else {
                    b.progressDownload.progress = 0
                }
                if (progressText != null) {
                    b.txtProgress.visibility = View.VISIBLE
                    b.txtProgress.text = progressText
                } else {
                    b.txtProgress.visibility = View.GONE
                }
            } else {
                b.progressDownload.visibility = View.GONE
                b.txtProgress.visibility = View.GONE
            }
            if (notesTitle != null) {
                b.groupReleaseNotes.visibility = View.VISIBLE
                b.txtReleaseVersion.text = notesTitle
                b.txtReleaseNotes.text = if (notes.isNullOrBlank()) {
                    activity.getString(R.string.updater_release_notes_empty)
                } else {
                    notes
                }
            } else {
                b.groupReleaseNotes.visibility = View.GONE
            }
            if (primaryText != null) {
                b.btnUpdaterPrimary.visibility = View.VISIBLE
                b.btnUpdaterPrimary.text = primaryText
                b.btnUpdaterPrimary.isEnabled = primaryEnabled
                b.btnUpdaterPrimary.setOnClickListener {
                    if (b.btnUpdaterPrimary.isEnabled) primaryAction?.invoke()
                }
            } else {
                b.btnUpdaterPrimary.visibility = View.GONE
                b.btnUpdaterPrimary.setOnClickListener(null)
            }
            if (secondaryText != null && secondaryAction != null) {
                b.btnUpdaterSecondary.visibility = View.VISIBLE
                b.btnUpdaterSecondary.text = secondaryText
                b.btnUpdaterSecondary.setOnClickListener { secondaryAction() }
            } else {
                b.btnUpdaterSecondary.visibility = View.GONE
                b.btnUpdaterSecondary.setOnClickListener(null)
            }
        }

        when (val s = state) {
            SheetState.Idle -> applyStatus(
                iconRes = R.drawable.ic_refresh,
                tint = cPrimary,
                title = activity.getString(R.string.updater_status_idle_title),
                detail = activity.getString(R.string.updater_status_idle_detail),
                primaryText = activity.getString(R.string.updater_action_check),
                primaryAction = { startCheck() }
            )
            SheetState.Checking -> applyStatus(
                iconRes = R.drawable.ic_refresh,
                tint = cPrimary,
                title = activity.getString(R.string.updater_status_checking_title),
                detail = activity.getString(R.string.updater_status_checking_detail),
                loading = true,
                indeterminate = true,
                primaryText = activity.getString(R.string.updater_action_checking),
                primaryEnabled = false
            )
            is SheetState.UpdateAvailable -> {
                lastRelease = s.release
                applyStatus(
                    iconRes = R.drawable.ic_browser,
                    tint = cPrimary,
                    title = activity.getString(
                        R.string.updater_status_available_title,
                        s.release.title
                    ),
                    detail = activity.getString(
                        R.string.updater_status_available_detail,
                        s.release.versionCode,
                        channelLabel(s.release.channel),
                        formatSize(s.release.asset.sizeBytes)
                    ),
                    notesTitle = s.release.title,
                    notes = s.release.notes,
                    primaryText = activity.getString(R.string.updater_action_download),
                    primaryAction = { startDownload(s.release) }
                )
            }
            is SheetState.UpToDate -> {
                if (s.installedIsNewer) {
                    applyStatus(
                        iconRes = R.drawable.ic_warning,
                        tint = cWarning,
                        title = activity.getString(R.string.updater_status_newer_installed_title),
                        detail = activity.getString(
                            R.string.updater_status_newer_installed_detail,
                            s.installedVersionCode,
                            s.latestVersionCode
                        ),
                        primaryText = activity.getString(R.string.updater_action_check),
                        primaryAction = { startCheck() }
                    )
                } else {
                    applyStatus(
                        iconRes = R.drawable.ic_check,
                        tint = cSuccess,
                        title = activity.getString(R.string.updater_status_uptodate_title),
                        detail = activity.getString(
                            R.string.updater_status_uptodate_detail,
                            s.installedVersionCode,
                            channelLabel(s.channel)
                        ),
                        primaryText = activity.getString(R.string.updater_action_check),
                        primaryAction = { startCheck() }
                    )
                }
            }
            is SheetState.NoRelease -> applyStatus(
                iconRes = R.drawable.ic_check,
                tint = cPrimary,
                title = activity.getString(R.string.updater_status_no_release_title),
                detail = activity.getString(
                    R.string.updater_status_no_release_detail,
                    channelLabel(s.channel)
                ),
                primaryText = activity.getString(R.string.updater_action_check),
                primaryAction = { startCheck() }
            )
            is SheetState.NoCompatibleRelease -> applyStatus(
                iconRes = R.drawable.ic_warning,
                tint = cWarning,
                title = activity.getString(R.string.updater_status_no_compatible_title),
                detail = activity.getString(
                    R.string.updater_status_no_compatible_detail,
                    channelLabel(s.channel)
                ),
                primaryText = activity.getString(R.string.updater_action_check),
                primaryAction = { startCheck() }
            )
            is SheetState.RateLimited -> {
                val detail = if (s.retryAtMillis != null) {
                    activity.getString(
                        R.string.updater_status_rate_limited_detail,
                        formatRetryAt(s.retryAtMillis)
                    )
                } else {
                    activity.getString(R.string.updater_status_rate_limited_detail_unknown)
                }
                applyStatus(
                    iconRes = R.drawable.ic_warning,
                    tint = cWarning,
                    title = activity.getString(R.string.updater_status_rate_limited_title),
                    detail = detail,
                    primaryText = activity.getString(R.string.updater_action_retry),
                    primaryAction = { startCheck() }
                )
            }
            SheetState.Offline -> applyStatus(
                iconRes = R.drawable.ic_warning,
                tint = cWarning,
                title = activity.getString(R.string.updater_status_offline_title),
                detail = activity.getString(R.string.updater_status_offline_detail),
                primaryText = activity.getString(R.string.updater_action_retry),
                primaryAction = { startCheck() }
            )
            is SheetState.HttpError -> applyStatus(
                iconRes = R.drawable.ic_error,
                tint = cError,
                title = activity.getString(R.string.updater_status_http_error_title),
                detail = activity.getString(R.string.updater_status_http_error_detail, s.code),
                primaryText = activity.getString(R.string.updater_action_retry),
                primaryAction = { startCheck() }
            )
            SheetState.InvalidRelease -> applyStatus(
                iconRes = R.drawable.ic_error,
                tint = cError,
                title = activity.getString(R.string.updater_status_invalid_release_title),
                detail = activity.getString(R.string.updater_status_invalid_release_detail),
                primaryText = activity.getString(R.string.updater_action_retry),
                primaryAction = { startCheck() }
            )
            is SheetState.Downloading -> {
                val total = if (s.totalBytes > 0L) s.totalBytes else s.release.asset.sizeBytes
                val percent = if (total > 0L) {
                    ((s.bytes * 100L) / total).coerceIn(0L, 100L).toInt()
                } else {
                    0
                }
                applyStatus(
                    iconRes = R.drawable.ic_refresh,
                    tint = cPrimary,
                    title = activity.getString(
                        R.string.updater_status_downloading_title,
                        s.release.versionCode
                    ),
                    detail = activity.getString(R.string.updater_status_downloading_detail),
                    loading = true,
                    indeterminate = total <= 0L,
                    percent = percent,
                    progressText = progressLabel(s.bytes, total),
                    notesTitle = s.release.title,
                    notes = s.release.notes,
                    primaryText = activity.getString(R.string.updater_action_download),
                    primaryEnabled = false,
                    secondaryText = activity.getString(R.string.updater_action_cancel),
                    secondaryAction = { cancelDownloadAndReturn(s.release) }
                )
            }
            is SheetState.Verifying -> applyStatus(
                iconRes = R.drawable.ic_shield,
                tint = cPrimary,
                title = activity.getString(R.string.updater_status_verifying_title),
                detail = activity.getString(R.string.updater_status_verifying_detail),
                loading = true,
                indeterminate = true,
                notesTitle = s.release.title,
                notes = s.release.notes,
                primaryText = activity.getString(R.string.updater_action_verifying),
                primaryEnabled = false,
                secondaryText = null,
                secondaryAction = null
            )
            is SheetState.Ready -> applyStatus(
                iconRes = R.drawable.ic_check,
                tint = cSuccess,
                title = activity.getString(
                    R.string.updater_status_ready_title,
                    s.versionCode
                ),
                detail = activity.getString(R.string.updater_status_ready_detail),
                notesTitle = s.title,
                notes = s.notes,
                primaryText = activity.getString(R.string.updater_action_install),
                primaryAction = { startInstall() }
            )
            is SheetState.NeedsUnknownSources -> applyStatus(
                iconRes = R.drawable.ic_warning,
                tint = cWarning,
                title = activity.getString(R.string.updater_status_unknown_sources_title),
                detail = activity.getString(R.string.updater_status_unknown_sources_detail),
                notesTitle = s.title,
                notes = s.notes,
                primaryText = activity.getString(R.string.updater_action_allow_installs),
                primaryAction = { openUnknownSources() }
            )
            is SheetState.Installing -> applyStatus(
                iconRes = R.drawable.ic_refresh,
                tint = cPrimary,
                title = activity.getString(
                    R.string.updater_status_installing_title,
                    s.versionCode
                ),
                detail = activity.getString(R.string.updater_status_installing_detail),
                loading = true,
                indeterminate = true,
                secondaryText = null,
                secondaryAction = null
            )
            is SheetState.RestartRequired -> applyStatus(
                iconRes = R.drawable.ic_check,
                tint = cSuccess,
                title = activity.getString(R.string.updater_status_restart_title),
                detail = activity.getString(R.string.updater_status_restart_detail),
                primaryText = activity.getString(R.string.updater_action_restart),
                primaryAction = { restartApp() },
                secondaryText = null,
                secondaryAction = null
            )
            is SheetState.Installed -> applyStatus(
                iconRes = R.drawable.ic_check,
                tint = cSuccess,
                title = activity.getString(R.string.updater_status_installed_title),
                detail = activity.getString(
                    R.string.updater_status_installed_detail,
                    s.versionCode,
                    channelLabel(s.channel)
                ),
                primaryText = activity.getString(R.string.updater_action_check),
                primaryAction = { startCheck() }
            )
            is SheetState.DownloadError -> {
                val (titleRes, detailRes) = downloadErrorStrings(s.reason)
                val detail = if (s.reason == DownloadFailure.CHECKSUM_MISMATCH ||
                    s.reason == DownloadFailure.CHECKSUM_UNAVAILABLE
                ) {
                    activity.getString(detailRes, s.versionCode)
                } else {
                    activity.getString(detailRes)
                }
                applyStatus(
                    iconRes = R.drawable.ic_error,
                    tint = cError,
                    title = activity.getString(titleRes),
                    detail = detail,
                    primaryText = activity.getString(R.string.updater_action_retry),
                    primaryAction = { startCheck() }
                )
            }
            is SheetState.InstallError -> {
                val (titleRes, detailRes) = installErrorStrings(s.kind)
                applyStatus(
                    iconRes = R.drawable.ic_error,
                    tint = cError,
                    title = activity.getString(titleRes),
                    detail = activity.getString(detailRes),
                    primaryText = activity.getString(R.string.updater_action_check),
                    primaryAction = { startCheck() }
                )
            }
            is SheetState.InstallStartError -> {
                val (titleRes, detailRes) = installStartErrorStrings(s.reason)
                applyStatus(
                    iconRes = R.drawable.ic_error,
                    tint = cError,
                    title = activity.getString(titleRes),
                    detail = activity.getString(detailRes),
                    primaryText = activity.getString(R.string.updater_action_retry),
                    primaryAction = { startCheck() }
                )
            }
            is SheetState.Interrupted -> applyStatus(
                iconRes = R.drawable.ic_warning,
                tint = cWarning,
                title = activity.getString(R.string.updater_status_interrupted_title),
                detail = activity.getString(R.string.updater_status_interrupted_detail),
                primaryText = activity.getString(R.string.updater_action_check),
                primaryAction = { startCheck() }
            )
        }
    }

    private fun startCheck() {
        if (destroyed) return
        if (checkJob?.isActive == true || downloadJob?.isActive == true || installJob?.isActive == true) {
            return
        }
        cancelDownload = false
        discardStalePending()
        val channel = prefs.channel
        state = SheetState.Checking
        lastRelease = null
        render()
        checkJob = scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    engine.check(channel, CheckMode.MANUAL)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    CheckOutcome.Offline
                }
            }
            if (destroyed) return@launch
            handleCheckOutcome(outcome)
        }
    }

    private fun discardStalePending() {
        val pending = prefs.pending() ?: return
        val active = runCatching { engine.sessionActive(pending.sessionId) }.getOrDefault(false)
        if (!active) {
            cleanupPendingApk(pending.apkPath)
            prefs.clearPending()
        }
        prepared = null
    }

    private fun handleCheckOutcome(outcome: CheckOutcome) {
        state = when (outcome) {
            is CheckOutcome.UpdateAvailable -> {
                lastRelease = outcome.release
                SheetState.UpdateAvailable(outcome.release)
            }
            is CheckOutcome.UpToDate -> SheetState.UpToDate(
                channel = outcome.channel,
                installedVersionCode = outcome.installedVersionCode,
                latestVersionCode = outcome.latestVersionCode,
                installedIsNewer = outcome.installedIsNewer
            )
            is CheckOutcome.NoRelease -> SheetState.NoRelease(outcome.channel)
            is CheckOutcome.NoCompatibleRelease -> SheetState.NoCompatibleRelease(outcome.channel)
            is CheckOutcome.RateLimited -> SheetState.RateLimited(outcome.retryAtMillis)
            is CheckOutcome.InvalidRelease -> SheetState.InvalidRelease
            is CheckOutcome.HttpError -> SheetState.HttpError(outcome.code)
            CheckOutcome.Offline -> SheetState.Offline
        }
        render()
    }

    private fun startDownload(release: UpdateRelease) {
        if (destroyed || downloadJob?.isActive == true || installJob?.isActive == true) return
        cancelDownload = false
        lastProgressAt = 0L
        state = SheetState.Downloading(release, 0L, release.asset.sizeBytes)
        render()
        downloadJob = scope.launch {
            val result = try {
                engine.downloadAndVerify(
                    release = release,
                    onProgress = { bytes, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 80L || (total > 0L && bytes >= total)) {
                            lastProgressAt = now
                            activity.runOnUiThread {
                                val b = binding ?: return@runOnUiThread
                                if (destroyed || state !is SheetState.Downloading) return@runOnUiThread
                                val totalBytes = if (total > 0L) total else release.asset.sizeBytes
                                val percent = if (totalBytes > 0L) {
                                    ((bytes * 100L) / totalBytes).coerceIn(0L, 100L).toInt()
                                } else {
                                    0
                                }
                                b.progressDownload.isIndeterminate = totalBytes <= 0L
                                if (totalBytes > 0L) {
                                    b.progressDownload.max = 100
                                    b.progressDownload.progress = percent
                                }
                                b.txtProgress.text = progressLabel(bytes, totalBytes)
                            }
                        }
                    },
                    shouldContinue = { !cancelDownload && !destroyed },
                    onVerifying = {
                        if (!destroyed) {
                            state = SheetState.Verifying(release)
                            render()
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                DownloadVerifyResult.Failed(DownloadFailure.NETWORK)
            }
            if (destroyed) return@launch
            when (val ready = result) {
                is DownloadVerifyResult.Ready -> {
                    val update = PreparedUpdate(
                        versionCode = ready.versionCode,
                        channel = ready.channel,
                        apkFile = ready.apkFile,
                        sha256 = ready.sha256,
                        title = release.title,
                        notes = release.notes
                    )
                    prepared = update
                    lastRelease = release
                    state = SheetState.Ready(
                        update.versionCode,
                        update.channel,
                        update.title,
                        update.notes
                    )
                }
                is DownloadVerifyResult.Failed -> {
                    if (ready.reason == DownloadFailure.CANCELLED) {
                        state = SheetState.UpdateAvailable(release)
                    } else {
                        state = SheetState.DownloadError(
                            ready.reason,
                            release.versionCode,
                            release.channel
                        )
                    }
                }
            }
            render()
        }
    }

    private fun cancelDownloadAndReturn(release: UpdateRelease) {
        cancelDownload = true
        downloadJob?.cancel()
        downloadJob = null
        prepared = null
        state = SheetState.UpdateAvailable(release)
        render()
    }

    private fun startInstall() {
        val p = prepared ?: return
        if (destroyed || installJob?.isActive == true) return
        state = SheetState.Installing(p.versionCode, p.channel)
        render()
        installJob = scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    engine.install(p.channel, p.versionCode, p.apkFile, p.sha256)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    InstallOutcome.Failed(InstallStartFailure.IO)
                }
            }
            if (destroyed) return@launch
            when (val o = outcome) {
                is InstallOutcome.Started -> {
                    state = SheetState.Installing(p.versionCode, p.channel)
                    render()
                    startPendingPolling()
                }
                InstallOutcome.NeedsUnknownSources -> {
                    state = SheetState.NeedsUnknownSources(
                        p.versionCode,
                        p.channel,
                        p.title,
                        p.notes
                    )
                    render()
                }
                is InstallOutcome.Failed -> {
                    state = SheetState.InstallStartError(o.reason)
                    render()
                }
            }
        }
    }

    private fun startPendingPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            repeat(40) {
                delay(750L)
                if (destroyed) return@launch
                val pending = prefs.pending()
                val installed = withContext(Dispatchers.IO) {
                    runCatching { engine.installed() }.getOrNull()
                }
                val active = pending?.let { item ->
                    withContext(Dispatchers.IO) { engine.sessionActive(item.sessionId) }
                } ?: false
                val apkExists = pending?.apkPath?.let { it.isNotBlank() && File(it).isFile } == true
                val recovery = PendingUpdatePolicy.reconcile(
                    currentVersionCode = installed?.versionCode ?: 0,
                    pending = pending,
                    sessionActive = active,
                    apkExists = apkExists,
                    lastResultKind = prefs.lastInstallResultKind()
                )
                if (recovery !is PendingRecovery.ActiveSession) {
                    reconcilePending(updateSheet = true)
                    render()
                    return@launch
                }
            }
        }
    }

    private fun onChannelSelected(newChannel: UpdateChannel) {
        if (prefs.channel == newChannel) {
            render()
            return
        }
        if (checkJob?.isActive == true || downloadJob?.isActive == true || installJob?.isActive == true) {
            render()
            return
        }
        val titleRes = if (newChannel == UpdateChannel.NIGHTLY) {
            R.string.updater_channel_nightly_confirm_title
        } else {
            R.string.updater_channel_stable_confirm_title
        }
        val messageRes = if (newChannel == UpdateChannel.NIGHTLY) {
            R.string.updater_channel_nightly_confirm_message
        } else {
            R.string.updater_channel_stable_confirm_message
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setPositiveButton(R.string.updater_channel_switch) { _, _ ->
                applyChannelSwitch(newChannel)
            }
            .setNegativeButton(R.string.cancel) { _, _ -> render() }
            .setOnCancelListener { render() }
            .show()
    }

    private fun applyChannelSwitch(newChannel: UpdateChannel) {
        cancelDownload = false
        prepared?.let { cleanupPendingApk(it.apkFile.absolutePath) }
        prepared = null
        lastRelease = null
        val pending = prefs.pending()
        if (pending != null) {
            val active = runCatching { engine.sessionActive(pending.sessionId) }.getOrDefault(false)
            if (!active) {
                cleanupPendingApk(pending.apkPath)
                prefs.clearPending()
            }
        }
        prefs.channel = newChannel
        UpdaterScheduler.reschedule(activity, prefs.autoCheck)
        state = SheetState.Idle
        updateSettingsRow()
        startCheck()
    }

    private fun restoreCachedState(): SheetState? {
        val outcome = prefs.lastOutcome(prefs.channel) ?: return null
        val installed = runCatching { engine.installed() }.getOrNull()
        return when (outcome) {
            is CheckOutcome.UpdateAvailable -> {
                if (installed != null && installed.versionCode >= outcome.release.versionCode) {
                    null
                } else {
                    lastRelease = outcome.release
                    SheetState.UpdateAvailable(outcome.release)
                }
            }
            is CheckOutcome.UpToDate -> {
                if (installed != null && installed.versionCode != outcome.installedVersionCode) {
                    null
                } else {
                    SheetState.UpToDate(
                        channel = outcome.channel,
                        installedVersionCode = outcome.installedVersionCode,
                        latestVersionCode = outcome.latestVersionCode,
                        installedIsNewer = outcome.installedIsNewer
                    )
                }
            }
            is CheckOutcome.NoRelease -> SheetState.NoRelease(outcome.channel)
            is CheckOutcome.NoCompatibleRelease -> SheetState.NoCompatibleRelease(outcome.channel)
            is CheckOutcome.RateLimited -> SheetState.RateLimited(outcome.retryAtMillis)
            is CheckOutcome.InvalidRelease -> SheetState.InvalidRelease
            is CheckOutcome.HttpError -> SheetState.HttpError(outcome.code)
            CheckOutcome.Offline -> SheetState.Offline
        }
    }

    private fun openUnknownSources() {
        val packageUri = Uri.parse("package:${activity.packageName}")
        val primary = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { activity.startActivity(primary) }.isFailure) {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { activity.startActivity(fallback) }.onFailure {
                toast(R.string.updater_open_failed)
            }
        }
    }

    private fun openGitHub() {
        val url = lastRelease?.htmlUrl ?: UpdaterConstants.releasesPage(prefs.channel)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        runCatching { activity.startActivity(intent) }.onFailure {
            toast(R.string.updater_open_failed)
        }
    }

    private fun restartApp() {
        val intent = activity.packageManager.getLaunchIntentForPackage(activity.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        runCatching { activity.startActivity(intent) }
        activity.finish()
    }

    private fun cleanupPendingApk(path: String) {
        if (path.isBlank()) return
        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: return
        val cacheRoot = runCatching {
            File(activity.cacheDir, "updater").canonicalFile
        }.getOrNull() ?: return
        if (!target.path.startsWith(cacheRoot.path + File.separator)) return
        runCatching { if (target.isFile) target.delete() }
    }

    private fun formatSize(bytes: Long): String =
        Formatter.formatShortFileSize(activity, bytes)

    private fun progressLabel(bytes: Long, totalBytes: Long): String {
        return if (totalBytes > 0L) {
            val percent = ((bytes * 100L) / totalBytes).coerceIn(0L, 100L).toInt()
            activity.getString(
                R.string.updater_status_progress,
                formatSize(bytes),
                formatSize(totalBytes),
                percent
            )
        } else {
            activity.getString(R.string.updater_status_progress_unknown, formatSize(bytes))
        }
    }

    private fun formatRetryAt(millis: Long): String =
        java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT
        ).format(Date(millis))

    private fun channelLabel(channel: UpdateChannel): String = activity.getString(
        if (channel == UpdateChannel.STABLE) {
            R.string.updater_channel_stable
        } else {
            R.string.updater_channel_nightly
        }
    )

    private fun toast(resId: Int) {
        Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show()
    }

    private fun downloadErrorStrings(reason: DownloadFailure): Pair<Int, Int> = when (reason) {
        DownloadFailure.NETWORK ->
            R.string.updater_status_download_failed_title to R.string.updater_status_download_failed_detail
        DownloadFailure.CANCELLED ->
            R.string.updater_status_download_failed_title to R.string.updater_status_download_failed_detail
        DownloadFailure.TOO_LARGE ->
            R.string.updater_status_too_large_title to R.string.updater_status_too_large_detail
        DownloadFailure.STORAGE ->
            R.string.updater_status_storage_title to R.string.updater_status_storage_detail
        DownloadFailure.CHECKSUM_UNAVAILABLE ->
            R.string.updater_status_checksum_unavailable_title to R.string.updater_status_checksum_unavailable_detail
        DownloadFailure.CHECKSUM_MISMATCH ->
            R.string.updater_status_checksum_mismatch_title to R.string.updater_status_checksum_mismatch_detail
        DownloadFailure.INVALID_APK ->
            R.string.updater_status_invalid_apk_title to R.string.updater_status_invalid_apk_detail
        DownloadFailure.PACKAGE_MISMATCH ->
            R.string.updater_status_package_mismatch_title to R.string.updater_status_package_mismatch_detail
        DownloadFailure.VERSION_MISMATCH ->
            R.string.updater_status_version_mismatch_title to R.string.updater_status_version_mismatch_detail
        DownloadFailure.SIGNATURE_MISMATCH ->
            R.string.updater_status_signature_mismatch_title to R.string.updater_status_signature_mismatch_detail
    }

    private fun installErrorStrings(kind: InstallResultKind): Pair<Int, Int> = when (kind) {
        InstallResultKind.ABORTED ->
            R.string.updater_status_install_aborted_title to R.string.updater_status_install_aborted_detail
        InstallResultKind.BLOCKED ->
            R.string.updater_status_install_blocked_title to R.string.updater_status_install_blocked_detail
        InstallResultKind.CONFLICT ->
            R.string.updater_status_install_conflict_title to R.string.updater_status_install_conflict_detail
        InstallResultKind.STORAGE ->
            R.string.updater_status_install_storage_title to R.string.updater_status_install_storage_detail
        InstallResultKind.INCOMPATIBLE ->
            R.string.updater_status_install_incompatible_title to R.string.updater_status_install_incompatible_detail
        InstallResultKind.INVALID ->
            R.string.updater_status_install_invalid_title to R.string.updater_status_install_invalid_detail
        InstallResultKind.TIMEOUT ->
            R.string.updater_status_install_timeout_title to R.string.updater_status_install_timeout_detail
        InstallResultKind.DEVELOPER_VERIFICATION ->
            R.string.updater_status_dev_verification_title to R.string.updater_status_dev_verification_detail
        else ->
            R.string.updater_status_install_failed_title to R.string.updater_status_install_failed_detail
    }

    private fun installStartErrorStrings(reason: InstallStartFailure): Pair<Int, Int> = when (reason) {
        InstallStartFailure.FILE_MISSING,
        InstallStartFailure.HASH_MISMATCH ->
            R.string.updater_status_install_failed_title to R.string.updater_status_install_failed_detail
        else ->
            R.string.updater_status_install_failed_title to R.string.updater_status_install_failed_detail
    }
}

package com.omersusin.geckorium

import android.Manifest
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.DiagnosticInfo
import com.omersusin.geckorium.core.DiagnosticSummary
import com.omersusin.geckorium.core.ForegroundLaunchPolicy
import com.omersusin.geckorium.core.ForegroundLaunchState
import com.omersusin.geckorium.core.InstallMode
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.core.SupportPromptPolicy
import com.omersusin.geckorium.core.SupportPromptStore
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.BrowserInspector
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.CoreMessages
import com.omersusin.geckorium.core.CoreSegment
import com.omersusin.geckorium.core.DataMover
import com.omersusin.geckorium.core.ExtensionMigrator
import com.omersusin.geckorium.core.FirefoxAccountInspector
import com.omersusin.geckorium.core.FirefoxAccountState
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.LauncherIcon
import com.omersusin.geckorium.core.MigrationCacheCleaner
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.PackageValidator
import com.omersusin.geckorium.core.RecoveryPolicy
import com.omersusin.geckorium.core.SafeLog
import com.omersusin.geckorium.core.TrestleImportState
import com.omersusin.geckorium.core.TrestleImporter
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.storage.AppDatabase
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryRepository
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.core.storage.LegacyPrefsMigrator
import com.omersusin.geckorium.core.storage.SettingSpec
import com.omersusin.geckorium.core.storage.SettingsCache
import com.omersusin.geckorium.core.storage.SettingsRepository
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.core.storage.StartupPrefsCache
import com.omersusin.geckorium.core.storage.TransferMode
import com.omersusin.geckorium.databinding.ActivityMainBinding
import com.omersusin.geckorium.databinding.ItemBrowserBinding
import com.omersusin.geckorium.databinding.ItemExtensionBinding
import com.omersusin.geckorium.databinding.ItemWarningBinding
import com.omersusin.geckorium.databinding.SheetBrowserPickerBinding
import com.omersusin.geckorium.databinding.SheetRecoveryBinding
import com.omersusin.geckorium.databinding.SheetSettingsBinding
import com.omersusin.geckorium.databinding.SheetSupportPromptBinding
import com.omersusin.geckorium.model.BrowserType
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.root.RootHelper
import com.omersusin.geckorium.root.ShizukuShell
import com.omersusin.geckorium.updater.UpdaterController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date

class MainActivity : AppCompatActivity() {

    private companion object {
        const val SCREEN_HOME = 0
        const val SCREEN_REVIEW = 1
        const val SCREEN_PROGRESS = 2
        const val SCREEN_RESULT = 3
        const val SCREEN_EXTENSIONS = 4

        const val EXTENSION_PAGE_SIZE = 30
        const val EXTENSIONS_MAX = 200
        const val PRIMARY_WARNING_LIMIT = 4

        const val STATE_SCREEN = "state_screen"
        const val STATE_EXT_FROM_RESULT = "state_ext_from_result"
        const val STATE_SWITCH_TABS = "state_switch_tabs"
        const val STATE_SWITCH_EXTENSIONS = "state_switch_extensions"
        const val STATE_SWITCH_ACCOUNT = "state_switch_account"
        const val STATE_ACCOUNT_CHOICE_SET = "state_account_choice_set"
        const val STATE_HAPTIC_FINISHED = "state_haptic_finished"
        const val STATE_FINISHED_SHOWN_AT = "state_finished_shown_at"
        const val STATE_RECOVERY_CHECKED = "state_recovery_checked"
        const val STATE_AWAITING_NOTIFICATION_PERMISSION = "state_awaiting_notification_permission"

        var foregroundLaunchState = ForegroundLaunchState()
    }

    private lateinit var b: ActivityMainBinding
    private lateinit var mover: DataMover
    private lateinit var migrationViewModel: MigrationViewModel
    private lateinit var appDatabase: AppDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var settingsCache: SettingsCache
    private lateinit var startupPrefs: StartupPrefsCache
    private lateinit var historyRepository: HistoryRepository
    private var startupJob: Job? = null
    private var pendingSavedState: Bundle? = null
    private var observersStarted = false
    private var selectionRestored = false

    private var installedBrowsers: List<InstalledBrowser> = emptyList()
    private var sourceBrowser: InstalledBrowser? = null
    private var targetBrowser: InstalledBrowser? = null

    private var sourceAccount: FirefoxAccountState? = null
    private var targetAccount: FirefoxAccountState? = null
    private var extensionPreview: BrowserInspector.ExtensionPreview? = null

    private var preflightJob: Job? = null
    private var extensionJob: Job? = null
    private var accessJob: Job? = null
    private var restorePrepJob: Job? = null
    private var tickerJob: Job? = null
    private var lastStepText: String = ""

    private var currentScreen = SCREEN_HOME
    private var extensionsFromResult = false
    private var isMigrating = false
    private var isRestoring = false
    private var hasPrivilegedAccess = false
    private var accessLabelText = ""

    private var migratedSource: InstalledBrowser? = null
    private var migratedTarget: InstalledBrowser? = null
    private var migrationStartedAt = 0L
    private var lastFinishedShownAt = 0L
    private var supportPromptShowing = false
    private var recoverySheetShowing = false
    private var recoveryChecked = false
    private var launchCountJob: Job? = null
    private var updaterController: UpdaterController? = null
    private var lastAccessMode: RootHelper.AccessMode = RootHelper.AccessMode.NONE
    private var lastVmLogCount = 0
    private var lastRestoreLogCount = 0
    private var renderedPercent = -1
    private var renderedPhase = ""
    private var renderedDetail = ""
    private var swapTurns = 0
    private var extensionVisibleCount = EXTENSION_PAGE_SIZE
    private var userAccountChoice: Boolean? = null
    private var lastResultHapticAt = 0L
    private var awaitingNotificationPermission = false
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            if (awaitingNotificationPermission) {
                awaitingNotificationPermission = false
                startMigration()
            }
        }

    private val logBuilder = SpannableStringBuilder()
    private var logFlushScheduled = false
    private val logFlushRunnable = Runnable {
        logFlushScheduled = false
        flushLog()
    }

    private val cPrimary by lazy { ContextCompat.getColor(this, R.color.md_primary) }
    private val cOnPrimaryContainer by lazy { ContextCompat.getColor(this, R.color.md_on_primary_container) }
    private val cPrimaryContainer by lazy { ContextCompat.getColor(this, R.color.md_primary_container) }
    private val cTertiaryContainer by lazy { ContextCompat.getColor(this, R.color.md_tertiary_container) }
    private val cOnTertiaryContainer by lazy { ContextCompat.getColor(this, R.color.md_on_tertiary_container) }
    private val cSecondaryContainer by lazy { ContextCompat.getColor(this, R.color.md_secondary_container) }
    private val cOnSecondaryContainer by lazy { ContextCompat.getColor(this, R.color.md_on_secondary_container) }
    private val cSurfaceHigh by lazy { ContextCompat.getColor(this, R.color.md_surface_container_high) }
    private val cOnSurface by lazy { ContextCompat.getColor(this, R.color.md_on_surface) }
    private val cOnSurfaceVariant by lazy { ContextCompat.getColor(this, R.color.md_on_surface_variant) }
    private val cSuccess by lazy { ContextCompat.getColor(this, R.color.md_success) }
    private val cWarning by lazy { ContextCompat.getColor(this, R.color.md_warning) }
    private val cError by lazy { ContextCompat.getColor(this, R.color.md_error) }
    private val cOnErrorContainer by lazy { ContextCompat.getColor(this, R.color.md_on_error_container) }
    private val cErrorContainer by lazy { ContextCompat.getColor(this, R.color.md_error_container) }
    private val cOnPrimary by lazy { ContextCompat.getColor(this, R.color.md_on_primary) }

    override fun onCreate(savedInstanceState: Bundle?) {
        appDatabase = AppDatabase.getInstance(applicationContext)
        settingsRepository = SettingsRepository(appDatabase)
        settingsCache = SettingsCache(settingsRepository)
        historyRepository = HistoryRepository(appDatabase)
        startupPrefs = StartupPrefsCache(applicationContext)
        val legacyPrefs = getSharedPreferences(
            LegacyPrefsMigrator.LEGACY_PREFS_NAME,
            MODE_PRIVATE
        )
        AppCompatDelegate.setDefaultNightMode(
            LegacyPrefsMigrator.themeForStartup(legacyPrefs, startupPrefs)
        )
        startupPrefs.languageTag()?.let { cached ->
            AppCompatDelegate.setApplicationLocales(localesFor(cached.ifBlank { null }))
        }
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        updaterController = UpdaterController(this)
        val frameworkLocale = frameworkLanguageTag()
        startupJob = lifecycleScope.launch(Dispatchers.IO) {
            runCatching { LauncherIconManager.reconcile(applicationContext) }
            runCatching {
                LegacyPrefsMigrator.migrateIfNeeded(
                    appDatabase,
                    legacyPrefs,
                    frameworkLocale
                )
            }
            settingsCache.load()
            val theme = settingsCache.get(SettingsSchema.THEME_MODE)
            val language = settingsCache.get(SettingsSchema.LANGUAGE_TAG)
            withContext(Dispatchers.Main) {
                startupPrefs.setThemeMode(theme)
                startupPrefs.setLanguageTag(language)
                syncStoredLanguage()
                if (AppCompatDelegate.getDefaultNightMode() != theme) {
                    AppCompatDelegate.setDefaultNightMode(theme)
                }
            }
        }
        val lightBars = resources.getBoolean(R.bool.light_system_bars)
        WindowInsetsControllerCompat(window, b.root).apply {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        mover = DataMover(this)
        ShizukuShell.initialize(this)
        migrationViewModel = ViewModelProvider(this)[MigrationViewModel::class.java]
        awaitingNotificationPermission =
            savedInstanceState?.getBoolean(STATE_AWAITING_NOTIFICATION_PERMISSION) == true
        pendingSavedState = savedInstanceState
        isMigrating = migrationViewModel.isMigrating
        isRestoring =
            migrationViewModel.restore.value is MigrationViewModel.RestoreState.Running
        if (!isMigrating && !isRestoring) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { MigrationCacheCleaner.cleanup(applicationContext.cacheDir) }
            }
        }

        setupListeners()
        setupBackNavigation()
        updateUi()
        refreshAccessState()
        setupObservers()
        restoreSelection()
    }

    override fun onStart() {
        super.onStart()
        val (nextState, shouldCount) = ForegroundLaunchPolicy.onStart(
            foregroundLaunchState,
            System.currentTimeMillis()
        )
        foregroundLaunchState = nextState
        if (shouldCount) {
            val previousJob = launchCountJob
            launchCountJob = lifecycleScope.launch(Dispatchers.IO) {
                previousJob?.join()
                runCatching {
                    SupportPromptStore.recordLaunch(this@MainActivity, System.currentTimeMillis())
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updaterController?.onResume()
    }

    override fun onStop() {
        super.onStop()
        foregroundLaunchState = ForegroundLaunchPolicy.onStop(
            foregroundLaunchState,
            System.currentTimeMillis()
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCREEN, currentScreen)
        outState.putBoolean(STATE_EXT_FROM_RESULT, extensionsFromResult)
        outState.putBoolean(STATE_SWITCH_TABS, b.screenReview.switchTabs.isChecked)
        outState.putBoolean(STATE_SWITCH_EXTENSIONS, b.screenReview.switchExtensions.isChecked)
        outState.putBoolean(STATE_SWITCH_ACCOUNT, b.screenReview.switchAccount.isChecked)
        outState.putBoolean(STATE_ACCOUNT_CHOICE_SET, userAccountChoice != null)
        outState.putLong(STATE_HAPTIC_FINISHED, lastResultHapticAt)
        outState.putLong(STATE_FINISHED_SHOWN_AT, lastFinishedShownAt)
        outState.putBoolean(STATE_RECOVERY_CHECKED, recoveryChecked)
        outState.putBoolean(
            STATE_AWAITING_NOTIFICATION_PERMISSION,
            awaitingNotificationPermission
        )
    }

    override fun onDestroy() {
        preflightJob?.cancel()
        extensionJob?.cancel()
        accessJob?.cancel()
        restorePrepJob?.cancel()
        tickerJob?.cancel()
        if (::b.isInitialized) b.screenProgress.txtLog.removeCallbacks(logFlushRunnable)
        updaterController?.onDestroy()
        updaterController = null
        ShizukuShell.release()
        super.onDestroy()
    }

    private fun setupObservers() {
        if (observersStarted) return
        observersStarted = true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    migrationViewModel.migration.collect { state ->
                        if (!selectionRestored) return@collect
                        when (state) {
                            is MigrationViewModel.MigrationState.Running -> renderRunning(state)
                            is MigrationViewModel.MigrationState.Finished -> renderFinished(state)
                            MigrationViewModel.MigrationState.Idle -> Unit
                        }
                    }
                }
                launch {
                    migrationViewModel.restore.collect { state ->
                        if (!selectionRestored) return@collect
                        when (state) {
                            is MigrationViewModel.RestoreState.Running -> renderRestoreRunning(state)
                            is MigrationViewModel.RestoreState.Finished -> renderRestoreFinished(state)
                            MigrationViewModel.RestoreState.Idle -> renderRestoreIdle()
                        }
                    }
                }
            }
        }
    }

    private fun syncFromViewModel() {
        when (val state = migrationViewModel.migration.value) {
            is MigrationViewModel.MigrationState.Running -> renderRunning(state)
            is MigrationViewModel.MigrationState.Finished -> renderFinished(state)
            MigrationViewModel.MigrationState.Idle -> Unit
        }
        when (val state = migrationViewModel.restore.value) {
            is MigrationViewModel.RestoreState.Running -> renderRestoreRunning(state)
            is MigrationViewModel.RestoreState.Finished -> renderRestoreFinished(state)
            MigrationViewModel.RestoreState.Idle -> renderRestoreIdle()
        }
    }

    // ---------------------------------------------------------------------
    // Navigation
    // ---------------------------------------------------------------------

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isMigrating || isRestoring -> toast(getString(R.string.do_not_close))
                    currentScreen == SCREEN_EXTENSIONS -> showExtensionsBack()
                    currentScreen == SCREEN_REVIEW -> showScreen(SCREEN_HOME, forward = false)
                    currentScreen == SCREEN_RESULT -> showHome()
                    currentScreen == SCREEN_PROGRESS -> toast(getString(R.string.do_not_close))
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun animationsEnabled(): Boolean {
        val scaleOn = runCatching {
            Settings.Global.getFloat(
                contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) > 0f
        }.getOrDefault(true)
        return scaleOn && runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    }

    private fun showScreen(index: Int, forward: Boolean = true) {
        if (index == currentScreen) return
        if (!animationsEnabled()) {
            b.screenFlipper.inAnimation = null
            b.screenFlipper.outAnimation = null
        } else {
            b.screenFlipper.setInAnimation(
                this,
                if (forward) R.anim.screen_enter else R.anim.screen_enter_back
            )
            b.screenFlipper.setOutAnimation(
                this,
                if (forward) R.anim.screen_exit else R.anim.screen_exit_back
            )
        }
        b.screenFlipper.displayedChild = index
        currentScreen = index
        if (index == SCREEN_RESULT) animateResultEntrance() else resetResultEntrance()
    }

    private fun resetResultEntrance() {
        val seal = b.screenResult.resultShape
        val title = b.screenResult.txtResultTitle
        seal.animate().cancel()
        title.animate().cancel()
        seal.alpha = 1f
        seal.scaleX = 1f
        seal.scaleY = 1f
        seal.rotation = 0f
        title.alpha = 1f
    }

    private fun animateResultEntrance() {
        if (!animationsEnabled()) {
            resetResultEntrance()
            return
        }
        val seal = b.screenResult.resultShape
        val title = b.screenResult.txtResultTitle
        seal.animate().cancel()
        title.animate().cancel()
        seal.alpha = 0f
        seal.scaleX = 0.78f
        seal.scaleY = 0.78f
        seal.rotation = -8f
        seal.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .rotation(0f)
            .setStartDelay(30L)
            .setDuration(520L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
        title.alpha = 0f
        title.animate()
            .alpha(1f)
            .setStartDelay(170L)
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun showHome() {
        if (isMigrating || isRestoring) {
            toast(getString(R.string.do_not_close))
            return
        }
        extensionPreview = null
        migratedSource = null
        migratedTarget = null
        migrationViewModel.clearFinished()
        lastFinishedShownAt = 0L
        b.screenResult.txtResultDesc.text = ""
        renderWarnings(emptyList())
        showScreen(SCREEN_HOME, forward = false)
        refreshAccessState()
    }

    private fun showHomeMenu() {
        val popup = PopupMenu(this, b.screenHome.btnHomeSettings)
        popup.menuInflater.inflate(R.menu.menu_home, popup.menu)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new -> {
                    showHome()
                    true
                }
                R.id.action_options -> {
                    if (sourceBrowser == null || targetBrowser == null) {
                        toast(getString(R.string.error_select_both))
                    } else {
                        openReview()
                    }
                    true
                }
                R.id.action_history -> {
                    showHistory()
                    true
                }
                R.id.action_settings -> {
                    showSettings()
                    true
                }
                R.id.action_help -> {
                    showHelp()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showHistory() {
        lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) {
                runCatching { historyRepository.recent(5) }.getOrDefault(emptyList())
            }
            if (isFinishing || isDestroyed) return@launch
            val message = if (entries.isEmpty()) {
                getString(R.string.history_empty)
            } else {
                fun describe(record: HistoryRecord): String {
                    val success = record.rawLegacy == null &&
                        record.status == HistoryStatus.COMPLETE
                    if (record.rawLegacy != null || record.errorCode == "LEGACY" || record.route == "LEGACY") {
                        val stamp = record.legacyStamp.ifBlank {
                            SimpleDateFormat("d MMM · HH:mm", Locale.getDefault())
                                .format(Date(record.createdAt))
                        }
                        return getString(
                            R.string.history_legacy_item,
                            stamp,
                            historyStatusLabel(record.status)
                        )
                    }
                    val source = record.sourceLabel.ifBlank { record.sourcePackage }
                        .ifBlank { getString(R.string.not_available) }
                    val target = record.targetLabel.ifBlank { record.targetPackage }
                        .ifBlank { getString(R.string.not_available) }
                    val header = if (source.isBlank() && target.isBlank()) {
                        localizeCoreText(record.summary)
                    } else {
                        getString(
                            R.string.history_item,
                            source,
                            target,
                            historyStatusLabel(record.status)
                        )
                    }
                    val stamp = record.legacyStamp.ifBlank {
                        SimpleDateFormat("d MMM · HH:mm", Locale.getDefault())
                            .format(Date(record.createdAt))
                    }
                    val summary = if (!success && record.errorCode.isNotBlank() &&
                        record.errorCode != "OK" && record.errorCode != "PARTIAL"
                    ) {
                        "\n" + getString(R.string.history_code, record.errorCode.take(60))
                    } else {
                        ""
                    }
                    return "$header\n$stamp$summary"
                }

                val successful = entries.filter {
                    it.rawLegacy == null && it.status == HistoryStatus.COMPLETE
                }
                val needsAttention = entries.filterNot {
                    it.rawLegacy == null && it.status == HistoryStatus.COMPLETE
                }
                buildList {
                    if (successful.isNotEmpty()) {
                        add(
                            getString(R.string.history_section_successful) + "\n" +
                                successful.joinToString("\n\n") { describe(it) }
                        )
                    }
                    if (needsAttention.isNotEmpty()) {
                        add(
                            getString(R.string.history_section_other) + "\n" +
                                needsAttention.joinToString("\n\n") { describe(it) }
                        )
                    }
                }.joinToString("\n\n")
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.history_title)
                .setMessage(message)
                .setPositiveButton(R.string.close, null)
                .show()
        }
    }

    private fun historyStatusLabel(status: HistoryStatus): String = when (status) {
        HistoryStatus.COMPLETE -> getString(R.string.history_complete)
        HistoryStatus.PARTIAL -> getString(R.string.history_partial)
        HistoryStatus.FAILED -> getString(R.string.history_failed)
        HistoryStatus.CANCELLED -> getString(R.string.history_cancelled)
        HistoryStatus.UNKNOWN -> getString(R.string.history_unknown)
    }

    private fun saveHistory(
        result: MigrationResult,
        options: MigrationOptions,
        log: List<String>,
        createdAt: Long
    ) {
        val source = migratedSource ?: return
        val target = migratedTarget ?: return
        val sourceEngine = source.engine
        val targetEngine = target.engine
        val mode = TransferMode.forEngines(sourceEngine, targetEngine)
        val route = TransferRouter.route(
            sourceEngine,
            targetEngine,
            sourceAdapterId = BrowserCatalog.adapterIdFor(source.packageName)
        ).route.name
        val status = when (result) {
            is MigrationResult.Success -> HistoryStatus.COMPLETE
            is MigrationResult.Partial -> HistoryStatus.PARTIAL
            else -> HistoryStatus.FAILED
        }
        val errorCode = when (result) {
            is MigrationResult.Success -> "OK"
            is MigrationResult.Partial -> "PARTIAL"
            else -> "FAILED"
        }
        val summary = when (result) {
            is MigrationResult.Success -> result.summary
            is MigrationResult.Partial -> result.message
            is MigrationResult.Failure -> result.error
            is MigrationResult.Progress -> ""
        }
        val selectedCategories = buildList {
            if (options.includeHistory) add(TransferCategory.HISTORY.name)
            if (options.includeBookmarks) add(TransferCategory.BOOKMARKS.name)
            if (options.includePasswords) add(TransferCategory.PASSWORDS.name)
            if (options.includeCookies) add(TransferCategory.COOKIES.name)
            if (options.includeOpenTabs) add(TransferCategory.OPEN_TABS.name)
            if (options.includeExtensions) add(TransferCategory.EXTENSIONS.name)
            if (options.copyFirefoxAccount &&
                sourceEngine == EngineKind.GECKO &&
                targetEngine == EngineKind.GECKO
            ) {
                add(TransferCategory.FIREFOX_ACCOUNT.name)
            }
        }
        val extensionDecisions = extensionPreview?.report?.decisions
            ?.map { decision ->
                val included = options.includeExtensions &&
                    decision.eligible &&
                    options.isExtensionSelected(decision.extension.id)
                HistoryExtensionDecision(
                    extensionId = decision.extension.id,
                    name = decision.extension.name,
                    decision = if (included) "INCLUDE" else "SKIP",
                    reason = "${decision.action.name}: ${decision.reason}"
                )
            }
            .orEmpty()
        val record = HistoryRecord(
            createdAt = createdAt,
            sourcePackage = source.packageName,
            sourceLabel = source.label,
            sourceEngine = sourceEngine.name,
            targetPackage = target.packageName,
            targetLabel = target.label,
            targetEngine = targetEngine.name,
            route = route,
            mode = mode.name,
            selectedCategories = selectedCategories,
            extensionDecisions = extensionDecisions,
            status = status,
            errorCode = errorCode,
            summary = summary,
            safeLog = log.joinToString("\n")
        )
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { historyRepository.insert(record) }
        }
    }

    private fun showHelp() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.help_title)
            .setMessage(getString(R.string.help_body) + "\n\n" + getString(R.string.account_help_body))
            .setPositiveButton(R.string.account_help_ok, null)
            .show()
    }

    private fun showAccountHelp() {
        val state = sourceAccount
        val target = targetBrowser
        val protected = state?.secureOnly == true || state?.secureFallback == true
        val body = when {
            state == null -> getString(R.string.account_unknown)
            state.secureOnly ->
                getString(R.string.account_secure) + "\n\n" + getString(R.string.account_help_body)
            state.secureFallback ->
                getString(R.string.account_note_fallback) + "\n\n" + getString(R.string.account_help_body)
            state.found && state.email != null -> getString(R.string.account_found, state.email)
            state.found -> getString(R.string.account_found_no_email)
            else -> getString(R.string.account_missing)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (protected) R.string.account_help_title else R.string.account_title)
            .setMessage(body)
            .setPositiveButton(R.string.close, null)
        if (state?.found == true && target != null) {
            dialog.setNeutralButton(
                getString(R.string.account_help_open_app, target.label)
            ) { _, _ -> openTargetBrowser() }
        }
        dialog.show()
    }

    private fun showExtensionsBack() {
        showScreen(
            if (extensionsFromResult) SCREEN_RESULT else SCREEN_REVIEW,
            forward = false
        )
    }

    // ---------------------------------------------------------------------
    // Setup and browser selection
    // ---------------------------------------------------------------------

    private fun setupListeners() {
        b.screenHome.btnHomeSettings.setOnClickListener {
            haptic(it)
            showHomeMenu()
        }
        b.screenHome.cardAccount.setOnClickListener {
            haptic(it)
            showAccountHelp()
        }
        b.screenHome.cardSource.setOnClickListener {
            haptic(it)
            showBrowserPicker(isSource = true)
        }
        b.screenHome.cardTarget.setOnClickListener {
            haptic(it)
            showBrowserPicker(isSource = false)
        }
        b.screenHome.btnSwap.setOnClickListener {
            haptic(it, HapticFeedbackConstants.CLOCK_TICK)
            swapBrowsers()
        }
        b.screenHome.btnReview.setOnClickListener {
            if (it.isEnabled) confirmHaptic(it)
            openReview()
        }
        b.screenHome.btnAccess.setOnClickListener {
            haptic(it)
            requestAccess()
        }
        b.screenHome.btnHistory.setOnClickListener {
            haptic(it)
            showHistory()
        }

        b.screenReview.btnReviewBack.setOnClickListener {
            haptic(it)
            showScreen(SCREEN_HOME, forward = false)
        }
        b.screenReview.btnReviewCancel.setOnClickListener {
            haptic(it)
            showScreen(SCREEN_HOME, forward = false)
        }
        b.screenReview.btnStart.setOnClickListener {
            if (it.isEnabled) confirmHaptic(it)
            startMigrationWithNotificationPermission()
        }
        b.screenReview.btnAccountHelp.setOnClickListener {
            haptic(it)
            showAccountHelp()
        }
        b.screenReview.rowOpenTabs.setOnClickListener {
            b.screenReview.switchTabs.isChecked = !b.screenReview.switchTabs.isChecked
            haptic(it, HapticFeedbackConstants.CLOCK_TICK)
        }
        b.screenReview.switchTabs.setOnClickListener {
            haptic(it, HapticFeedbackConstants.CLOCK_TICK)
        }
        b.screenReview.rowExtensions.setOnClickListener {
            if (b.screenReview.switchExtensions.isEnabled) {
                b.screenReview.switchExtensions.isChecked =
                    !b.screenReview.switchExtensions.isChecked
                haptic(it, HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        b.screenReview.switchExtensions.setOnClickListener {
            haptic(it, HapticFeedbackConstants.CLOCK_TICK)
        }
        b.screenReview.rowReviewAccount.setOnClickListener {
            if (b.screenReview.switchAccount.isEnabled) {
                b.screenReview.switchAccount.isChecked =
                    !b.screenReview.switchAccount.isChecked
                userAccountChoice = b.screenReview.switchAccount.isChecked
                haptic(it, HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        b.screenReview.switchAccount.setOnClickListener {
            userAccountChoice = b.screenReview.switchAccount.isChecked
            haptic(it, HapticFeedbackConstants.CLOCK_TICK)
        }

        b.screenProgress.btnToggleLog.setOnClickListener {
            haptic(it)
            toggleLog()
        }

        b.screenResult.btnViewExtensions.setOnClickListener {
            if (it.isEnabled) haptic(it)
            openExtensions()
        }
        b.screenResult.btnOpenTarget.setOnClickListener {
            if (it.isEnabled) haptic(it)
            openTargetBrowser()
        }
        b.screenResult.btnResultLog.setOnClickListener {
            haptic(it)
            showLogDialog()
        }
        b.screenResult.btnCopyLog.setOnClickListener {
            haptic(it)
            copyLogToClipboard()
        }
        b.screenResult.btnRestore.setOnClickListener {
            if (it.isEnabled) haptic(it)
            showRestoreDialog()
        }
        b.screenResult.btnNewMigration.setOnClickListener {
            if (it.isEnabled) haptic(it)
            showHome()
        }
        b.screenResult.btnRetry.setOnClickListener {
            if (it.isEnabled) haptic(it)
            migratedSource?.let { sourceBrowser = it }
            migratedTarget?.let { targetBrowser = it }
            saveSelection()
            clearPreflight()
            userAccountChoice = null
            migrationViewModel.clearFinished()
            lastFinishedShownAt = 0L
            updateUi()
            openReview()
        }
        b.screenResult.btnShareReport.setOnClickListener {
            haptic(it)
            shareReport()
        }
        b.screenExtensions.btnExtensionsBack.setOnClickListener {
            haptic(it)
            showExtensionsBack()
        }
        b.screenExtensions.btnExtMore.setOnClickListener {
            haptic(it)
            extensionVisibleCount =
                minOf(extensionVisibleCount + EXTENSION_PAGE_SIZE, EXTENSIONS_MAX)
            renderExtensions()
        }
    }

    private fun restoreSelection() {
        lifecycleScope.launch {
            startupJob?.join()
            val browsers = withContext(Dispatchers.IO) {
                BrowserCatalog.installed(this@MainActivity)
            }
            if (isFinishing || isDestroyed) return@launch
            installedBrowsers = browsers
            applyRestoredSelection()
            val saved = pendingSavedState
            pendingSavedState = null
            if (saved != null) {
                extensionsFromResult = saved.getBoolean(STATE_EXT_FROM_RESULT, false)
                b.screenReview.switchTabs.isChecked = saved.getBoolean(STATE_SWITCH_TABS, true)
                b.screenReview.switchExtensions.isChecked =
                    saved.getBoolean(STATE_SWITCH_EXTENSIONS, true)
                if (saved.getBoolean(STATE_ACCOUNT_CHOICE_SET, false)) {
                    userAccountChoice = saved.getBoolean(STATE_SWITCH_ACCOUNT, true)
                }
                lastResultHapticAt = saved.getLong(STATE_HAPTIC_FINISHED, 0L)
                lastFinishedShownAt = saved.getLong(STATE_FINISHED_SHOWN_AT, 0L)
                recoveryChecked = saved.getBoolean(STATE_RECOVERY_CHECKED, false)
            }
            selectionRestored = true
            updateUi()
            syncFromViewModel()
            restoreSavedScreen(saved)
            maybeCheckInterruptedTransfer()
        }
    }

    private fun maybeCheckInterruptedTransfer() {
        if (recoveryChecked || isMigrating || isRestoring) return
        recoveryChecked = true
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { mover.inspectJournal() }.getOrNull()
            }
            if (isFinishing || isDestroyed) return@launch
            val prompt = RecoveryPolicy.promptFor(snapshot) ?: return@launch
            if (!isMigrating && !isRestoring && !recoverySheetShowing && !supportPromptShowing) {
                showRecoverySheet(prompt)
            }
        }
    }

    private fun showRecoverySheet(prompt: RecoveryPolicy.Prompt) {
        val binding = SheetRecoveryBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(binding.root)
        binding.txtRecoveryDetail.text = getString(
            R.string.recovery_detail,
            prompt.targetLabel,
            prompt.engine,
            prompt.backupPath
        )
        binding.btnRecoveryRestore.setOnClickListener {
            dialog.dismiss()
            restoreBackup(prompt.backupPath)
            toast(getString(R.string.restoring))
        }
        binding.btnRecoveryArchive.setOnClickListener {
            dialog.dismiss()
            lifecycleScope.launch {
                val ok = mover.archiveRecoveryJournal()
                toast(
                    getString(
                        if (ok) R.string.recovery_archive_done
                        else R.string.recovery_archive_failed
                    )
                )
            }
        }
        binding.btnRecoveryLater.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { recoverySheetShowing = false }
        recoverySheetShowing = true
        dialog.show()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun restoreSavedScreen(saved: Bundle?) {
        val savedScreen = saved?.getInt(STATE_SCREEN, SCREEN_HOME) ?: SCREEN_HOME
        val migration = migrationViewModel.migration.value
        when {
            migration is MigrationViewModel.MigrationState.Running -> Unit
            migration is MigrationViewModel.MigrationState.Finished -> {
                if (savedScreen == SCREEN_EXTENSIONS && extensionsFromResult) {
                    openExtensions()
                }
            }
            savedScreen == SCREEN_REVIEW && sourceBrowser != null && targetBrowser != null -> {
                showScreen(SCREEN_REVIEW, forward = false)
                loadPreflight()
            }
            savedScreen == SCREEN_EXTENSIONS -> {
                showScreen(SCREEN_EXTENSIONS, forward = false)
                loadExtensionsOnly()
            }
        }
    }

    private fun applyRestoredSelection() {
        val savedSource = readSetting(SettingsSchema.SOURCE_PACKAGE)
        val savedTarget = readSetting(SettingsSchema.TARGET_PACKAGE)

        sourceBrowser = savedSource.takeIf { it.isNotBlank() }?.let { pkg ->
            installedBrowsers.firstOrNull { it.packageName == pkg && it.canBeSource }
        }
        targetBrowser = savedTarget.takeIf { it.isNotBlank() }?.let { pkg ->
            installedBrowsers.firstOrNull { it.packageName == pkg && it.canBeTarget }
        }

        if (sourceBrowser == null) sourceBrowser = installedBrowsers.firstOrNull { it.canBeSource }
        if (targetBrowser == null || targetBrowser?.packageName == sourceBrowser?.packageName) {
            targetBrowser = installedBrowsers.firstOrNull {
                it.packageName != sourceBrowser?.packageName && it.canBeTarget
            }
        }
        saveSelection()
    }

    private fun saveSelection() {
        writeSetting(SettingsSchema.SOURCE_PACKAGE, sourceBrowser?.packageName.orEmpty())
        writeSetting(SettingsSchema.TARGET_PACKAGE, targetBrowser?.packageName.orEmpty())
    }

    private fun <T> readSetting(spec: SettingSpec<T>): T =
        runCatching { settingsCache.get(spec) }.getOrDefault(spec.defaultValue)

    private fun <T> writeSetting(spec: SettingSpec<T>, value: T) {
        settingsCache.put(spec, value)
    }

    private fun selectBrowser(isSource: Boolean, browser: InstalledBrowser): Boolean {
        val other = if (isSource) targetBrowser else sourceBrowser
        if (other?.packageName == browser.packageName) {
            toast(getString(R.string.same_browser))
            return false
        }
        if (!BrowserCatalog.canSelectBrowser(browser.engine, isSource)) {
            val message = if (!isSource && browser.engine == EngineKind.WEBVIEW) {
                R.string.error_webview_target
            } else {
                R.string.not_supported_browser
            }
            toast(getString(message))
            return false
        }
        if (isSource) sourceBrowser = browser else targetBrowser = browser
        userAccountChoice = null
        saveSelection()
        clearPreflight()
        updateUi()
        return true
    }

    private fun swapBrowsers() {
        if (isMigrating || isRestoring) return
        val source = sourceBrowser
        val target = targetBrowser
        if ((target != null && !target.canBeSource) || (source != null && !source.canBeTarget)) {
            toast(getString(R.string.error_webview_target))
            return
        }
        sourceBrowser = target
        targetBrowser = source
        userAccountChoice = null
        saveSelection()
        clearPreflight()
        updateUi()
        val swap = b.screenHome.btnSwap
        swap.animate().cancel()
        if (animationsEnabled()) {
            swapTurns = (swapTurns + 1) % 2
            swap.animate()
                .rotation(swapTurns * 180f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            swapTurns = 0
            swap.rotation = 0f
        }
    }

    private fun clearPreflight() {
        preflightJob?.cancel()
        extensionJob?.cancel()
        sourceAccount = null
        targetAccount = null
        extensionPreview = null
        b.screenReview.rowReviewAccount.visibility = View.GONE
        b.screenReview.txtReviewAccountNote.visibility = View.GONE
        b.screenReview.txtExtensionsCount.text = getString(R.string.move_extensions_desc)
        b.screenReview.btnAccountHelp.visibility = View.GONE
    }

    private fun updateUi() {
        renderBrowserCard(sourceBrowser, isSource = true)
        renderBrowserCard(targetBrowser, isSource = false)

        val source = sourceBrowser
        val target = targetBrowser
        val validPair = source != null && target != null &&
            source.packageName != target.packageName &&
            source.canBeSource && target.canBeTarget

        b.screenHome.btnReview.isEnabled = validPair
        b.screenHome.btnReview.alpha = if (validPair) 1f else 0.5f
        updateStartButton()
        updateRoute()
        updateReviewRoute()

        val geckoPair = sourceBrowser?.engine == EngineKind.GECKO &&
            targetBrowser?.engine == EngineKind.GECKO
        b.screenHome.cardAccount.visibility = if (geckoPair) View.VISIBLE else View.GONE
        b.screenReview.rowReviewAccount.visibility = if (geckoPair) View.VISIBLE else View.GONE
        b.screenReview.txtReviewAccountNote.visibility = if (geckoPair) View.VISIBLE else View.GONE
        if (geckoPair) {
            updateAccountUi()
        } else {
            b.screenHome.txtHomeAccountDesc.text = getString(R.string.account_not_applicable)
            b.screenReview.txtReviewAccountDesc.text = getString(R.string.account_not_applicable)
            b.screenReview.switchAccount.isChecked = false
            b.screenReview.switchAccount.isEnabled = false
            b.screenReview.btnAccountHelp.visibility = View.GONE
        }
        updateExtensionCount()
    }

    /**
     * The account toggle is only meaningful after the source shared_prefs have
     * been inspected. Keep Start disabled until that preflight finishes so a
     * quick tap cannot silently skip the Firefox Account copy.
     */
    private fun updateStartButton() {
        val source = sourceBrowser
        val target = targetBrowser
        val validPair = source != null && target != null &&
            source.packageName != target.packageName &&
            source.canBeSource && target.canBeTarget
        val geckoPair = source?.engine == EngineKind.GECKO &&
            target?.engine == EngineKind.GECKO
        val preflightReady = !geckoPair || sourceAccount != null
        val enabled = validPair && preflightReady && !isMigrating && !isRestoring
        b.screenReview.btnStart.isEnabled = enabled
        b.screenReview.btnStart.alpha = if (enabled) 1f else 0.55f
    }

    private fun updateReviewRoute() {
        val source = sourceBrowser
        val target = targetBrowser
        b.screenReview.txtReviewSource.text =
            source?.label ?: getString(R.string.no_browser_selected)
        b.screenReview.txtReviewTarget.text =
            target?.label ?: getString(R.string.no_browser_selected)
        b.screenReview.txtReviewSourceMeta.text =
            source?.let { engineLabel(it.engine) } ?: getString(R.string.choose_source)
        b.screenReview.txtReviewTargetMeta.text =
            target?.let { engineLabel(it.engine) } ?: getString(R.string.choose_target)
        val route = b.screenReview.txtReviewRoute
        val desc = b.screenReview.txtReviewRouteDesc
        when {
            source == null || target == null -> {
                route.text = getString(R.string.route_pick_both)
                desc.text = getString(R.string.review_subtitle)
            }
            source.packageName == target.packageName -> {
                route.text = getString(R.string.same_browser)
                desc.text = getString(R.string.route_pick_both)
            }
            source.engine == EngineKind.WEBVIEW -> {
                route.text = getString(R.string.route_webview_source)
                desc.text = getString(
                    R.string.route_summary, source.label, target.label
                )
            }
            source.engine == target.engine -> {
                route.text = getString(R.string.route_same)
                desc.text = getString(
                    R.string.route_summary, source.label, target.label
                )
            }
            else -> {
                route.text = getString(R.string.route_cross)
                desc.text = getString(
                    R.string.route_summary,
                    engineLabel(source.engine),
                    engineLabel(target.engine)
                )
            }
        }
    }

    private fun renderBrowserCard(browser: InstalledBrowser?, isSource: Boolean) {
        val label = if (isSource) b.screenHome.txtSourceLabel else b.screenHome.txtTargetLabel
        val meta = if (isSource) b.screenHome.txtSourceMeta else b.screenHome.txtTargetMeta
        val image = if (isSource) b.screenHome.imgSourceIcon else b.screenHome.imgTargetIcon
        val frame = if (isSource) b.screenHome.sourceIconFrame else b.screenHome.targetIconFrame
        val card = if (isSource) b.screenHome.cardSource else b.screenHome.cardTarget
        image.contentDescription = null

        if (browser == null) {
            label.text = getString(R.string.no_browser_selected)
            meta.text = getString(
                if (isSource) R.string.choose_source else R.string.choose_target
            )
            image.setImageResource(R.drawable.ic_browser)
            image.imageTintList = ColorStateList.valueOf(cPrimary)
            frame.backgroundTintList = null
            card.contentDescription = cardDescription(isSource, label.text, meta.text)
        } else {
            val icon = browser.icon
            if (icon != null) {
                image.setImageDrawable(icon)
                image.imageTintList = null
            } else {
                image.setImageResource(R.drawable.ic_browser)
                image.imageTintList = ColorStateList.valueOf(cPrimary)
            }
            label.text = browser.label
            meta.text = getString(
                R.string.route_summary,
                engineLabel(browser.engine),
                browser.packageName
            )
            frame.backgroundTintList = null
            card.contentDescription = cardDescription(isSource, label.text, meta.text)
        }
    }

    private fun cardDescription(isSource: Boolean, label: CharSequence, meta: CharSequence): String {
        val role = getString(if (isSource) R.string.source else R.string.target)
        return "$role: $label. $meta. ${getString(R.string.tap_to_change)}"
    }

    private fun updateRoute() {
        val source = sourceBrowser
        val target = targetBrowser
        val card = b.screenHome.cardRoute
        val icon = b.screenHome.imgRoute

        when {
            source == null || target == null -> {
                b.screenHome.txtRoute.text = getString(R.string.route_pick_both)
                b.screenHome.txtRouteDesc.text = getString(R.string.home_lede)
                card.setCardBackgroundColor(cSurfaceHigh)
                b.screenHome.txtRoute.setTextColor(cOnSurface)
                b.screenHome.txtRouteDesc.setTextColor(cOnSurfaceVariant)
                icon.imageTintList = ColorStateList.valueOf(cOnSurfaceVariant)
            }
            source.packageName == target.packageName -> {
                b.screenHome.txtRoute.text = getString(R.string.same_browser)
                b.screenHome.txtRouteDesc.text = getString(R.string.route_pick_both)
                card.setCardBackgroundColor(cSurfaceHigh)
                b.screenHome.txtRoute.setTextColor(cError)
                b.screenHome.txtRouteDesc.setTextColor(cOnSurfaceVariant)
                icon.imageTintList = ColorStateList.valueOf(cError)
            }
            source.engine == EngineKind.UNKNOWN || target.engine == EngineKind.UNKNOWN -> {
                b.screenHome.txtRoute.text = getString(R.string.engine_unknown)
                b.screenHome.txtRouteDesc.text = getString(R.string.route_cross)
                card.setCardBackgroundColor(cTertiaryContainer)
                b.screenHome.txtRoute.setTextColor(cOnTertiaryContainer)
                b.screenHome.txtRouteDesc.setTextColor(cOnTertiaryContainer)
                icon.imageTintList = ColorStateList.valueOf(cOnTertiaryContainer)
            }
            source.engine == EngineKind.WEBVIEW -> {
                b.screenHome.txtRoute.text = getString(R.string.route_webview_source)
                b.screenHome.txtRouteDesc.text = getString(
                    R.string.route_summary,
                    engineLabel(source.engine),
                    engineLabel(target.engine)
                )
                card.setCardBackgroundColor(cSecondaryContainer)
                b.screenHome.txtRoute.setTextColor(cOnSecondaryContainer)
                b.screenHome.txtRouteDesc.setTextColor(cOnSecondaryContainer)
                icon.imageTintList = ColorStateList.valueOf(cOnSecondaryContainer)
            }
            source.engine == target.engine -> {
                b.screenHome.txtRoute.text = getString(R.string.route_same)
                b.screenHome.txtRouteDesc.text = engineLabel(source.engine)
                card.setCardBackgroundColor(cPrimaryContainer)
                b.screenHome.txtRoute.setTextColor(cOnPrimaryContainer)
                b.screenHome.txtRouteDesc.setTextColor(cOnPrimaryContainer)
                icon.imageTintList = ColorStateList.valueOf(cOnPrimaryContainer)
            }
            else -> {
                b.screenHome.txtRoute.text = getString(R.string.route_cross)
                b.screenHome.txtRouteDesc.text = getString(
                    R.string.route_summary,
                    engineLabel(source.engine),
                    engineLabel(target.engine)
                )
                card.setCardBackgroundColor(cTertiaryContainer)
                b.screenHome.txtRoute.setTextColor(cOnTertiaryContainer)
                b.screenHome.txtRouteDesc.setTextColor(cOnTertiaryContainer)
                icon.imageTintList = ColorStateList.valueOf(cOnTertiaryContainer)
            }
        }
    }

    private fun engineLabel(engine: EngineKind): String = when (engine) {
        EngineKind.GECKO -> getString(R.string.engine_gecko)
        EngineKind.CHROMIUM -> getString(R.string.engine_chromium)
        EngineKind.WEBVIEW -> getString(R.string.engine_webview)
        EngineKind.UNKNOWN -> getString(R.string.engine_unknown)
    }

    private fun engineLabel(type: BrowserType): String = when (type) {
        BrowserType.GECKO -> getString(R.string.engine_gecko)
        BrowserType.CHROMIUM -> getString(R.string.engine_chromium)
        BrowserType.UNKNOWN -> getString(R.string.engine_unknown)
    }

    // ---------------------------------------------------------------------
    // Browser picker
    // ---------------------------------------------------------------------

    private fun showBrowserPicker(isSource: Boolean) {
        val binding = SheetBrowserPickerBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(binding.root)
        binding.txtPickerTitle.text = getString(
            if (isSource) R.string.choose_source else R.string.choose_target
        )

        val selected = if (isSource) sourceBrowser else targetBrowser
        val adapter = BrowserPickerAdapter(isSource, selected?.packageName) { browser ->
            if (selectBrowser(isSource, browser)) dialog.dismiss()
        }
        binding.layoutBrowserList.layoutManager = LinearLayoutManager(this)
        binding.layoutBrowserList.adapter = adapter
        binding.layoutBrowserList.itemAnimator = null

        val candidates = installedBrowsers.filter {
            if (isSource) it.canBeSource else it.canBeTarget
        }

        fun applyFilter(query: String) {
            val q = query.trim().lowercase(Locale.ROOT)
            val filtered = if (q.isEmpty()) {
                candidates
            } else {
                candidates.filter { browser ->
                    browser.label.lowercase(Locale.ROOT).contains(q) ||
                        browser.packageName.lowercase(Locale.ROOT).contains(q) ||
                        engineLabel(browser.engine).lowercase(Locale.ROOT).contains(q)
                }
            }
            adapter.submit(filtered)
            val empty = filtered.isEmpty()
            binding.txtBrowserListEmpty.visibility = if (empty) View.VISIBLE else View.GONE
            binding.layoutBrowserList.visibility = if (empty) View.GONE else View.VISIBLE
            if (empty) {
                binding.txtBrowserListEmpty.text = getString(
                    if (installedBrowsers.isEmpty()) {
                        R.string.no_installed_browsers
                    } else {
                        R.string.no_browsers_match
                    }
                )
            }
        }
        applyFilter("")

        var searchJob: Job? = null
        binding.etBrowserSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchJob?.cancel()
                val query = s?.toString().orEmpty()
                searchJob = lifecycleScope.launch {
                    delay(160)
                    if (dialog.isShowing) applyFilter(query)
                }
            }
        })
        dialog.setOnDismissListener { searchJob?.cancel() }

        binding.btnAddCustom.setOnClickListener {
            haptic(it)
            val pkg = binding.etCustomPackage.text?.toString()?.trim().orEmpty()
            if (!PackageValidator.isValid(pkg)) {
                binding.etCustomPackage.error = getString(R.string.package_not_installed)
                return@setOnClickListener
            }
            lifecycleScope.launch {
                val browser = withContext(Dispatchers.IO) {
                    if (!BrowserCatalog.isInstalled(this@MainActivity, pkg)) {
                        null
                    } else {
                        BrowserCatalog.findByPackage(
                            this@MainActivity,
                            pkg,
                            includeGenericWebView = isSource
                        )
                    }
                }
                if (!dialog.isShowing) return@launch
                if (browser == null) {
                    binding.etCustomPackage.error =
                        getString(R.string.package_not_installed)
                } else if (!BrowserCatalog.canSelectBrowser(browser.engine, isSource)) {
                    binding.etCustomPackage.error = getString(
                        if (!isSource && browser.engine == EngineKind.WEBVIEW) {
                            R.string.error_webview_target
                        } else {
                            R.string.not_supported_browser
                        }
                    )
                } else if (selectBrowser(isSource, browser)) {
                    dialog.dismiss()
                }
            }
        }
        binding.btnCancelPicker.setOnClickListener {
            haptic(it)
            dialog.dismiss()
        }

        dialog.show()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private inner class BrowserPickerAdapter(
        private val isSource: Boolean,
        private val selectedPkg: String?,
        private val onPick: (InstalledBrowser) -> Unit
    ) : RecyclerView.Adapter<BrowserPickerAdapter.VH>() {
        private var items: List<InstalledBrowser> = emptyList()

        fun submit(list: List<InstalledBrowser>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemBrowserBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val browser = items[position]
            val item = holder.item
            item.txtBrowserName.text = browser.label
            item.txtBrowserPackage.text = browser.packageName
            item.txtBrowserEngine.text = engineLabel(browser.engine)
            val chipColor = when (browser.engine) {
                EngineKind.GECKO -> cTertiaryContainer
                EngineKind.CHROMIUM -> cPrimaryContainer
                EngineKind.WEBVIEW -> cSecondaryContainer
                EngineKind.UNKNOWN -> cSurfaceHigh
            }
            val chipTextColor = when (browser.engine) {
                EngineKind.GECKO -> cOnTertiaryContainer
                EngineKind.CHROMIUM -> cOnPrimaryContainer
                EngineKind.WEBVIEW -> cOnSecondaryContainer
                EngineKind.UNKNOWN -> cOnSurfaceVariant
            }
            item.txtBrowserEngine.backgroundTintList = ColorStateList.valueOf(chipColor)
            item.txtBrowserEngine.setTextColor(chipTextColor)
            val icon = browser.icon
            if (icon != null) {
                item.imgBrowserIcon.setImageDrawable(icon)
                item.imgBrowserIcon.imageTintList = null
            } else {
                item.imgBrowserIcon.setImageResource(R.drawable.ic_browser)
                item.imgBrowserIcon.imageTintList = ColorStateList.valueOf(cPrimary)
            }
            val isSelected = browser.packageName == selectedPkg
            item.imgBrowserCheck.visibility = if (isSelected) View.VISIBLE else View.GONE
            item.root.isSelected = isSelected
            item.root.contentDescription = browser.label + ", " + browser.packageName + ", " +
                engineLabel(browser.engine) + ", " +
                getString(if (isSelected) R.string.browser_selected else R.string.tap_to_choose)
            item.root.setOnClickListener {
                haptic(it)
                onPick(browser)
            }
        }

        inner class VH(val item: ItemBrowserBinding) : RecyclerView.ViewHolder(item.root)
    }

    // ---------------------------------------------------------------------
    // Access
    // ---------------------------------------------------------------------

    private fun refreshAccessState(force: Boolean = false) {
        accessJob?.cancel()
        accessJob = lifecycleScope.launch {
            if (isFinishing || isDestroyed) return@launch
            refreshAccessNow(force)
        }
    }

    private suspend fun refreshAccessNow(force: Boolean = false): Pair<Boolean, String> {
        if (force) RootHelper.invalidateRootCache()
        val mode = withContext(Dispatchers.IO) { RootHelper.accessMode() }
        lastAccessMode = mode
        val root = mode == RootHelper.AccessMode.SU_ROOT ||
            mode == RootHelper.AccessMode.SHIZUKU_ROOT
        val label = accessLabelFor(mode)
        hasPrivilegedAccess = root
        accessLabelText = label
        updateAccessUi(root, label)
        return root to label
    }

    private fun accessLabelFor(mode: RootHelper.AccessMode): String = when (mode) {
        RootHelper.AccessMode.SU_ROOT -> getString(R.string.access_label_root)
        RootHelper.AccessMode.SHIZUKU_ROOT -> getString(R.string.access_label_shizuku_root)
        RootHelper.AccessMode.SHIZUKU_NO_PERMISSION ->
            getString(R.string.access_label_shizuku_permission)
        RootHelper.AccessMode.SHIZUKU_ADB -> getString(
            R.string.access_label_shizuku_adb,
            ShizukuShell.uid() ?: 2000
        )
        RootHelper.AccessMode.NONE -> getString(R.string.access_label_none)
    }

    private fun updateAccessUi(root: Boolean, label: String) {
        b.screenHome.txtAccessTitle.text = getString(
            if (root) R.string.access_ready else R.string.access_missing
        )
        b.screenHome.txtAccessDesc.text = label
        b.screenHome.dotAccess.backgroundTintList =
            ColorStateList.valueOf(if (root) cSuccess else cWarning)
        b.screenHome.btnAccess.visibility = if (root) View.GONE else View.VISIBLE
        b.screenHome.btnAccess.text = getString(
            if (ShizukuShell.installed()) R.string.action_request_shizuku
            else R.string.action_retry
        )
        b.screenReview.txtReviewAccess.text = getString(
            if (root) R.string.access_ready else R.string.access_missing
        )
        b.screenReview.txtReviewAccess.backgroundTintList = ColorStateList.valueOf(
            if (root) cPrimaryContainer else cErrorContainer
        )
        b.screenReview.txtReviewAccess.setTextColor(
            if (root) cOnPrimaryContainer else cOnErrorContainer
        )
    }

    private fun requestAccess() {
        if (ShizukuShell.installed()) {
            ShizukuShell.requestPermission { granted ->
                runOnUiThread {
                    if (!granted) {
                        toast(getString(R.string.shizuku_permission_denied))
                    }
                    lifecycleScope.launch {
                        val (root, _) = refreshAccessNow(force = true)
                        if (!root && ShizukuShell.installed()) {
                            toast(getString(R.string.shizuku_adb_warning))
                        }
                    }
                }
            }
        } else {
            lifecycleScope.launch {
                val (root, _) = refreshAccessNow(force = true)
                if (!root) toast(getString(R.string.root_request_hint))
            }
        }
    }

    // ---------------------------------------------------------------------
    // Review and preflight
    // ---------------------------------------------------------------------

    private fun openReview() {
        val source = sourceBrowser
        val target = targetBrowser
        if (source == null || target == null) {
            toast(getString(R.string.error_select_both))
            return
        }
        if (source.packageName == target.packageName) {
            toast(getString(R.string.error_same))
            return
        }
        if (!source.canBeSource || !target.canBeTarget) {
            toast(getString(R.string.error_webview_target))
            return
        }
        if (!hasPrivilegedAccess) {
            toast(getString(R.string.error_root))
            refreshAccessState(force = true)
            return
        }
        loadPreflight()
        showScreen(SCREEN_REVIEW)
    }

    private fun loadPreflight() {
        preflightJob?.cancel()
        clearPreflight()
        b.screenReview.btnStart.isEnabled = false
        b.screenReview.btnStart.alpha = 0.55f

        val source = sourceBrowser ?: return
        val target = targetBrowser ?: return
        val geckoPair = source.engine == EngineKind.GECKO && target.engine == EngineKind.GECKO
        if (geckoPair) {
            b.screenReview.rowReviewAccount.visibility = View.VISIBLE
            b.screenReview.txtReviewAccountNote.visibility = View.VISIBLE
            b.screenReview.txtReviewAccountNote.text = getString(R.string.account_note_release)
            b.screenReview.txtReviewAccountDesc.text = getString(R.string.account_checking)
            b.screenReview.switchAccount.isEnabled = false
            b.screenReview.switchAccount.isChecked = false
        }

        preflightJob = lifecycleScope.launch {
            try {
                val inspection = withContext(Dispatchers.IO) {
                    val sourceState = if (geckoPair) {
                        try {
                            FirefoxAccountInspector.inspect(source.packageName)
                        } catch (_: Exception) {
                            FirefoxAccountState()
                        }
                    } else {
                        null
                    }
                    val targetState = if (geckoPair) {
                        try {
                            FirefoxAccountInspector.inspect(target.packageName)
                        } catch (_: Exception) {
                            FirefoxAccountState()
                        }
                    } else {
                        null
                    }
                    val preview = try {
                        BrowserInspector.extensions(
                            source.packageName,
                            source.engine,
                            target.packageName,
                            target.engine
                        )
                    } catch (e: Exception) {
                        BrowserInspector.ExtensionPreview(null, e.message)
                    }
                    Triple(sourceState, targetState, preview)
                }
                if (isActive && currentPairIs(source, target)) {
                    if (geckoPair) {
                        sourceAccount = inspection.first
                        targetAccount = inspection.second
                        updateAccountUi()
                    }
                    extensionPreview = inspection.third
                    updateExtensionCount()
                    if (currentScreen == SCREEN_EXTENSIONS) renderExtensions()
                }
            } finally {
                if (isActive && currentPairIs(source, target)) {
                    updateStartButton()
                }
            }
        }
    }

    private fun currentPairIs(source: InstalledBrowser, target: InstalledBrowser): Boolean =
        sourceBrowser?.packageName == source.packageName &&
            targetBrowser?.packageName == target.packageName

    private fun updateAccountUi() {
        val source = sourceBrowser ?: return
        val target = targetBrowser ?: return
        if (source.engine != EngineKind.GECKO || target.engine != EngineKind.GECKO) return

        val state = sourceAccount
        val canCopy = state?.canTransfer == true
        val secure = state?.secureOnly == true
        val found = state?.found == true
        val email = state?.email

        val description = when {
            state == null -> getString(R.string.account_unknown)
            secure -> getString(R.string.account_secure)
            !found -> getString(R.string.account_missing)
            email != null -> getString(R.string.account_found, email)
            else -> getString(R.string.account_found_no_email)
        }
        val targetNote = if (found && targetAccount?.found != true) {
            " · " + getString(R.string.account_target_missing)
        } else {
            ""
        }

        b.screenHome.cardAccount.visibility = View.VISIBLE
        b.screenHome.txtHomeAccountTitle.text = getString(R.string.account_title)
        b.screenHome.txtHomeAccountDesc.text = description + targetNote
        b.screenHome.imgHomeAccountState.setImageResource(
            when {
                secure -> R.drawable.ic_lock
                found -> R.drawable.ic_check
                else -> R.drawable.ic_account
            }
        )
        b.screenHome.imgHomeAccountState.imageTintList = ColorStateList.valueOf(
            if (found) cSuccess else cOnSurfaceVariant
        )

        b.screenReview.rowReviewAccount.visibility = View.VISIBLE
        b.screenReview.txtReviewAccountDesc.text = description + targetNote
        b.screenReview.switchAccount.isEnabled = canCopy
        b.screenReview.switchAccount.isChecked = if (canCopy) {
            userAccountChoice ?: true
        } else {
            false
        }
        b.screenReview.txtReviewAccountNote.visibility = View.VISIBLE
        b.screenReview.txtReviewAccountNote.text = getString(
            when {
                secure -> R.string.account_note_secure
                state?.secureFallback == true -> R.string.account_note_fallback
                else -> R.string.account_note_release
            }
        )
        b.screenReview.btnAccountHelp.visibility =
            if (secure || state?.secureFallback == true) View.VISIBLE else View.GONE
        b.screenReview.btnAccountHelp.text = getString(R.string.account_help_learn)
    }

    private fun updateExtensionCount() {
        val preview = extensionPreview
        val report = preview?.report
        b.screenReview.txtExtensionsCount.text = when {
            report != null -> getString(R.string.extensions_source_count, report.source.size) +
                " · " + getString(R.string.extensions_matched, report.matched.size)
            preview?.warning != null -> extensionWarningText(preview.warning)
            else -> getString(R.string.move_extensions_desc)
        }
        updateResultExtensionButtons()
    }

    private fun extensionWarningText(warning: String?): String = when {
        warning.isNullOrBlank() -> ""
        warning.contains("Unknown browser engine", ignoreCase = true) ->
            getString(R.string.extensions_warning_unknown_engine)
        warning.contains("Source profile", ignoreCase = true) ->
            getString(R.string.extensions_warning_source_missing)
        else -> localizeCoreText(warning)
    }

    private fun localizedResultError(error: String): String {
        val text = error.trim()
        val localized = localizeCoreText(text)
        return when {
            text.contains("Root access is required", ignoreCase = true) ->
                getString(R.string.error_root)
            text.contains("Could not determine the browser engine", ignoreCase = true) ->
                getString(R.string.error_engine_unknown)
            text.startsWith("Failed (exit=") -> getString(R.string.error_script_failed)
            else -> localized.take(300)
        }
    }

    /**
     * Parses stable core message IDs from English technical text and renders
     * them in the active locale. Unknown text passes through unchanged.
     */
    private fun localizeCoreText(raw: String): String {
        if (raw.isBlank()) return raw
        val segments = CoreMessages.parse(raw)
        if (segments.none { it is CoreSegment.Message }) return raw
        return buildString {
            for (segment in segments) {
                when (segment) {
                    is CoreSegment.Text -> append(segment.text)
                    is CoreSegment.Message -> append(renderCoreMessage(segment))
                }
            }
        }
    }

    private fun renderCoreMessage(message: CoreSegment.Message): String {
        val args = message.args
        if (message.id == CoreMessageId.BACKUP_NOTE) {
            return getString(R.string.result_backup_saved)
        }
        if (message.id == CoreMessageId.COOKIES_IMPORTED &&
            args.size >= 8 &&
            args[2].isBlank()
        ) {
            return getString(
                R.string.core_cookies_imported_plain,
                args[0],
                args[1]
            )
        }
        val res = coreMessageRes(message.id)
        return try {
            if (args.isEmpty()) {
                getString(res)
            } else {
                val formatArgs: Array<Any> = args.map { it as Any }.toTypedArray()
                getString(res, *formatArgs)
            }
        } catch (_: Exception) {
            message.fallback
        }
    }

    // ---------------------------------------------------------------------
    // Migration
    // ---------------------------------------------------------------------

    private fun startMigrationWithNotificationPermission() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission && !startupPrefs.notificationPermissionPrompted()) {
            startupPrefs.setNotificationPermissionPrompted()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.notification_permission_title)
                .setMessage(R.string.notification_permission_message)
                .setPositiveButton(R.string.notification_permission_allow) { _, _ ->
                    // Granting a runtime permission can kill the app process. Never
                    // start the migration until the ActivityResult has resolved.
                    awaitingNotificationPermission = true
                    notificationPermissionLauncher.launch(
                        Manifest.permission.POST_NOTIFICATIONS
                    )
                }
                .setNegativeButton(R.string.notification_permission_skip) { _, _ ->
                    awaitingNotificationPermission = false
                    startMigration()
                }
                .setOnCancelListener {
                    awaitingNotificationPermission = false
                    startMigration()
                }
                .show()
            return
        }
        startMigration()
    }

    private fun startMigration() {
        if (isMigrating || isRestoring || migrationViewModel.isMigrating) return
        awaitingNotificationPermission = false
        if (migrationViewModel.restore.value is MigrationViewModel.RestoreState.Running) return
        val source = sourceBrowser
        val target = targetBrowser
        if (source == null || target == null) {
            toast(getString(R.string.error_select_both))
            return
        }
        if (source.packageName == target.packageName) {
            toast(getString(R.string.error_same))
            return
        }
        if (!source.canBeSource || !target.canBeTarget) {
            toast(getString(R.string.error_webview_target))
            return
        }
        if (!hasPrivilegedAccess) {
            toast(getString(R.string.error_root))
            refreshAccessState(force = true)
            return
        }
        if (!BrowserCatalog.isInstalled(this, source.packageName) ||
            !BrowserCatalog.isInstalled(this, target.packageName)
        ) {
            toast(getString(R.string.error_not_installed))
            return
        }
        if (source.engine == EngineKind.GECKO && target.engine == EngineKind.GECKO &&
            sourceAccount == null
        ) {
            toast(getString(R.string.account_unknown))
            loadPreflight()
            return
        }

        preflightJob?.cancel()
        extensionJob?.cancel()
        extensionPreview = null

        val options = MigrationOptions(
            copyFirefoxAccount = source.engine == EngineKind.GECKO &&
                target.engine == EngineKind.GECKO &&
                b.screenReview.switchAccount.isChecked &&
                sourceAccount?.canTransfer == true,
            includeExtensions = b.screenReview.switchExtensions.isChecked,
            includeOpenTabs = b.screenReview.switchTabs.isChecked
        )

        migratedSource = source
        migratedTarget = target
        migrationStartedAt = System.currentTimeMillis()
        isMigrating = true
        lastFinishedShownAt = 0L
        renderedPercent = -1
        renderedPhase = ""
        renderedDetail = ""
        lastVmLogCount = 0
        resetProgress()
        updateStartButton()
        showScreen(SCREEN_PROGRESS)
        migrationViewModel.start(source.packageName, target.packageName, options)
        if (migrationViewModel.isMigrating) resumeTicker()
    }

    private fun resetProgress() {
        b.screenProgress.txtLog.removeCallbacks(logFlushRunnable)
        logFlushScheduled = false
        logBuilder.clear()
        b.screenProgress.txtLog.text = ""
        b.screenProgress.scrollLog.visibility = View.GONE
        b.screenProgress.btnToggleLog.text = getString(R.string.log_show)
        b.screenProgress.progressBar.setProgressCompat(0, false)
        b.screenProgress.txtProgressPercent.text = getString(R.string.progress_percent, 0)
        b.screenProgress.txtProgressPhase.text = getString(R.string.progress_preparing)
        lastStepText = getString(R.string.progress_step, 1, 8)
        b.screenProgress.txtProgressStep.text = lastStepText
        b.screenProgress.txtProgressStep.visibility = View.VISIBLE
        b.screenProgress.txtProgressDetail.text = getString(R.string.progress_subtitle)
    }

    private fun renderRunning(state: MigrationViewModel.MigrationState.Running) {
        isMigrating = true
        migratedSource = installedBrowsers.firstOrNull { it.packageName == state.sourcePkg }
            ?: migratedSource
        migratedTarget = installedBrowsers.firstOrNull { it.packageName == state.targetPkg }
            ?: migratedTarget
        migrationStartedAt = state.startedAt
        updateStartButton()
        if (currentScreen != SCREEN_PROGRESS) {
            renderedPercent = -1
            renderedPhase = ""
            renderedDetail = ""
            lastVmLogCount = 0
            resetProgress()
            showScreen(SCREEN_PROGRESS)
        }
        renderProgressState(state)
        resumeTicker()
    }

    private fun renderProgressState(state: MigrationViewModel.MigrationState.Running) {
        val percent = state.percent.coerceIn(0, 100)
        if (percent != renderedPercent) {
            renderedPercent = percent
            b.screenProgress.progressBar.setProgressCompat(percent, true)
            b.screenProgress.txtProgressPercent.text =
                getString(R.string.progress_percent, percent)
        }
        val phase = state.phaseName.ifBlank { getString(R.string.progress_writing) }
        if (phase != renderedPhase) {
            renderedPhase = phase
            b.screenProgress.txtProgressPhase.text = phase
        }
        val stepText = getString(
            R.string.progress_step,
            state.phase.coerceIn(0, 7) + 1,
            8
        )
        lastStepText = stepText
        b.screenProgress.txtProgressStep.visibility =
            if (state.phaseName.isBlank()) View.GONE else View.VISIBLE
        b.screenProgress.txtProgressStep.text = if (migrationStartedAt > 0) {
            stepText + " · " + formatDuration(
                (System.currentTimeMillis() - migrationStartedAt).coerceAtLeast(0)
            )
        } else {
            stepText
        }
        val detail = state.detail.trim().take(220)
        if (detail != renderedDetail) {
            renderedDetail = detail
            if (detail.isNotBlank()) {
                b.screenProgress.txtProgressDetail.text = detail
            }
        }
        appendNewLogLines(state.log)
    }

    private fun resumeTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = lifecycleScope.launch {
            while (isActive && isMigrating) {
                delay(1_000)
                if (isMigrating && currentScreen == SCREEN_PROGRESS &&
                    lastStepText.isNotBlank() && !isFinishing && !isDestroyed
                ) {
                    b.screenProgress.txtProgressStep.text = lastStepText + " · " +
                        formatDuration(
                            (System.currentTimeMillis() - migrationStartedAt).coerceAtLeast(0)
                        )
                }
            }
        }
    }

    private fun appendNewLogLines(lines: List<String>) {
        if (lastVmLogCount > lines.size) lastVmLogCount = 0
        if (lastVmLogCount < lines.size) {
            lines.subList(lastVmLogCount, lines.size).forEach { appendLogLine(it) }
            lastVmLogCount = lines.size
        }
    }

    private fun appendRestoreLines(lines: List<String>) {
        if (lastRestoreLogCount > lines.size) lastRestoreLogCount = 0
        if (lastRestoreLogCount < lines.size) {
            lines.subList(lastRestoreLogCount, lines.size).forEach { appendLogLine(it) }
            lastRestoreLogCount = lines.size
        }
    }

    private fun appendLogLine(line: String) {
        if (line.isBlank()) return
        val display = SafeLog.redactLine(line, 600)
        val color = when {
            display.contains("[ERR]") -> cError
            display.contains("[WARN]") -> cWarning
            display.contains("[OK]") -> cSuccess
            display.contains("PHASE") || display.contains("[INFO]") -> cPrimary
            else -> cOnSurfaceVariant
        }
        val start = logBuilder.length
        logBuilder.append(display).append('\n')
        logBuilder.setSpan(
            ForegroundColorSpan(color),
            start,
            start + display.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        if (logBuilder.length > 64_000) {
            logBuilder.delete(0, 16_000)
        }
        if (b.screenProgress.scrollLog.visibility == View.VISIBLE && !logFlushScheduled) {
            logFlushScheduled = true
            b.screenProgress.txtLog.postDelayed(logFlushRunnable, 100L)
        }
    }

    private fun flushLog() {
        if (isFinishing || isDestroyed) return
        b.screenProgress.txtLog.text = logBuilder
        if (b.screenProgress.scrollLog.visibility == View.VISIBLE) {
            b.screenProgress.scrollLog.post {
                b.screenProgress.scrollLog.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun renderFinished(state: MigrationViewModel.MigrationState.Finished) {
        isMigrating = false
        tickerJob?.cancel()
        migratedSource = installedBrowsers.firstOrNull { it.packageName == state.sourcePkg }
            ?: migratedSource
        migratedTarget = installedBrowsers.firstOrNull { it.packageName == state.targetPkg }
            ?: migratedTarget
        migrationStartedAt = state.startedAt
        updateStartButton()
        appendNewLogLines(state.log)
        val firstFinishedRender = lastFinishedShownAt != state.finishedAt
        if (firstFinishedRender) {
            lastFinishedShownAt = state.finishedAt
            if (migrationViewModel.claimHistorySave()) {
                saveHistory(state.result, state.options, state.log, state.finishedAt)
            }
        }
        showResult(state.result, (state.finishedAt - state.startedAt).coerceAtLeast(0L))
        if (lastResultHapticAt != state.finishedAt) {
            lastResultHapticAt = state.finishedAt
            val view = b.screenResult.resultShape
            when (state.result) {
                is MigrationResult.Failure -> rejectHaptic(view)
                is MigrationResult.Partial -> haptic(view, HapticFeedbackConstants.CLOCK_TICK)
                else -> confirmHaptic(view)
            }
        }
        if (extensionPreview == null) loadExtensionsOnly()
        if (firstFinishedRender) scheduleSupportPrompt(state)
    }

    private fun renderRestoreRunning(state: MigrationViewModel.RestoreState.Running) {
        isRestoring = true
        appendRestoreLines(state.log)
        applyRestoreUi()
        updateStartButton()
    }

    private fun renderRestoreFinished(state: MigrationViewModel.RestoreState.Finished) {
        isRestoring = false
        appendRestoreLines(state.log)
        applyRestoreUi()
        updateStartButton()
        if (migrationViewModel.claimRestoreResult()) {
            val view = b.screenResult.btnRestore
            if (state.ok) {
                confirmHaptic(view)
                toast(getString(R.string.restored))
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { mover.archiveRecoveryJournal() }
                }
            } else {
                rejectHaptic(view)
                toast(getString(R.string.restore_failed))
            }
        }
        migrationViewModel.consumeRestore()
    }

    private fun renderRestoreIdle() {
        val wasRestoring = isRestoring
        isRestoring = false
        lastRestoreLogCount = 0
        if (wasRestoring) {
            applyRestoreUi()
            updateStartButton()
        }
    }

    private fun applyRestoreUi() {
        if (!::b.isInitialized) return
        b.screenResult.btnRestore.isEnabled = !isRestoring && !isMigrating
        b.screenResult.btnRestore.text = getString(
            if (isRestoring) R.string.restoring else R.string.result_restore
        )
        b.screenResult.btnNewMigration.isEnabled = !isRestoring
        b.screenResult.btnRetry.isEnabled = !isRestoring
        b.screenResult.btnOpenTarget.isEnabled =
            !isRestoring && (migratedTarget ?: targetBrowser) != null
        if (isRestoring) {
            b.screenResult.btnViewExtensions.isEnabled = false
            b.screenResult.btnShareReport.isEnabled = false
        } else {
            updateResultExtensionButtons()
            b.screenResult.btnShareReport.isEnabled = extensionPreview?.report != null
        }
    }

    // ---------------------------------------------------------------------
    // Result
    // ---------------------------------------------------------------------

    private fun showResult(result: MigrationResult, elapsedMillis: Long) {
        val source = migratedSource ?: sourceBrowser
        val target = migratedTarget ?: targetBrowser
        val failure = result is MigrationResult.Failure

        val title = when {
            failure -> getString(R.string.result_failure)
            result is MigrationResult.Partial -> getString(R.string.result_partial)
            else -> getString(R.string.result_success)
        }
        b.screenResult.txtResultTitle.text = title

        val description = when (val r = result) {
            is MigrationResult.Success -> buildString {
                append(getString(R.string.result_success_desc))
                val summary = localizeCoreText(r.summary.trim())
                if (summary.isNotBlank() &&
                    !summary.equals("Migration successful!", ignoreCase = true)
                ) {
                    append("\n\n")
                    append(summary.take(900))
                }
            }
            is MigrationResult.Partial -> buildString {
                append(getString(R.string.result_partial_desc))
                append("\n\n")
                append(localizeCoreText(r.message))
                if (r.successItems.isNotEmpty()) {
                    append("\n\n")
                    append(r.successItems.joinToString("\n") { localizeCoreText(it) })
                }
                if (r.failedItems.isNotEmpty()) {
                    append("\n")
                    append(r.failedItems.joinToString("\n") { localizeCoreText(it) })
                }
            }
            is MigrationResult.Failure -> getString(R.string.result_failure_desc) +
                "\n\n" + localizedResultError(r.error)
            is MigrationResult.Progress -> getString(R.string.result_success_desc)
        }
        b.screenResult.txtResultDesc.text = description
        b.screenResult.txtResultRoute.text = if (source != null && target != null) {
            getString(R.string.result_route, source.label, target.label)
        } else {
            getString(R.string.route_pick_both)
        }
        b.screenResult.txtResultDuration.text = getString(
            R.string.result_duration,
            formatDuration(elapsedMillis)
        )

        applyResultShape(result)
        renderWarnings(warningsFor(result))

        b.screenResult.btnOpenTarget.text = if (target != null) {
            getString(R.string.result_open_target_with, target.label)
        } else {
            getString(R.string.result_open_target)
        }
        b.screenResult.btnRetry.visibility =
            if ((result is MigrationResult.Failure || result is MigrationResult.Partial) &&
                source != null && target != null
            ) View.VISIBLE else View.GONE
        applyRestoreUi()
        showScreen(SCREEN_RESULT)
        b.screenResult.txtResultTitle.post {
            if (!isFinishing && !isDestroyed) {
                b.screenResult.txtResultTitle.announceForAccessibility(title)
            }
        }
        updateResultBackupInfo()
    }

    private fun updateResultBackupInfo() {
        val expected = migratedTarget?.packageName ?: targetBrowser?.packageName ?: return
        lifecycleScope.launch {
            val backups = mover.listBackups()
            for ((path, _) in backups.take(5)) {
                if (backupTargetPackage(path) == expected) {
                    val current = b.screenResult.txtResultDesc.text.toString()
                    val line = getString(R.string.result_backup_saved)
                    if (!current.contains(line)) {
                        b.screenResult.txtResultDesc.text = current + "\n\n" + line
                    }
                    break
                }
            }
        }
    }

    private suspend fun backupTargetPackage(path: String): String? {
        val r = RootHelper.exec(
            "cat ${BrowserPaths.q("$path/manifest.txt")} 2>/dev/null"
        )
        if (!r.success) return null
        return r.stdout.lineSequence()
            .firstOrNull { it.startsWith("TARGET_PACKAGE=") }
            ?.substringAfter('=')?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun applyResultShape(result: MigrationResult) {
        val (shape, container, icon, iconTint) = when (result) {
            is MigrationResult.Success -> ResultVisual(
                MaterialShapes.SOFT_BURST,
                cPrimaryContainer,
                R.drawable.ic_check,
                cOnPrimaryContainer
            )
            is MigrationResult.Partial -> ResultVisual(
                MaterialShapes.SOFT_BURST,
                cTertiaryContainer,
                R.drawable.ic_warning,
                cOnTertiaryContainer
            )
            else -> ResultVisual(
                MaterialShapes.SOFT_BOOM,
                cErrorContainer,
                R.drawable.ic_error,
                cOnErrorContainer
            )
        }
        val drawable = MaterialShapes.createShapeDrawable(shape)
        drawable.paint.color = container
        b.screenResult.resultShape.background = drawable
        b.screenResult.imgResultIcon.setImageResource(icon)
        b.screenResult.imgResultIcon.imageTintList = ColorStateList.valueOf(iconTint)
    }

    private data class ResultVisual(
        val shape: androidx.graphics.shapes.RoundedPolygon,
        val container: Int,
        val icon: Int,
        val iconTint: Int
    )

    private fun warningsFor(result: MigrationResult): List<String> = when (val r = result) {
        is MigrationResult.Success -> r.warnings
        is MigrationResult.Partial -> buildList {
            addAll(r.failedItems)
            addAll(r.warnings)
        }
        is MigrationResult.Failure -> emptyList()
        is MigrationResult.Progress -> emptyList()
    }

    private var lastWarnings: List<String> = emptyList()
    private var warningsExpanded = false

    private fun renderWarnings(warnings: List<String>) {
        if (warnings != lastWarnings) {
            warningsExpanded = false
            lastWarnings = warnings
        }
        b.screenResult.btnWarningsMore.setOnClickListener {
            warningsExpanded = !warningsExpanded
            populateWarnings()
        }
        populateWarnings()
    }

    private fun populateWarnings() {
        val container = b.screenResult.layoutWarnings
        container.removeAllViews()
        val cleaned = lastWarnings
            .map { SafeLog.redactLine(localizeCoreText(it.trim()), 500) }
            .filter { it.isNotBlank() }
        if (cleaned.isEmpty()) {
            b.screenResult.cardWarnings.visibility = View.GONE
            b.screenResult.btnWarningsMore.visibility = View.GONE
            container.visibility = View.GONE
            return
        }
        val (technical, primary) = cleaned.partition { isTechnicalWarning(it) }
        val primaryGroups = LinkedHashMap<String, Int>()
        for (warning in primary) primaryGroups[warning] = (primaryGroups[warning] ?: 0) + 1
        val technicalGroups = LinkedHashMap<String, Int>()
        for (warning in technical) technicalGroups[warning] = (technicalGroups[warning] ?: 0) + 1

        b.screenResult.cardWarnings.visibility = View.VISIBLE
        container.visibility = View.VISIBLE
        val primaryLimit = if (warningsExpanded) Int.MAX_VALUE else PRIMARY_WARNING_LIMIT
        primaryGroups.entries.take(primaryLimit).forEach { (warning, count) ->
            val text = if (count > 1) {
                getString(R.string.result_warning_repeated, warning, count)
            } else {
                warning
            }
            addWarningRow(container, text)
        }
        if (warningsExpanded) {
            technicalGroups.entries.forEach { (warning, count) ->
                val detail = if (count > 1) {
                    getString(R.string.result_warning_repeated, warning, count)
                } else {
                    warning
                }
                addWarningRow(container, getString(R.string.result_technical_detail, detail))
            }
        }
        val remaining = (primaryGroups.size - minOf(primaryLimit, primaryGroups.size))
            .coerceAtLeast(0) + if (warningsExpanded) 0 else technicalGroups.size
        val button = b.screenResult.btnWarningsMore
        if (remaining > 0 || warningsExpanded) {
            button.visibility = View.VISIBLE
            button.setText(
                if (warningsExpanded) R.string.result_show_less_warnings
                else R.string.result_show_all_warnings
            )
        } else {
            button.visibility = View.GONE
        }
    }

    private fun addWarningRow(container: android.view.ViewGroup, text: String) {
        val item = ItemWarningBinding.inflate(layoutInflater, container, false)
        item.txtWarning.text = text.take(500)
        container.addView(item.root)
    }

    private fun isTechnicalWarning(text: String): Boolean =
        text.contains("/data/") || text.contains("/storage/") || text.contains("/sdcard/")

    private fun updateResultExtensionButtons() {
        val hasReport = extensionPreview?.report != null
        b.screenResult.btnViewExtensions.isEnabled = hasReport
        b.screenResult.btnViewExtensions.alpha = if (hasReport) 1f else 0.55f
        b.screenResult.btnShareReport.visibility =
            if (hasReport) View.VISIBLE else View.GONE
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return when {
            hours > 0 -> String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
            minutes > 0 -> String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
            else -> String.format(Locale.getDefault(), "%ds", seconds)
        }
    }

    private fun showLogDialog() {
        val text = logBuilder.toString().ifBlank { getString(R.string.progress_subtitle) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.log_title)
            .setMessage(text.takeLast(24_000))
            .setPositiveButton(R.string.close, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // Extensions
    // ---------------------------------------------------------------------

    private fun openExtensions() {
        extensionsFromResult = currentScreen == SCREEN_RESULT
        extensionVisibleCount = EXTENSION_PAGE_SIZE
        renderExtensions()
        showScreen(SCREEN_EXTENSIONS)
        if (extensionPreview == null) loadExtensionsOnly()
    }

    private fun loadExtensionsOnly() {
        val source = sourceBrowser ?: return
        val target = targetBrowser ?: return
        extensionJob?.cancel()
        extensionVisibleCount = EXTENSION_PAGE_SIZE
        extensionJob = lifecycleScope.launch {
            val preview = withContext(Dispatchers.IO) {
                try {
                    BrowserInspector.extensions(
                        source.packageName,
                        source.engine,
                        target.packageName,
                        target.engine
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    BrowserInspector.ExtensionPreview(null, e.message)
                }
            }
            if (isActive && currentPairIs(source, target)) {
                extensionPreview = preview
                updateExtensionCount()
                if (currentScreen == SCREEN_EXTENSIONS) renderExtensions()
            }
        }
    }

    private fun renderExtensions() {
        val container = b.screenExtensions.layoutExtensions
        container.removeAllViews()

        val preview = extensionPreview
        val report = preview?.report
        val sourceCount = report?.source?.size ?: 0
        val matchedCount = report?.matched?.size ?: 0
        b.screenExtensions.txtExtSource.text =
            getString(R.string.extensions_source_count, sourceCount)
        b.screenExtensions.txtExtMatched.text =
            getString(R.string.extensions_matched, matchedCount)

        if (report == null || report.source.isEmpty()) {
            b.screenExtensions.txtExtensionsEmpty.visibility = View.VISIBLE
            b.screenExtensions.txtExtensionsEmpty.text = preview?.warning?.let {
                extensionWarningText(it)
            } ?: getString(R.string.extensions_empty)
            b.screenExtensions.btnExtMore.visibility = View.GONE
            return
        }
        b.screenExtensions.txtExtensionsEmpty.visibility = View.GONE

        val targetType = targetBrowser?.engine
            ?.let { TransferCapabilities.toBrowserType(it) }
            ?: report.source.first().engine
        val matchById = report.matched.associate { it.first.id to it.second }
        val capped = report.source.take(EXTENSIONS_MAX)
        val visibleExtensions = capped.take(extensionVisibleCount.coerceAtLeast(EXTENSION_PAGE_SIZE))
        visibleExtensions.forEach { extension ->
            val item = ItemExtensionBinding.inflate(
                layoutInflater,
                container,
                false
            )
            item.txtExtName.text = extension.name
            item.txtExtMeta.text = buildList {
                if (extension.version.isNotBlank()) add("v${extension.version}")
                add(engineLabel(extension.engine))
                add(
                    if (extension.enabled) getString(R.string.extensions_enabled)
                    else getString(R.string.extensions_disabled)
                )
            }.joinToString(" · ")

            val match = matchById[extension.id]
            item.txtExtMatch.text = getString(
                if (match != null) R.string.extensions_matched_label
                else R.string.extensions_not_matched
            )
            item.txtExtMatch.backgroundTintList = ColorStateList.valueOf(
                if (match != null) cPrimaryContainer else cSurfaceHigh
            )
            item.txtExtMatch.setTextColor(
                if (match != null) cOnPrimaryContainer else cOnSurfaceVariant
            )

            if (extension.dataPaths.isNotEmpty()) {
                item.txtExtData.visibility = View.VISIBLE
                item.txtExtData.text = extension.dataPaths.take(3)
                    .joinToString("\n") { it.take(120) }
            }

            item.btnExtStore.setOnClickListener {
                openUrl(ExtensionMigrator.storeLink(extension.name, targetType))
            }
            container.addView(item.root)
        }
        val remaining = capped.size - visibleExtensions.size
        b.screenExtensions.btnExtMore.visibility =
            if (remaining > 0) View.VISIBLE else View.GONE
        if (remaining > 0) {
            b.screenExtensions.btnExtMore.text =
                getString(R.string.extensions_load_more, remaining)
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            toast(getString(R.string.not_available))
        }
    }

    private fun openTargetBrowser() {
        val target = migratedTarget ?: targetBrowser
        if (target == null) {
            toast(getString(R.string.error_select_both))
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(target.packageName)
        if (intent == null) {
            toast(getString(R.string.not_available))
            return
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            toast(getString(R.string.not_available))
        }
    }

    private fun shareReport() {
        val report = extensionPreview?.report ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/html"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_report_subject))
            putExtra(Intent.EXTRA_TEXT, report.html)
        }
        startActivity(Intent.createChooser(send, getString(R.string.result_share)))
    }

    // ---------------------------------------------------------------------
    // Settings, backups, language
    // ---------------------------------------------------------------------

    private fun showSettings() {
        val binding = SheetSettingsBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(binding.root)

        binding.txtVersion.text = getString(R.string.settings_version, versionName())
        binding.txtSettingsAccess.text = getString(
            if (hasPrivilegedAccess) R.string.access_ready else R.string.access_missing
        )
        binding.txtSettingsShizuku.text = accessLabelText
        binding.txtLanguageValue.text = languageLabel()
        binding.txtAppearanceValue.text = themeLabel()
        binding.txtAppIconValue.text = ""
        lifecycleScope.launch {
            val currentIcon = withContext(Dispatchers.IO) {
                LauncherIconManager.currentIcon(applicationContext)
            }
            if (!isFinishing && !isDestroyed) {
                binding.txtAppIconValue.text = iconCurrentLabel(currentIcon)
            }
        }

        binding.rowAppIcon.setOnClickListener {
            lifecycleScope.launch {
                val currentIcon = withContext(Dispatchers.IO) {
                    LauncherIconManager.currentIcon(applicationContext)
                }
                if (isFinishing || isDestroyed || !dialog.isShowing) return@launch
                showIconPickerDialog(currentIcon) {
                    lifecycleScope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            LauncherIconManager.currentIcon(applicationContext)
                        }
                        if (!isFinishing && !isDestroyed) {
                            binding.txtAppIconValue.text = iconCurrentLabel(updated)
                        }
                    }
                }
            }
        }
        binding.rowLanguage.setOnClickListener { showLanguageDialog() }
        binding.rowAppearance.setOnClickListener { showThemeDialog() }
        binding.rowSupportContribute.setOnClickListener {
            haptic(it)
            showSupportContributeDialog()
        }
        binding.rowDeveloper.setOnClickListener {
            haptic(it)
            showDeveloperDialog()
        }
        binding.btnCloseSettings.setOnClickListener { dialog.dismiss() }
        updaterController?.attachSettings(binding.settingsUpdaterContainer)
        dialog.setOnDismissListener { updaterController?.detachSettings() }
        binding.btnSettingsRefresh.setOnClickListener {
            lifecycleScope.launch {
                val (root, label) = refreshAccessNow(force = true)
                binding.txtSettingsAccess.text = getString(
                    if (root) R.string.access_ready else R.string.access_missing
                )
                binding.txtSettingsShizuku.text = label
            }
        }

        fun updateBackups() {
            val keep = backupKeep()
            binding.btnPruneBackups.text = getString(R.string.settings_prune_backups_keep, keep)
            lifecycleScope.launch {
                val backups = mover.listBackups()
                binding.txtSettingsBackups.text =
                    getString(R.string.settings_backups_count, backups.size)
                binding.btnDeleteBackups.isEnabled = backups.isNotEmpty()
                binding.btnPruneBackups.isEnabled = backups.size > keep
            }
        }
        updateBackups()

        renderTrestleImport(binding, TrestleImportState.Checking)
        binding.btnImportTrestle.setOnClickListener {
            renderTrestleImport(binding, TrestleImportState.Importing)
            lifecycleScope.launch {
                val state = TrestleImporter.importNow(this@MainActivity)
                if (dialog.isShowing) renderTrestleImport(binding, state)
                if (state is TrestleImportState.Success) {
                    toast(getString(R.string.trestle_import_done_toast))
                    updateBackups()
                } else if (state is TrestleImportState.Failed) {
                    toast(getString(R.string.trestle_import_failed_toast))
                }
            }
        }
        binding.btnSkipTrestle.setOnClickListener {
            lifecycleScope.launch {
                TrestleImporter.markSkipped(this@MainActivity)
                if (dialog.isShowing) {
                    renderTrestleImport(binding, TrestleImportState.Skipped)
                }
            }
        }

        binding.btnDeleteBackups.setOnClickListener {
            confirmDeleteBackups { updateBackups() }
        }
        binding.btnPruneBackups.setOnClickListener {
            confirmPruneBackups { updateBackups() }
        }
        binding.btnClearLogsTemp.isEnabled = !isMigrating && !isRestoring
        binding.btnClearLogsTemp.setOnClickListener {
            confirmClearLogsTemp()
        }

        dialog.show()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        lifecycleScope.launch {
            val state = TrestleImporter.inspect(this@MainActivity)
            if (dialog.isShowing) renderTrestleImport(binding, state)
        }
    }

    private fun renderTrestleImport(
        binding: SheetSettingsBinding,
        state: TrestleImportState
    ) {
        val button = binding.btnImportTrestle
        val skip = binding.btnSkipTrestle
        fun showButton(textRes: Int, enabled: Boolean = true) {
            button.visibility = View.VISIBLE
            button.isEnabled = enabled
            button.setText(textRes)
            skip.visibility = View.GONE
        }
        fun hideButtons() {
            button.visibility = View.GONE
            skip.visibility = View.GONE
        }
        when (state) {
            TrestleImportState.Checking -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_checking)
                hideButtons()
            }
            TrestleImportState.OldAppMissing -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_missing)
                hideButtons()
            }
            TrestleImportState.RootRequired -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_root)
                hideButtons()
            }
            TrestleImportState.Ready -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_ready)
                showButton(R.string.trestle_import_button)
                skip.visibility = View.VISIBLE
            }
            TrestleImportState.Importing -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_importing)
                showButton(R.string.trestle_import_button, enabled = false)
            }
            is TrestleImportState.Success -> {
                val s = state.summary
                val status = getString(
                    if (state.alreadyImported) {
                        R.string.trestle_status_success_repeat
                    } else {
                        R.string.trestle_status_success
                    },
                    s.settings,
                    s.history,
                    s.prefsHistory,
                    s.backupsAdopted
                ) + if (s.backupsSkipped > 0) {
                    getString(R.string.trestle_status_backups_skipped, s.backupsSkipped)
                } else {
                    ""
                }
                binding.txtTrestleStatus.text = status
                showButton(R.string.trestle_reimport_button)
            }
            is TrestleImportState.Failed -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_failed)
                showButton(R.string.trestle_retry_button)
            }
            TrestleImportState.Skipped -> {
                binding.txtTrestleStatus.setText(R.string.trestle_status_skipped)
                showButton(R.string.trestle_import_button)
            }
        }
    }

    private fun showSupportContributeDialog() {
        val actions: List<Pair<Int, () -> Unit>> = listOf(
            R.string.support_hub to { openExternalUrl(SupportLinks.SUPPORT_HUB_GECKORIUM) },
            R.string.github_repo to { openExternalUrl(SupportLinks.GITHUB_REPO) },
            R.string.report_bug to { showDiagnosticsDialog() },
            R.string.request_feature to { openExternalUrl(SupportLinks.featureRequestUrl()) },
            R.string.contribute_code to { openExternalUrl(SupportLinks.CONTRIBUTING) },
            R.string.telegram_channel to { openExternalUrl(SupportLinks.TELEGRAM_CHANNEL) },
            R.string.telegram_group to { openExternalUrl(SupportLinks.TELEGRAM_GROUP) },
            R.string.diagnostic_summary to { showDiagnosticsDialog() }
        )
        val labels = actions.map { getString(it.first) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_support_contribute)
            .setItems(labels) { _, which -> actions[which].second() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showDeveloperDialog() {
        val actions = listOf(
            R.string.developer_github to SupportLinks.DEVELOPER_GITHUB,
            R.string.developer_instagram to SupportLinks.DEVELOPER_INSTAGRAM,
            R.string.developer_x to SupportLinks.DEVELOPER_X,
            R.string.developer_telegram to SupportLinks.DEVELOPER_TELEGRAM
        )
        val labels = actions.map { getString(it.first) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_developer)
            .setItems(labels) { _, which -> openExternalUrl(actions[which].second) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showDiagnosticsDialog() {
        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) { buildDiagnosticInfo() }
            if (isFinishing || isDestroyed) return@launch
            val summary = DiagnosticSummary.render(info)
            val issueUrl = DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, info)
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.diagnostics_title)
                .setMessage(summary + "\n\n" + getString(R.string.diagnostics_note))
                .setPositiveButton(R.string.diagnostics_open_issue) { _, _ ->
                    openExternalUrl(issueUrl)
                }
                .setNeutralButton(R.string.diagnostics_copy) { _, _ ->
                    copyToClipboard(getString(R.string.diagnostics_clipboard_label), summary)
                    toast(getString(R.string.diagnostics_copied))
                }
                .setNegativeButton(R.string.close, null)
                .show()
        }
    }

    private fun buildDiagnosticInfo(): DiagnosticInfo {
        // Imported Trestle history rows carry LEGACY status/route markers and
        // no engine names. They describe the old app, not Geckorium, so skip
        // them when reporting the latest transfer for diagnostics.
        val recent = runCatching {
            historyRepository.recent(10).firstOrNull { record ->
                record.errorCode != "LEGACY" && record.route != "LEGACY"
            }
        }.getOrNull()
        val version = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName, PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            val name = info.versionName ?: getString(R.string.version_unknown)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            name to code
        }.getOrElse { getString(R.string.version_unknown) to 0L }
        return DiagnosticInfo(
            appVersionName = version.first,
            appVersionCode = version.second,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            androidSdk = Build.VERSION.SDK_INT,
            installMode = installModeFor(lastAccessMode),
            sourcePackage = recent?.sourcePackage.orEmpty(),
            sourceEngine = recent?.sourceEngine.orEmpty(),
            targetPackage = recent?.targetPackage.orEmpty(),
            targetEngine = recent?.targetEngine.orEmpty(),
            lastStatus = recent?.status?.name.orEmpty(),
            lastRoute = recent?.route.orEmpty(),
            selectedCategories = recent?.selectedCategories.orEmpty()
        )
    }

    private fun installModeFor(mode: RootHelper.AccessMode): InstallMode = when (mode) {
        RootHelper.AccessMode.SU_ROOT -> InstallMode.ROOT_SU
        RootHelper.AccessMode.SHIZUKU_ROOT -> InstallMode.SHIZUKU_ROOT
        RootHelper.AccessMode.SHIZUKU_ADB -> InstallMode.SHIZUKU_ADB
        RootHelper.AccessMode.SHIZUKU_NO_PERMISSION -> InstallMode.SHIZUKU_NO_PERMISSION
        RootHelper.AccessMode.NONE -> InstallMode.NONE
    }

    private fun openExternalUrl(url: String) {
        val target = url.trim()
        if (!target.startsWith("https://") || target.any { it.isWhitespace() }) {
            toast(getString(R.string.link_unavailable))
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            startActivity(intent)
        } catch (_: Exception) {
            copyToClipboard(getString(R.string.link_clipboard_label), target)
            toast(getString(R.string.link_fallback_copied))
        }
    }

    private fun shareSupportText() {
        val text = getString(R.string.support_prompt_share_text)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.support_prompt_share)))
        } catch (_: Exception) {
            copyToClipboard(getString(R.string.link_clipboard_label), text)
            toast(getString(R.string.support_prompt_share_failed))
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun scheduleSupportPrompt(state: MigrationViewModel.MigrationState.Finished) {
        val isSuccess = state.result is MigrationResult.Success
        val migrating = isMigrating
        val restoring = isRestoring
        val promptAlreadyShowing = supportPromptShowing
        val transferId = "${state.startedAt}_${state.finishedAt}"
        lifecycleScope.launch {
            val showPrompt = withContext(Dispatchers.IO) {
                launchCountJob?.join()
                if (isSuccess) {
                    runCatching {
                        SupportPromptStore.recordSuccessfulTransfer(
                            this@MainActivity,
                            transferId
                        )
                    }
                }
                if (promptAlreadyShowing) return@withContext false
                val data = runCatching { SupportPromptStore.read(this@MainActivity) }
                    .getOrNull() ?: return@withContext false
                val now = System.currentTimeMillis()
                val eligible = SupportPromptPolicy.shouldShow(
                    data = data,
                    nowMillis = now,
                    isSuccessResult = isSuccess,
                    isMigrating = migrating,
                    isRestoring = restoring
                )
                if (!eligible) return@withContext false
                runCatching {
                    SupportPromptStore.recordShown(this@MainActivity, now, versionName())
                }
                true
            }
            if (!showPrompt || isFinishing || isDestroyed) return@launch
            if (!supportPromptShowing) {
                supportPromptShowing = true
                showSupportPromptSheet()
            }
        }
    }

    private fun showSupportPromptSheet() {
        val binding = SheetSupportPromptBinding.inflate(layoutInflater)
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(binding.root)
        var skipSnoozeOnDismiss = false

        binding.btnSupportPromptMore.setOnClickListener {
            val expand = binding.groupSupportPromptMore.visibility != View.VISIBLE
            binding.groupSupportPromptMore.visibility = if (expand) View.VISIBLE else View.GONE
            binding.btnSupportPromptMore.setText(
                if (expand) R.string.support_prompt_less else R.string.support_prompt_more
            )
        }
        val open: (String) -> Unit = { url ->
            openExternalUrl(url)
            dialog.dismiss()
        }
        binding.btnSupportPromptSupport.setOnClickListener {
            open(SupportLinks.SUPPORT_HUB_GECKORIUM)
        }
        binding.btnSupportPromptStar.setOnClickListener { open(SupportLinks.GITHUB_REPO) }
        binding.btnSupportPromptShare.setOnClickListener {
            shareSupportText()
            dialog.dismiss()
        }
        binding.btnSupportPromptContribute.setOnClickListener {
            open(SupportLinks.CONTRIBUTING)
        }
        binding.btnSupportPromptBug.setOnClickListener {
            dialog.dismiss()
            lifecycleScope.launch {
                val info = withContext(Dispatchers.IO) { buildDiagnosticInfo() }
                if (!isFinishing && !isDestroyed) {
                    openExternalUrl(
                        DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, info)
                    )
                }
            }
        }
        binding.btnSupportPromptFeature.setOnClickListener {
            open(SupportLinks.featureRequestUrl())
        }
        binding.btnSupportPromptTelegram.setOnClickListener {
            open(SupportLinks.TELEGRAM_GROUP)
        }
        binding.btnSupportPromptNotNow.setOnClickListener { dialog.dismiss() }
        binding.btnSupportPromptNever.setOnClickListener {
            skipSnoozeOnDismiss = true
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    SupportPromptStore.recordDontShowAgain(this@MainActivity, System.currentTimeMillis())
                }
            }
            dialog.dismiss()
        }
        dialog.setOnDismissListener {
            supportPromptShowing = false
            if (!skipSnoozeOnDismiss) {
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        SupportPromptStore.recordSnooze(this@MainActivity, System.currentTimeMillis())
                    }
                }
            }
        }
        dialog.show()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun themeLabel(): String = when (
        AppCompatDelegate.getDefaultNightMode()
    ) {
        AppCompatDelegate.MODE_NIGHT_NO -> getString(R.string.settings_theme_light)
        AppCompatDelegate.MODE_NIGHT_YES -> getString(R.string.settings_theme_dark)
        else -> getString(R.string.settings_theme_system)
    }

    private fun iconLabelRes(icon: LauncherIcon): Int = when (icon) {
        LauncherIcon.BRIDGE -> R.string.icon_bridge
        LauncherIcon.GECKOTAB -> R.string.icon_geckotab
        LauncherIcon.DUALTONE -> R.string.icon_dualtone
        LauncherIcon.MONOGRAM -> R.string.icon_monogram
    }

    private fun iconOptionLabel(icon: LauncherIcon): String =
        if (icon == LauncherIcon.DEFAULT) {
            getString(R.string.icon_monogram_default)
        } else {
            getString(iconLabelRes(icon))
        }

    private fun iconCurrentLabel(icon: LauncherIcon): String = iconOptionLabel(icon)

    private fun showIconPickerDialog(current: LauncherIcon, onChanged: () -> Unit) {
        if (isMigrating || isRestoring) {
            toast(getString(R.string.icon_switch_blocked))
            return
        }
        val icons = LauncherIcon.values().toList()
        val labels = icons.map { iconOptionLabel(it) }.toTypedArray()
        val checked = icons.indexOf(current).coerceAtLeast(0)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_app_icon)
            .setSingleChoiceItems(labels, checked) { picker, which ->
                picker.dismiss()
                switchLauncherIcon(icons[which], onChanged)
            }
            .setNeutralButton(R.string.icon_reset_default) { _, _ ->
                switchLauncherIcon(LauncherIcon.DEFAULT, onChanged)
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.show()
        if (current == LauncherIcon.DEFAULT) {
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL)
                ?.visibility = View.GONE
        }
    }

    private fun switchLauncherIcon(icon: LauncherIcon, onChanged: () -> Unit) {
        if (isMigrating || isRestoring) {
            toast(getString(R.string.icon_switch_blocked))
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                LauncherIconManager.select(applicationContext, icon)
            }
            if (isFinishing || isDestroyed) return@launch
            if (!result.success) {
                toast(getString(R.string.icon_switch_failed))
                return@launch
            }
            onChanged()
            toast(getString(R.string.icon_switch_pending))
        }
    }

    private fun showThemeDialog() {
        val labels = arrayOf(
            getString(R.string.settings_theme_system),
            getString(R.string.settings_theme_light),
            getString(R.string.settings_theme_dark)
        )
        val modes = intArrayOf(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES
        )
        val checked = modes.indexOf(AppCompatDelegate.getDefaultNightMode()).let {
            if (it < 0) 0 else it
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_appearance)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                writeSetting(SettingsSchema.THEME_MODE, modes[which])
                startupPrefs.setThemeMode(modes[which])
                AppCompatDelegate.setDefaultNightMode(modes[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLanguageDialog() {
        val labels = arrayOf(
            getString(R.string.settings_language_system),
            getString(R.string.settings_language_en),
            getString(R.string.settings_language_tr)
        )
        val tags = arrayOf<String?>(null, "en", "tr")
        val current = currentLanguageTag()
        val checked = tags.indexOf(current).let { if (it < 0) 0 else it }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_language)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                applyLanguage(tags[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun applyLanguage(tag: String?) {
        writeSetting(SettingsSchema.LANGUAGE_TAG, tag.orEmpty())
        startupPrefs.setLanguageTag(tag.orEmpty())
        AppCompatDelegate.setApplicationLocales(localesFor(tag))
    }

    private fun localesFor(tag: String?): LocaleListCompat =
        if (tag.isNullOrBlank()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }

    private fun syncStoredLanguage() {
        val stored = readSetting(SettingsSchema.LANGUAGE_TAG)
        val current = frameworkLanguageTag().orEmpty()
        if (stored != current) {
            AppCompatDelegate.setApplicationLocales(
                localesFor(stored.ifBlank { null })
            )
        }
    }

    private fun frameworkLanguageTag(): String? {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return null
        return locales.toLanguageTags().substringBefore(',').substringBefore('-')
            .ifBlank { null }
    }

    private fun currentLanguageTag(): String? =
        readSetting(SettingsSchema.LANGUAGE_TAG)
            .lowercase()
            .substringBefore('-')
            .ifBlank { null }

    private fun languageLabel(): String = when (currentLanguageTag()) {
        "tr" -> getString(R.string.settings_language_tr)
        "en" -> getString(R.string.settings_language_en)
        else -> getString(R.string.settings_language_system)
    }

    private fun versionName(): String = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                packageName, PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        info.versionName ?: getString(R.string.version_unknown)
    } catch (_: Exception) {
        getString(R.string.version_unknown)
    }

    private fun confirmDeleteBackups(onDone: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_delete_backups)
            .setMessage(R.string.confirm_delete_backups_msg)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    val count = mover.clearBackups()
                    toast(
                        if (count > 0) getString(R.string.deleted_backups, count)
                        else getString(R.string.no_backup)
                    )
                    onDone?.invoke()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClearLogsTemp() {
        if (isMigrating || isRestoring || migrationViewModel.isMigrating) {
            toast(getString(R.string.do_not_close))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_clear_logs_temp)
            .setMessage(R.string.confirm_clear_logs_temp_msg)
            .setPositiveButton(R.string.clear_logs_temp) { _, _ ->
                lifecycleScope.launch {
                    val ok = mover.clearLogsAndTemp()
                    toast(
                        getString(
                            if (ok) R.string.logs_temp_cleared
                            else R.string.logs_temp_failed
                        )
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun backupKeep(): Int =
        readSetting(SettingsSchema.BACKUP_RETENTION)
            .coerceIn(
                SettingsSchema.BACKUP_RETENTION_MIN,
                SettingsSchema.BACKUP_RETENTION_MAX
            )

    private fun confirmPruneBackups(onDone: (() -> Unit)? = null) {
        val keep = backupKeep()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_prune_backups)
            .setMessage(getString(R.string.confirm_prune_backups_msg_keep, keep))
            .setPositiveButton(R.string.prune_backups) { _, _ ->
                lifecycleScope.launch {
                    val count = mover.pruneBackups(backupKeep())
                    toast(
                        if (count > 0) getString(R.string.pruned_backups, count)
                        else getString(R.string.no_backup)
                    )
                    onDone?.invoke()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showRestoreDialog() {
        if (isMigrating || isRestoring || migrationViewModel.isMigrating) return
        if (migrationViewModel.restore.value is MigrationViewModel.RestoreState.Running) return
        if (restorePrepJob?.isActive == true) return
        restorePrepJob = lifecycleScope.launch {
            val backups = mover.listBackups()
            if (isFinishing || isDestroyed) return@launch
            val latest = backups.firstOrNull()
            if (latest == null) {
                toast(getString(R.string.no_backup))
                return@launch
            }
            val manifestTarget = backupTargetPackage(latest.first)
            if (isFinishing || isDestroyed) return@launch
            val expected = migratedTarget?.packageName ?: targetBrowser?.packageName
            if (expected != null && !manifestTarget.isNullOrBlank() &&
                manifestTarget != expected
            ) {
                toast(getString(R.string.restore_wrong_target))
                return@launch
            }
            val detail = buildString {
                append(getString(R.string.restore_msg, latest.first))
                if (!manifestTarget.isNullOrBlank()) {
                    append("\n")
                    append(manifestTarget)
                    append(" · ")
                    append(latest.second)
                }
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.restore_title)
                .setMessage(detail)
                .setPositiveButton(R.string.restore) { _, _ ->
                    restoreBackup(latest.first)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun restoreBackup(path: String) {
        if (isMigrating || isRestoring || migrationViewModel.isMigrating) return
        if (migrationViewModel.restore.value is MigrationViewModel.RestoreState.Running) return
        migrationViewModel.startRestore(path)
        if (migrationViewModel.restore.value is MigrationViewModel.RestoreState.Running) {
            isRestoring = true
            applyRestoreUi()
        }
    }

    // ---------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------

    private fun toggleLog() {
        val visible = b.screenProgress.scrollLog.visibility == View.VISIBLE
        b.screenProgress.scrollLog.visibility = if (visible) View.GONE else View.VISIBLE
        b.screenProgress.btnToggleLog.text = getString(
            if (visible) R.string.log_show else R.string.log_hide
        )
        if (!visible) {
            b.screenProgress.txtLog.removeCallbacks(logFlushRunnable)
            logFlushScheduled = false
            flushLog()
        }
    }

    private fun copyLogToClipboard() {
        val text = logBuilder.toString().takeLast(24_000)
        if (text.isBlank()) {
            toast(getString(R.string.progress_subtitle))
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Geckorium log", text))
        toast(getString(R.string.copied_log))
    }

    private fun hapticsEnabled(): Boolean = runCatching {
        Settings.System.getInt(
            contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1
        ) != 0
    }.getOrDefault(true)

    private fun haptic(
        view: View,
        constant: Int = HapticFeedbackConstants.VIRTUAL_KEY
    ) {
        if (!view.isHapticFeedbackEnabled || !hapticsEnabled()) return
        runCatching { view.performHapticFeedback(constant) }
    }

    private fun confirmHaptic(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        haptic(view, constant)
    }

    private fun rejectHaptic(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        haptic(view, constant)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}

package com.omersusin.geckorium

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.omersusin.geckorium.core.DataMover
import com.omersusin.geckorium.core.MigrationCacheCleaner
import com.omersusin.geckorium.core.extensions.ExtensionTwins
import com.omersusin.geckorium.core.storage.AppDatabase
import com.omersusin.geckorium.core.storage.HistoryRepository
import com.omersusin.geckorium.core.storage.LegacyPrefsMigrator
import com.omersusin.geckorium.core.storage.SettingsCache
import com.omersusin.geckorium.core.storage.SettingsRepository
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.core.storage.StartupPrefsCache
import com.omersusin.geckorium.transfer.AccessStore
import com.omersusin.geckorium.transfer.AppVisibility
import com.omersusin.geckorium.transfer.BackupStore
import com.omersusin.geckorium.transfer.BrowserStore
import com.omersusin.geckorium.transfer.HistoryStore
import com.omersusin.geckorium.transfer.PasswordFiles
import com.omersusin.geckorium.transfer.PreflightStore
import com.omersusin.geckorium.transfer.ReceiveStore
import com.omersusin.geckorium.transfer.ReportStore
import com.omersusin.geckorium.transfer.SelectionStore
import com.omersusin.geckorium.transfer.SendStore
import com.omersusin.geckorium.transfer.TransferCoordinator
import com.omersusin.geckorium.ui.kit.Feel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Hand-written dependency graph. No DI library: every object is created once,
 * lazily, and can be read top to bottom in this file.
 *
 * Rule for new code: if two screens need the same object, add it here. If only
 * one screen needs it, keep it in that screen.
 */
class AppGraph(val app: Application) {

    /** Lives as long as the process. Screens must use their own lifecycle scope. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** What other devices see while this phone sends or waits. */
    val deviceName: String
        get() = (Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL).take(40)

    val visibility = AppVisibility(app)
    val startupPrefs = StartupPrefsCache(app)
    private val database by lazy { AppDatabase.getInstance(app) }
    val settingsRepository by lazy { SettingsRepository(database) }
    val settings by lazy { SettingsCache(settingsRepository) }
    val history by lazy { HistoryRepository(database) }

    val passwordFiles by lazy { PasswordFiles(scope) }

    /** Which extension is which add-on. Read once, from the assets. */
    val twins by lazy { ExtensionTwins.load() }
    val mover by lazy { DataMover(app, { twins }, passwordFiles::put) }
    val access by lazy { AccessStore(scope) }
    val browsers by lazy { BrowserStore(this) }
    val transfers by lazy { TransferCoordinator(this) }
    val send by lazy { SendStore(this) }
    val receive by lazy { ReceiveStore(this) }
    internal val preflight by lazy { PreflightStore(this) }
    val backups by lazy { BackupStore(this) }
    val selection by lazy { SelectionStore(this) }
    val reports by lazy { ReportStore(app) }
    val records by lazy { HistoryStore(this) }
    val feel by lazy { Feel(this) }

    /** Completes when settings are readable. Await it before the first read. */
    lateinit var ready: Deferred<Unit>
        private set

    internal fun warmUp() {
        ready = scope.async(Dispatchers.IO) {
            runCatching { LauncherIconManager.reconcile(app) }
            runCatching {
                LegacyPrefsMigrator.migrateIfNeeded(
                    database,
                    app.getSharedPreferences(
                        LegacyPrefsMigrator.LEGACY_PREFS_NAME, Context.MODE_PRIVATE
                    ),
                    AppLanguage.frameworkTag()
                )
            }
            settings.load()
            startupPrefs.setThemeMode(settings.get(SettingsSchema.THEME_MODE))
            startupPrefs.setLanguageTag(settings.get(SettingsSchema.LANGUAGE_TAG))
            feel.reload()
            if (!transfers.isBusy) {
                runCatching { MigrationCacheCleaner.cleanup(app.cacheDir) }
            }
            Unit
        }
    }
}

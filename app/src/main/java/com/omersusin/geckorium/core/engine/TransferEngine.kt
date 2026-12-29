package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.PackageValidator
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.TransferOrder
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.extensions.ExtensionTwins
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.root.RootHelper

/**
 * Moves data from one browser into another. One flow for every pair:
 *
 *   look at both browsers -> close them -> back up the target -> move one
 *   category after another -> done
 *
 * The target only ever gains data. Each category reads from the source, merges
 * into a private copy of the target's file and swaps the finished copy in. A
 * category that fails leaves its old file in place and the others go on. When
 * something goes wrong outside a category, or the user presses Stop, the
 * backup is put back. [TransferSession] takes care of that.
 *
 * Adding a category? Write a step, call it in [move], and add the category to
 * TransferCategory. The compiler shows the other places.
 */
internal class TransferEngine(
    private val context: Context,
    private val twins: ExtensionTwins,
    private val cancelled: () -> Boolean,
    private val passwordsForFile: (target: BrowserPlace, logins: List<SavedLogin>) -> Unit
) {

    suspend fun run(
        order: TransferOrder,
        ledger: TransferLedger,
        diary: Diary,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult {
        val session = TransferSession(Workspace(context), ledger, diary, cancelled, onProgress)
        return session.run {
            RootFiles(context.cacheDir, FOLDER, diary).use { files -> transfer(session, files, order) }
        }
    }

    private suspend fun transfer(session: TransferSession, files: RootFiles, order: TransferOrder) {
        val targetPackage = order.targetPackage
        PackageValidator.validateOrThrow(targetPackage, "Target")
        if (order.sourcePackage == targetPackage) session.stop(CoreMessageId.SAME_SOURCE_TARGET)
        if (!RootHelper.checkRoot()) session.stop(CoreMessageId.ROOT_REQUIRED)

        session.diary.add(DiaryCode.SYSTEM, *DeviceFacts.of(context))
        session.step("Locate", "Looking at both browsers", 2)
        val places = BrowserPlaces(context, session, files)
        val targetEngine = places.engineOf(targetPackage)
        if (targetEngine == EngineKind.WEBVIEW) session.stop(CoreMessageId.WEBVIEW_READONLY_TARGET)
        if (targetEngine == EngineKind.UNKNOWN) session.stop(CoreMessageId.ENGINE_UNKNOWN)
        val started = session.workspace.installScripts() &&
            session.workspace.begin(order.sourcePackage, targetPackage, targetEngine.name, System.currentTimeMillis())
        if (!started) session.stop(CoreMessageId.SCRIPT_EXTRACTION_FAILED)

        val source = order.passwordFile?.let(::PasswordFileSource)
            ?: openSource(session, places, files, order.sourcePackage, targetEngine)
        val target = places.prepare(targetPackage, targetEngine)
            ?: session.stop(CoreMessageId.TARGET_NOT_READY, places.labelOf(targetPackage))

        if (source.packageName.isNotEmpty()) {
            val engine = source.place?.let { if (it is BrowserPlace.Gecko) EngineKind.GECKO else EngineKind.CHROMIUM } ?: EngineKind.WEBVIEW
            session.diary.add(DiaryCode.BROWSER, "role" to "SOURCE", "engine" to engine, *DeviceFacts.browser(context, source.packageName))
        }
        session.diary.add(DiaryCode.BROWSER, "role" to "TARGET", "engine" to targetEngine, *DeviceFacts.browser(context, targetPackage))

        session.step("Close", "Closing both browsers", 8)
        session.script.stop(listOf(source.packageName, targetPackage).filter { it.isNotEmpty() })
        backUp(session, target, order.options)

        session.targetChanges()
        move(session, files, source, target, order.options)
        session.step("Finish", "Finishing", 97)
    }

    private suspend fun openSource(
        session: TransferSession,
        places: BrowserPlaces,
        files: RootFiles,
        packageName: String,
        target: EngineKind
    ): SourceReader {
        PackageValidator.validateOrThrow(packageName, "Source")
        val engine = places.engineOf(packageName)
            // The user chose this app as a source, and it is no browser. Then it can only be a WebView app.
            .let { if (it == EngineKind.UNKNOWN) EngineKind.WEBVIEW else it }
        val adapter = BrowserCatalog.adapterIdFor(packageName) ?: SourceAdapterId.GENERIC.id
        if (!TransferRouter.route(engine, target, sourceAdapterId = adapter).canStart) session.stop(CoreMessageId.ENGINE_UNKNOWN)
        val label = places.labelOf(packageName)
        val source = if (engine == EngineKind.WEBVIEW) {
            WebViewSourceAdapters.resolve(packageName)?.let { WebViewSource(it, label, files) }
        } else {
            places.find(packageName, engine)?.let { BrowserSource(it, files) }
        }
        return source ?: session.stop(CoreMessageId.SOURCE_NOT_READY, label)
    }

    private suspend fun backUp(session: TransferSession, target: BrowserPlace, options: MigrationOptions) {
        session.step("Backup", "Backing up the target", 10)
        val item = backupTarget(target)
        Workspace.space(item.dataDir)?.let {
            session.diary.add(DiaryCode.BACKUP, "needed_kb" to it.neededKb, "free_kb" to it.freeKb, "fits" to it.fits)
            if (!it.fits) {
                session.stop(
                    CoreMessageId.NO_SPACE, StorageSpacePolicy.megabytes(it.neededKb), StorageSpacePolicy.megabytes(it.freeKb)
                )
            }
        }
        val path = session.script.backup(item, options.fullBackupHash)
        session.checkCancelled()
        session.backupReady(path ?: session.stop(CoreMessageId.BACKUP_FAILED, target.label))
        session.diary.add(DiaryCode.BACKUP, "ready" to true)
        // A big backup takes a while. The browser may have been woken up in the meantime.
        session.script.stop(listOf(target.packageName))
    }

    private suspend fun move(
        session: TransferSession,
        files: RootFiles,
        source: SourceReader,
        target: BrowserPlace,
        options: MigrationOptions
    ) {
        val sealed = SealedValue(context, session, files)
        val data = DataSteps(context, session, files, source, target, sealed) { passwordsForFile(target, it) }
        // Apps with a WebView have only the data that every browser has.
        val place = source.place
        val steps = listOfNotNull(
            Step(
                // One database in Firefox, so both are read and written together.
                listOf(TransferCategory.HISTORY, TransferCategory.BOOKMARKS), CoreMessageId.HISTORY_NOT_WRITTEN
            ) { data.places(TransferCategory.HISTORY in options, TransferCategory.BOOKMARKS in options) },
            Step(TransferCategory.COOKIES, CoreMessageId.COOKIES_NOT_WRITTEN) { data.cookies() },
            Step(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_NOT_WRITTEN) { data.passwords() },
            Step(TransferCategory.ADDRESSES, CoreMessageId.ADDRESSES_NOT_WRITTEN) { data.addresses() },
            place?.let {
                Step(TransferCategory.EXTENSIONS, CoreMessageId.EXT_NOT_WRITTEN) {
                    ExtensionStep(session, files, it, target, options, twins).run()
                }
            },
            place?.let {
                Step(TransferCategory.SETTINGS, CoreMessageId.SETTINGS_NOT_WRITTEN) {
                    SettingsStep(session, files, it, target).run()
                }
            },
            if (place is BrowserPlace.Gecko && target is BrowserPlace.Gecko) {
                Step(TransferCategory.FIREFOX_ACCOUNT, CoreMessageId.ACCOUNT_NOT_WRITTEN) {
                    AccountStep(session, files, sealed, place, target).run()
                }
            } else null,
            // Open tabs last: some browsers have to be started for them.
            Step(TransferCategory.OPEN_TABS, CoreMessageId.TABS_NOT_WRITTEN) { data.tabs() }
        ).mapNotNull { it.only(options) }

        steps.forEachIndexed { i, step ->
            val percent = FIRST_PERCENT + (LAST_PERCENT - FIRST_PERCENT) * i / steps.size
            session.step(step.categories.first().name, step.categories.joinToString(" + ") { it.name }, percent)
            session.category(step.categories, step.onError, target.label, step.work)
        }
    }

    private class Step(
        val categories: List<TransferCategory>,
        val onError: CoreMessageId,
        val work: suspend () -> Unit
    ) {
        constructor(category: TransferCategory, onError: CoreMessageId, work: suspend () -> Unit) :
            this(listOf(category), onError, work)

        /** Null when the user wants none of it. */
        fun only(options: MigrationOptions): Step? =
            Step(categories.filter { it in options }, onError, work).takeIf { it.categories.isNotEmpty() }
    }

    companion object {
        /** Folder below the app cache. MigrationCacheCleaner deletes it after a crash. */
        const val FOLDER = "transfer"
        private const val FIRST_PERCENT = 30
        private const val LAST_PERCENT = 95

        fun backupTarget(place: BrowserPlace) = when (place) {
            is BrowserPlace.Chromium -> BackupTarget(
                engine = EngineKind.CHROMIUM.name,
                packageName = place.packageName,
                profile = place.profile.profileDir,
                dataDir = place.profile.dataDir,
                baseDir = place.profile.baseDir,
                kind = "profile"
            )
            is BrowserPlace.Gecko -> BackupTarget(
                engine = EngineKind.GECKO.name,
                packageName = place.packageName,
                profile = place.profile.profileDir ?: place.profile.filesDir,
                dataDir = place.profile.dataDir,
                baseDir = "",
                kind = "files"
            )
        }
    }
}

package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.PackageValidator
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferRouter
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
    private val cancelled: () -> Boolean,
    private val passwordsForFile: (target: BrowserPlace, logins: List<SavedLogin>) -> Unit
) {

    suspend fun run(
        sourcePackage: String,
        targetPackage: String,
        options: MigrationOptions,
        ledger: TransferLedger,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult {
        val session = TransferSession(Workspace(context), ledger, cancelled, onProgress)
        return session.run {
            RootFiles(context.cacheDir, FOLDER).use { files -> transfer(session, files, sourcePackage, targetPackage, options) }
        }
    }

    private suspend fun transfer(
        session: TransferSession,
        files: RootFiles,
        sourcePackage: String,
        targetPackage: String,
        options: MigrationOptions
    ) {
        PackageValidator.validateOrThrow(sourcePackage, "Source")
        PackageValidator.validateOrThrow(targetPackage, "Target")
        if (sourcePackage == targetPackage) session.stop(CoreMessageId.SAME_SOURCE_TARGET)
        if (!RootHelper.checkRoot()) session.stop(CoreMessageId.ROOT_REQUIRED)

        session.step("Locate", "Looking at both browsers", 2)
        val places = BrowserPlaces(context, session, files)
        val sourceEngine = places.engineOf(sourcePackage)
            // The user chose this app as a source, and it is no browser. Then it can only be a WebView app.
            .let { if (it == EngineKind.UNKNOWN) EngineKind.WEBVIEW else it }
        val targetEngine = places.engineOf(targetPackage)
        if (targetEngine == EngineKind.WEBVIEW) session.stop(CoreMessageId.WEBVIEW_READONLY_TARGET)
        val adapter = BrowserCatalog.adapterIdFor(sourcePackage) ?: SourceAdapterId.GENERIC.id
        val route = TransferRouter.route(sourceEngine, targetEngine, sourceAdapterId = adapter)
        if (!route.canStart) session.stop(CoreMessageId.ENGINE_UNKNOWN)
        val started = session.workspace.installScripts() &&
            session.workspace.begin(sourcePackage, targetPackage, targetEngine.name, System.currentTimeMillis())
        if (!started) session.stop(CoreMessageId.SCRIPT_EXTRACTION_FAILED)
        session.show("Engines: ${sourceEngine.name} to ${targetEngine.name}")

        val source = reader(places, files, sourcePackage, sourceEngine)
            ?: session.stop(CoreMessageId.SOURCE_NOT_READY, places.labelOf(sourcePackage))
        val target = places.prepare(targetPackage, targetEngine)
            ?: session.stop(CoreMessageId.TARGET_NOT_READY, places.labelOf(targetPackage))

        session.step("Close", "Closing both browsers", 8)
        session.script.stop(listOf(sourcePackage, targetPackage))
        backUp(session, target, options)

        session.targetChanges()
        move(session, files, source, target, options)
        session.step("Finish", "Finishing", 97)
    }

    private suspend fun reader(
        places: BrowserPlaces,
        files: RootFiles,
        packageName: String,
        engine: EngineKind
    ): SourceReader? =
        if (engine == EngineKind.WEBVIEW) {
            WebViewSourceAdapters.resolve(packageName)?.let { WebViewSource(it, places.labelOf(packageName), files) }
        } else {
            places.find(packageName, engine)?.let { BrowserSource(it, files) }
        }

    private suspend fun backUp(session: TransferSession, target: BrowserPlace, options: MigrationOptions) {
        session.step("Backup", "Backing up the target", 10)
        val item = backupTarget(target)
        Workspace.space(item.dataDir)?.let {
            if (!it.fits) {
                session.stop(
                    CoreMessageId.NO_SPACE, StorageSpacePolicy.megabytes(it.neededKb), StorageSpacePolicy.megabytes(it.freeKb)
                )
            }
        }
        val path = session.script.backup(item, options.fullBackupHash)
        session.checkCancelled()
        session.backupReady(path ?: session.stop(CoreMessageId.BACKUP_FAILED, target.label))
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
        val data = DataSteps(context, session, files, source, target) { passwordsForFile(target, it) }
        val steps = listOfNotNull(
            Step(
                listOfNotNull(
                    TransferCategory.HISTORY.takeIf { options.includeHistory },
                    TransferCategory.BOOKMARKS.takeIf { options.includeBookmarks }
                ),
                CoreMessageId.HISTORY_NOT_WRITTEN
            ) { data.places(options.includeHistory, options.includeBookmarks) },
            Step(options.includeCookies, TransferCategory.COOKIES, CoreMessageId.COOKIES_NOT_WRITTEN) { data.cookies() },
            Step(options.includePasswords, TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_NOT_WRITTEN) { data.passwords() },
            // Open tabs last: some browsers have to be started for them.
            Step(options.includeOpenTabs, TransferCategory.OPEN_TABS, CoreMessageId.TABS_NOT_WRITTEN) { data.tabs() }
        ).filter { it.categories.isNotEmpty() }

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
        constructor(on: Boolean, category: TransferCategory, onError: CoreMessageId, work: suspend () -> Unit) :
            this(listOf(category).filter { on }, onError, work)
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

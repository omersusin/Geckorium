package com.omersusin.geckorium.core

import android.content.Context
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.engine.ParcelExport
import com.omersusin.geckorium.core.engine.TransferEngine
import com.omersusin.geckorium.core.engine.WorkScript
import com.omersusin.geckorium.core.engine.Workspace
import com.omersusin.geckorium.core.extensions.ExtensionTwins
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** What the engine has to do. [passwordFile] is there when the source is a file and not a browser. */
class TransferOrder(
    val sourcePackage: String,
    val targetPackage: String,
    val options: MigrationOptions,
    val passwordFile: LoginReadResult? = null,
    /** Data that came from another device or from a .geckorium file. */
    val parcel: Parcel? = null
)

/**
 * The door between the app and the work that needs root. Screens and stores
 * talk to this class, the work itself is done in the package "engine".
 */
class DataMover(
    private val context: Context,
    private val twins: () -> ExtensionTwins,
    /** Gets passwords for a browser that takes them only from a file. */
    private val passwordsForFile: (packageName: String, label: String, logins: List<SavedLogin>) -> Unit
) {

    @Volatile
    private var cancelRequested = false

    suspend fun migrate(
        order: TransferOrder,
        ledger: TransferLedger,
        diary: Diary,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult = withContext(Dispatchers.IO) {
        cancelRequested = false
        TransferEngine(context, twins(), { cancelRequested }, ::keepForFile).run(order, ledger, diary, onProgress)
    }

    /** Reads a browser into a parcel for another device. Nothing on the phone changes. Null when it could not start or was stopped. */
    suspend fun pack(
        packageName: String,
        ledger: TransferLedger,
        diary: Diary,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): Pair<MigrationResult, Parcel?> = withContext(Dispatchers.IO) {
        cancelRequested = false
        ParcelExport(context) { cancelRequested }.run(packageName, ledger, diary, onProgress)
    }

    private fun keepForFile(target: BrowserPlace, logins: List<SavedLogin>) =
        passwordsForFile(target.packageName, target.label, logins)

    /** Asks a running transfer to stop. It puts the target back by itself. */
    suspend fun requestCancel() {
        cancelRequested = true
        // The backup and copy scripts look for this file.
        withContext(Dispatchers.IO) { RootHelper.exec("touch ${BrowserPaths.q(Workspace.CANCEL_FILE)}") }
    }

    /** Puts a backup back. What is in the browser now is backed up first, so this can be undone too. */
    suspend fun rollback(backupPath: String, onLine: suspend (String) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            val workspace = Workspace(context)
            if (!workspace.installScripts() || !workspace.beginLog("restore")) return@withContext false
            val script = WorkScript { line ->
                workspace.log(line)
                onLine(line)
            }
            try {
                script.restore(backupPath, keepCurrent = true) == ScriptProtocol.EXIT_COMPLETE
            } finally {
                withContext(NonCancellable) { workspace.flush() }
            }
        }

    /**
     * The journal of the last transfer. When it has no end, the transfer was
     * killed, and its backup path lets the app offer a restore.
     */
    suspend fun inspectJournal(): TransferJournal.Snapshot? = withContext(Dispatchers.IO) {
        val text = RootHelper.exec("cat ${BrowserPaths.q(Workspace.JOURNAL_FILE)} 2>/dev/null").stdout
        if (text.isBlank()) null else TransferJournal.inspectText(text)
    }

    /** Puts an unfinished journal aside, so the app does not ask about it again. */
    suspend fun archiveRecoveryJournal(): Boolean = withContext(Dispatchers.IO) {
        RootHelper.exec(
            "cd ${BrowserPaths.q(Workspace.DIR)} && [ -s ${TransferJournal.FILE_NAME} ] && " +
                "! grep -q '^END' ${TransferJournal.FILE_NAME} && " +
                "mv -f ${TransferJournal.FILE_NAME} \"journal_interrupted_\$(date +%Y%m%d_%H%M%S)_\$\$.tsv\" && " +
                "echo __ARCHIVED__"
        ).stdout.contains("__ARCHIVED__")
    }

    /**
     * The clean-up button in Settings. Removes logs, reports and temporary
     * files of this app. Backups stay, and so does the folder of old Trestle.
     */
    suspend fun clearLogsAndTemp(): Boolean = withContext(Dispatchers.IO) {
        val result = RootHelper.exec(WorkspaceCleanupPolicy.clearCommand())
        MigrationCacheCleaner.cleanup(context.cacheDir)
        result.success && result.stdout.contains(WorkspaceCleanupPolicy.CLEARED)
    }
}

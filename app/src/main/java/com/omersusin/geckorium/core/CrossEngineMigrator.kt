package com.omersusin.geckorium.core

import android.content.Context
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.source.AndroidSqliteRowReader
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import com.omersusin.geckorium.model.BrowserType
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Orchestrates a Chromium <-> Gecko migration.
 *
 * Data is copied through the app's private cache by root, converted with
 * Android's SQLiteDatabase/JSON APIs, then written back by root. This works on
 * rooted phones that do not have a sqlite3 binary installed.
 */
class CrossEngineMigrator(
    private val context: Context,
    private val ledger: TransferLedger = TransferLedger(),
    /** Checked between two steps, never in the middle of a write. */
    private val cancelled: () -> Boolean = { false }
) {

    companion object {
        private const val WORK_DIR = "/data/local/tmp/geckorium"
        private const val SCRIPTS_DIR = "$WORK_DIR/scripts"
        private const val LOG_FILE = "$WORK_DIR/migration.log"
        private const val JOURNAL_FILE = "$WORK_DIR/${TransferJournal.FILE_NAME}"
        private const val TAB_VISIT_WAIT_MS = 15_000L
        private const val TAB_VISIT_POLL_MS = 1_000L

        internal fun targetBackupManifest(
            targetPkg: String,
            engine: BrowserType,
            profile: String,
            dataDir: String,
            baseDir: String,
            backupId: String,
            createdAtMs: Long,
            date: String
        ): String = buildString {
            appendLine("SCHEMA=${BackupManifest.SCHEMA}")
            appendLine("BACKUP_ID=$backupId")
            appendLine("CREATED_AT_MS=$createdAtMs")
            appendLine("TARGET=$targetPkg")
            appendLine("TARGET_PACKAGE=$targetPkg")
            appendLine("ENGINE=${engine.name}")
            appendLine("PROFILE=$profile")
            appendLine("TARGET_PROFILE=$profile")
            appendLine("DATA_DIR=$dataDir")
            appendLine("TARGET_DATA_DIR=$dataDir")
            appendLine("BASE_DIR=$baseDir")
            appendLine("TARGET_BASE=$baseDir")
            appendLine("BACKUP_KIND=${if (engine == BrowserType.CHROMIUM) "profile" else "files"}")
            appendLine("DATE=$date")
        }

        /**
         * Self-contained backup v2 script shared by live cross-engine migration
         * and JVM tests. It copies the target payload, writes exact file count
         * and byte totals (plus optional SHA-256 lines) and only then creates
         * the COMPLETE marker. Root-private permissions are applied throughout.
         */
        internal fun targetBackupScript(
            backup: String,
            source: String,
            dest: String,
            sharedSrc: String?,
            localStorage: String?,
            manifest: String,
            fullHash: Boolean = false
        ): String {
            val q: (String) -> String = { BrowserPaths.q(it) }
            return buildString {
                append("set -e\n")
                append("umask 077\n")
                append("if [ -e ${q(backup)} ]; then echo 'backup directory already exists' >&2; exit 1; fi\n")
                append("mkdir ${q(backup)}\n")
                append("chmod 700 ${q(backup)}\n")
                append("mkdir -p ${q(dest)}\n")
                append(
                    "cp -a ${q(source)}/. ${q(dest)}/ 2>/dev/null || " +
                        "cp -rf ${q(source)}/. ${q(dest)}/\n"
                )
                if (sharedSrc != null) {
                    append("if [ -d ${q(sharedSrc)} ]; then\n")
                    append("mkdir -p ${q("$backup/target_shared_prefs")}\n")
                    append(
                        "cp -a ${q(sharedSrc)}/. ${q("$backup/target_shared_prefs")}/ " +
                            "2>/dev/null || cp -rf ${q(sharedSrc)}/. " +
                            "${q("$backup/target_shared_prefs")}/\n"
                    )
                    append("fi\n")
                }
                if (localStorage != null) {
                    append("if [ -f ${q(localStorage)} ]; then\n")
                    append("mkdir -p ${q("$backup/target_local_state")}\n")
                    append(
                        "cp -f ${q(localStorage)} " +
                            "${q("$backup/target_local_state/Local State")}\n"
                    )
                    append("fi\n")
                }
                append("find ${q(backup)} -type l 2>/dev/null | while IFS= read -r sl; do rm -f \"\$sl\" 2>/dev/null || true; done\n")
                append("if [ -n \"\$(find ${q(backup)} -type l 2>/dev/null | head -1)\" ]; then echo 'backup contains symlinks' >&2; exit 1; fi\n")
                append("payload_files=\$(find ${q(backup)} -type f ! -name manifest.txt ! -name COMPLETE 2>/dev/null | wc -l | tr -d ' ')\n")
                append("payload_bytes=\$(find ${q(backup)} -type f ! -name manifest.txt ! -name COMPLETE -exec stat -c '%s' {} \\; 2>/dev/null | awk '{s+=\$1} END {printf \"%d\", s+0}')\n")
                append("if [ \"\${payload_files:-0}\" -le 0 ]; then echo 'backup has no payload files' >&2; exit 1; fi\n")
                append("cat > ${q("$backup/manifest.txt")} <<'EOF'\n")
                append(manifest)
                append("EOF\n")
                append("printf 'FILE_COUNT=%s\\n' \"\$payload_files\" >> ${q("$backup/manifest.txt")}\n")
                append("printf 'TOTAL_BYTES=%s\\n' \"\$payload_bytes\" >> ${q("$backup/manifest.txt")}\n")
                append("printf 'PAYLOAD_FILES=%s\\n' \"\$payload_files\" >> ${q("$backup/manifest.txt")}\n")
                append("printf 'PAYLOAD_BYTES=%s\\n' \"\$payload_bytes\" >> ${q("$backup/manifest.txt")}\n")
                if (fullHash) {
                    append("find ${q(backup)} -type f ! -name manifest.txt ! -name COMPLETE 2>/dev/null | LC_ALL=C sort | while IFS= read -r pf; do\n")
                    append("  rel=\"\${pf#${backup}/}\"\n")
                    append("  size=\$(stat -c '%s' \"\$pf\" 2>/dev/null)\n")
                    append("  if command -v sha256sum >/dev/null 2>&1; then hash=\$(sha256sum \"\$pf\" 2>/dev/null | awk '{print \$1}')\n")
                    append("  elif command -v toybox >/dev/null 2>&1; then hash=\$(toybox sha256sum \"\$pf\" 2>/dev/null | awk '{print \$1}')\n")
                    append("  else echo 'SHA-256 tool unavailable for full backup hash' >&2; exit 1; fi\n")
                    append("  case \"\$hash\" in ''|*[!0-9a-fA-F]*) echo 'invalid SHA-256 result' >&2; exit 1;; esac\n")
                    append("  if [ \"\${#hash}\" -ne 64 ]; then echo 'invalid SHA-256 length' >&2; exit 1; fi\n")
                    append("  hash=\$(printf '%s' \"\$hash\" | tr 'A-F' 'a-f')\n")
                    append("  printf 'FILE\\t%s\\t%s\\t%s\\n' \"\$rel\" \"\$size\" \"\$hash\" >> ${q("$backup/manifest.txt")}\n")
                    append("done\n")
                }
                append("chmod 600 ${q("$backup/manifest.txt")}\n")
                append("touch ${q("$backup/COMPLETE")}\n")
                append("chmod 600 ${q("$backup/COMPLETE")}\n")
            }
        }
    }

    private class JournalSession(
        private val workDir: String,
        private val journalFile: String
    ) {
        var started = false
            private set
        var ended = false
            private set
        var targetChanged = false
            private set

        suspend fun start(
            sourcePkg: String,
            targetPkg: String,
            engineLabel: String
        ) {
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
            val archive = "journal_interrupted_${stamp}_${now % 100000}.tsv"
            val header = TransferJournal.formatHeader(
                transferId = "transfer_${stamp}_app",
                startedAt = now / 1000,
                sourcePackage = sourcePkg,
                targetPackage = targetPkg,
                engine = engineLabel
            )
            val q: (String) -> String = { BrowserPaths.q(it) }
            val command = buildString {
                append("mkdir -p ${q(workDir)} && chmod 700 ${q(workDir)} 2>/dev/null || true; ")
                append("if [ -s ${q(journalFile)} ] && ! grep -q '^END' ${q(journalFile)} 2>/dev/null; then ")
                append("mv -f ${q(journalFile)} ${q("$workDir/$archive")} 2>/dev/null || true; fi; ")
                append(": > ${q(journalFile)} && chmod 600 ${q(journalFile)} 2>/dev/null || true; ")
                append("printf '%s\\n' ${q(header)} >> ${q(journalFile)}; ")
                append("chmod 600 ${q(journalFile)} 2>/dev/null || true")
            }
            RootHelper.exec(command)
            started = true
        }

        suspend fun backup(path: String) {
            append(TransferJournal.formatBackup(nowSeconds(), path))
        }

        suspend fun markTargetChanged() {
            targetChanged = true
            append(TransferJournal.formatTargetChanged(nowSeconds()))
        }

        suspend fun end(code: Int) {
            if (!started || ended) return
            ended = true
            append(TransferJournal.formatEnd(nowSeconds(), code))
        }

        private suspend fun append(line: String) {
            val q: (String) -> String = { BrowserPaths.q(it) }
            RootHelper.exec(
                "printf '%s\\n' ${q(line)} >> ${q(journalFile)}; " +
                    "chmod 600 ${q(journalFile)} 2>/dev/null || true"
            )
        }

        private fun nowSeconds(): Long = System.currentTimeMillis() / 1000
    }

    private val cacheRoot = File(context.cacheDir, "cross_engine")

    suspend fun migrate(
        sourcePkg: String,
        targetPkg: String,
        sourceEngine: BrowserType,
        targetEngine: BrowserType,
        options: MigrationOptions = MigrationOptions(),
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        var backupPath: String? = null
        val journal = JournalSession(WORK_DIR, JOURNAL_FILE)
        try {
            emit(onProgress, 0, "Cross-engine", "Preparing ${sourceEngine.name} -> ${targetEngine.name} migration...", 4)

            if (!RootHelper.checkRoot()) {
                return@withContext failWithLog(
                    "Root access is required for cross-engine migration."
                )
            }
            RootHelper.exec(
                "mkdir -p ${BrowserPaths.q(WORK_DIR)}; " +
                    "chmod 700 ${BrowserPaths.q(WORK_DIR)} 2>/dev/null || true; " +
                    ": > ${BrowserPaths.q(LOG_FILE)}; " +
                    "chmod 600 ${BrowserPaths.q(LOG_FILE)} 2>/dev/null || true"
            )
            journal.start(
                sourcePkg,
                targetPkg,
                "${sourceEngine.name}_TO_${targetEngine.name}"
            )
            appendLog("=== Cross-engine migration: $sourcePkg ($sourceEngine) -> $targetPkg ($targetEngine) ===")

            val sourceLabel = BrowserCatalog.labelFor(sourcePkg)
            val targetLabel = BrowserCatalog.labelFor(targetPkg)
            if (options.includeExtensions &&
                targetEngine == BrowserType.CHROMIUM &&
                !BrowserCatalog.chromiumExtensionUiAvailable(targetPkg)
            ) {
                warnings.add(
                    "Extensions: ${BrowserCatalog.labelFor(targetPkg)} ($targetPkg) does not load " +
                        "desktop extensions. The extension report and data bridge still run, but " +
                        "the target UI cannot show those extensions. Use an extension-capable build."
                )
            }

            val sourceChromium = if (sourceEngine == BrowserType.CHROMIUM) {
                BrowserPaths.chromiumProfile(sourcePkg)
            } else {
                null
            }
            val sourceGecko = if (sourceEngine == BrowserType.GECKO) {
                BrowserPaths.geckoProfile(sourcePkg)
            } else {
                null
            }

            if (sourceEngine == BrowserType.CHROMIUM && sourceChromium == null) {
                journal.end(20)
                return@withContext failWithLog(
                    "$sourceLabel profile not found for $sourcePkg. Open the source browser once, then retry."
                )
            }
            if (sourceEngine == BrowserType.GECKO &&
                (sourceGecko == null ||
                    ((options.includeHistory || options.includeBookmarks) &&
                        !BrowserPaths.exists(sourceGecko.placesDb)))
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "$sourceLabel places.sqlite not found for $sourcePkg. Open the source browser once, then retry."
                )
            }

            var targetChromium = if (targetEngine == BrowserType.CHROMIUM) {
                BrowserPaths.chromiumProfile(targetPkg)
            } else {
                null
            }
            var targetGecko = if (targetEngine == BrowserType.GECKO) {
                BrowserPaths.geckoProfile(targetPkg)
            } else {
                null
            }

            val targetNeedsInit =
                (targetEngine == BrowserType.CHROMIUM &&
                    (targetChromium == null || !BrowserPaths.exists(targetChromium.history))) ||
                    (targetEngine == BrowserType.GECKO &&
                        (targetGecko == null || !BrowserPaths.exists(targetGecko.placesDb)))

            if (targetNeedsInit) {
                emit(onProgress, 0, "Cross-engine", "Target has no profile yet. Opening $targetPkg once; finish its setup if shown...", 8)
                if (targetEngine == BrowserType.CHROMIUM) {
                    BrowserPaths.ensureChromiumProfile(targetPkg)
                } else {
                    BrowserPaths.ensureGeckoProfile(targetPkg)
                }
                delay(1_500)
                if (targetEngine == BrowserType.CHROMIUM) {
                    targetChromium = BrowserPaths.chromiumProfile(targetPkg)
                } else {
                    targetGecko = BrowserPaths.geckoProfile(targetPkg)
                }
            }

            if (targetEngine == BrowserType.CHROMIUM &&
                (targetChromium == null || !BrowserPaths.exists(targetChromium.history))
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "$targetLabel History not found for $targetPkg. Open the target browser " +
                        "once, finish its first-run/setup screen, browse a page, close it, then retry."
                )
            }
            if (targetEngine == BrowserType.GECKO &&
                (targetGecko == null || !BrowserPaths.exists(targetGecko.placesDb))
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "Target profile is not ready for $targetPkg. Open the target browser once, " +
                        "complete any first-run/setup screen, close it, then retry. " +
                        "Geckorium will not copy data into an unused synthetic profile."
                )
            }

            val spaceError = checkFreeSpace(
                sourceGecko?.let { it.profileDir ?: it.filesDir },
                sourceChromium?.profileDir,
                targetGecko?.let { it.profileDir ?: it.filesDir },
                targetChromium?.profileDir
            )
            if (spaceError != null) {
                journal.end(20)
                return@withContext failWithLog(spaceError)
            }

            emit(onProgress, 0, "Cross-engine", "Stopping browsers...", 10)
            // Browsers flush their live tab session and preferences from
            // onStop(); a plain force-stop loses the newest tabs. Pause the
            // source first, then stop it.
            RootHelper.exec(
                "input keyevent 3 >/dev/null 2>&1 || true; " +
                    "am start -a android.intent.action.MAIN -c android.intent.category.HOME " +
                    ">/dev/null 2>&1 || true; sleep 3; " +
                    "am force-stop ${BrowserPaths.q(sourcePkg)}; sleep 1; " +
                    "am force-stop ${BrowserPaths.q(targetPkg)}"
            )

            emit(onProgress, 0, "Cross-engine", "Backing up target data...", 12)
            val backup = backupTarget(
                targetPkg, targetEngine, targetChromium, targetGecko,
                options.fullBackupHash
            )
            if (backup == null) {
                journal.end(20)
                val message = "Could not create a target backup. Migration stopped " +
                    "before changing $targetPkg."
                appendLog("FAILED: $message")
                return@withContext MigrationResult.Failure(message, "", LOG_FILE, Aftermath.UNTOUCHED)
            }
            backupPath = backup
            journal.backup(backup)

            cacheRoot.mkdirs()
            if (options.includePasswords) {
                warnings.add(
                    "Passwords are not converted cross-engine; use the browser's own " +
                        "export/import or password manager."
                )
            }
            if (options.includeExtensions) {
                warnings.add(
                    "Extension binaries are not converted cross-engine; matching store " +
                        "links are provided instead."
                )
            }
            if (options.includeCookies) {
                warnings.add(
                    "Website cookies are merged into the target so existing sessions stay " +
                        "signed in; ${BrowserCatalog.labelFor(targetPkg)}'s own Google account " +
                        "is managed by Android and is never copied."
                )
            }

            throwIfCancelled()
            journal.markTargetChanged()
            val wantsHistoryBookmarks = options.includeHistory || options.includeBookmarks
            val result = if (!wantsHistoryBookmarks) {
                ConversionResult(true, "History and bookmarks were not selected.")
            } else when {
                sourceEngine == BrowserType.CHROMIUM && targetEngine == BrowserType.GECKO ->
                    chromiumToGecko(
                        targetPkg,
                        sourceChromium!!,
                        targetGecko!!,
                        options,
                        onProgress,
                        warnings,
                        sourceLabel = sourceLabel,
                        targetLabel = targetLabel
                    )

                sourceEngine == BrowserType.GECKO && targetEngine == BrowserType.CHROMIUM ->
                    geckoToChromium(
                        targetPkg,
                        sourceGecko!!,
                        targetChromium!!,
                        options,
                        onProgress,
                        warnings,
                        sourceLabel = sourceLabel,
                        targetLabel = targetLabel
                    )

                else -> ConversionResult(
                    false,
                    "Unsupported cross-engine pair: ${sourceEngine.name} -> ${targetEngine.name}"
                )
            }

            if (!result.success) {
                appendLog("FAILED: ${result.message}")
                android.util.Log.e("Geckorium", "Cross-engine failed: ${result.message}")
                val rolledBack = backupPath?.let { rollbackCrossEngineBackup(it) } ?: false
                journal.end(if (rolledBack) 21 else 22)
                val detail = if (rolledBack) {
                    "${result.message}\nThe target was restored from backup: $backupPath"
                } else if (!backupPath.isNullOrBlank()) {
                    "${result.message}\nRollback incomplete; target backup: $backupPath"
                } else {
                    result.message
                }
                return@withContext MigrationResult.Failure(
                    detail, "", LOG_FILE, aftermath(journal, rolledBack)
                )
            }

            // Cookies are independent: they must also move when the user did
            // not select history or bookmarks.
            if (options.includeCookies) {
                emit(onProgress, 3, "Cookies", "Copying website cookies...", 88)
                if (sourceChromium != null && targetGecko != null) {
                    transferCookiesToGecko(sourceChromium, targetGecko, warnings, sourceLabel, targetLabel)
                } else if (sourceGecko != null && targetChromium != null) {
                    transferCookiesToChromium(sourceGecko, targetChromium, warnings, sourceLabel, targetLabel)
                }
            }

            // Extension store pages must be opened *after* the tab restore.
            // openInTarget force-stops the target; opening a store page
            // earlier would silently discard it.
            val pendingStoreUrls = mutableListOf<String>()
            val extensionSummary = if (options.includeExtensions) {
                migrateExtensionInventory(
                    sourcePkg = sourcePkg,
                    targetPkg = targetPkg,
                    sourceEngine = sourceEngine,
                    targetEngine = targetEngine,
                    sourceChromium = sourceChromium,
                    sourceGecko = sourceGecko,
                    targetChromium = targetChromium,
                    targetGecko = targetGecko,
                    options = options,
                    onProgress = onProgress,
                    warnings = warnings,
                    pendingStoreUrls = pendingStoreUrls
                )
            } else {
                null
            }

            val tabSummary = if (options.includeOpenTabs) {
                try {
                    restoreOpenTabs(
                        sourceEngine = sourceEngine,
                        sourceChromium = sourceChromium,
                        sourceGecko = sourceGecko,
                        targetEngine = targetEngine,
                        targetChromium = targetChromium,
                        targetGecko = targetGecko,
                        targetPkg = targetPkg,
                        onProgress = onProgress,
                        warnings = warnings
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    warnings.add("Open tabs could not be transferred: ${e.message}")
                    null
                }
            } else {
                null
            }

            if (pendingStoreUrls.isNotEmpty()) {
                val openedStores = openExtensionStorePages(targetPkg, pendingStoreUrls)
                if (openedStores > 0) {
                    warnings.add(
                        "Opened $openedStores extension store/search page(s) in the target. " +
                            "Tap Add to ${BrowserCatalog.labelFor(targetPkg)} for each matching extension."
                    )
                } else {
                    warnings.add(
                        "Could not open the extension store pages automatically. " +
                            "Use the links in the extension report."
                    )
                }
            }

            val summary = buildString {
                append("Cross-engine migration completed. ")
                append(result.message)
                if (extensionSummary != null) {
                    append(' ')
                    append(extensionSummary)
                }
                if (tabSummary != null) {
                    append(' ')
                    append(tabSummary)
                }
                if (!backupPath.isNullOrBlank()) {
                    append(" Backup: ")
                    append(backupPath)
                }
            }
            appendLog(summary)
            for (warning in warnings) appendLog("WARN: $warning")
            journal.end(0)
            android.util.Log.i("Geckorium", "Cross-engine completed: ${result.message}")
            MigrationResult.Success(
                summary,
                warnings.distinct(),
                LOG_FILE
            )
        } catch (e: TransferCancelled) {
            finishCancelled(journal, backupPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            var rolledBack = true
            if (journal.started) {
                if (journal.targetChanged && !backupPath.isNullOrBlank()) {
                    rolledBack = rollbackCrossEngineBackup(backupPath!!)
                }
                journal.end(
                    when {
                        !journal.targetChanged -> 20
                        rolledBack -> 21
                        else -> 22
                    }
                )
            }
            appendLog("ERROR: ${e.message}")
            android.util.Log.e("Geckorium", "Cross-engine error: ${e.message}", e)
            MigrationResult.Failure(
                "Cross-engine error: ${e.message}",
                e.stackTraceToString().take(1500),
                LOG_FILE,
                aftermath(journal, rolledBack)
            )
        } finally {
            cleanupCache()
        }
    }

    /**
     * Convert one WebView source adapter (Maglev, 1DM+ or the opt-in generic
     * WebView cookie reader) into a Gecko or Chromium target. The adapter is
     * always the source; WebView apps are never migration targets.
     */
    suspend fun migrateWebViewSource(
        sourcePkg: String,
        targetPkg: String,
        targetEngine: EngineKind,
        sourceAdapterId: String?,
        options: MigrationOptions = MigrationOptions(),
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult = withContext(Dispatchers.IO) {
        val warnings = mutableListOf<String>()
        var backupPath: String? = null
        val journal = JournalSession(WORK_DIR, JOURNAL_FILE)
        try {
            emit(
                onProgress, 0, "WebView source",
                "Preparing WebView source transfer from $sourcePkg to $targetPkg...", 4
            )
            if (!RootHelper.checkRoot()) {
                return@withContext failWithLog(
                    "Root access is required for WebView source migration."
                )
            }
            RootHelper.exec(
                "mkdir -p ${BrowserPaths.q(WORK_DIR)}; " +
                    "chmod 700 ${BrowserPaths.q(WORK_DIR)} 2>/dev/null || true; " +
                    ": > ${BrowserPaths.q(LOG_FILE)}; " +
                    "chmod 600 ${BrowserPaths.q(LOG_FILE)} 2>/dev/null || true"
            )
            journal.start(sourcePkg, targetPkg, "WEBVIEW_TO_${targetEngine.name}")
            appendLog("=== WebView source migration: $sourcePkg -> $targetPkg ($targetEngine) ===")

            val targetLabel = BrowserCatalog.labelFor(targetPkg)
            val targetType = TransferCapabilities.toBrowserType(targetEngine)
            if (targetType == null) {
                journal.end(20)
                return@withContext failWithLog("WebView sources can only migrate to Gecko or Chromium.")
            }
            val requestedAdapter = SourceAdapterId.fromId(sourceAdapterId)
            val sourceProfile = WebViewSourceAdapters.resolve(sourcePkg, includeGeneric = true)
            if (sourceProfile == null ||
                (requestedAdapter != null && requestedAdapter != sourceProfile.adapter)
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "Could not locate readable WebView source data for $sourcePkg. " +
                        "Open the source app once where supported, then retry."
                )
            }
            val adapter = WebViewSourceAdapters.forId(sourceProfile.adapter)

            var targetChromium = if (targetType == BrowserType.CHROMIUM) {
                BrowserPaths.chromiumProfile(targetPkg)
            } else {
                null
            }
            var targetGecko = if (targetType == BrowserType.GECKO) {
                BrowserPaths.geckoProfile(targetPkg)
            } else {
                null
            }
            val targetNeedsInit =
                (targetType == BrowserType.CHROMIUM &&
                    (targetChromium == null || !BrowserPaths.exists(targetChromium.history))) ||
                    (targetType == BrowserType.GECKO &&
                        (targetGecko == null || !BrowserPaths.exists(targetGecko.placesDb)))
            if (targetNeedsInit) {
                emit(
                    onProgress, 0, "WebView source",
                    "Target has no profile yet. Opening $targetPkg once; finish its setup if shown...", 8
                )
                if (targetType == BrowserType.CHROMIUM) {
                    BrowserPaths.ensureChromiumProfile(targetPkg)
                } else {
                    BrowserPaths.ensureGeckoProfile(targetPkg)
                }
                delay(1_500)
                if (targetType == BrowserType.CHROMIUM) {
                    targetChromium = BrowserPaths.chromiumProfile(targetPkg)
                } else {
                    targetGecko = BrowserPaths.geckoProfile(targetPkg)
                }
            }
            if (targetType == BrowserType.CHROMIUM &&
                (targetChromium == null || !BrowserPaths.exists(targetChromium.history))
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "$targetLabel History not found for $targetPkg. Open the target browser " +
                        "once, finish its first-run/setup screen, browse a page, close it, then retry."
                )
            }
            if (targetType == BrowserType.GECKO &&
                (targetGecko == null || !BrowserPaths.exists(targetGecko.placesDb))
            ) {
                journal.end(20)
                return@withContext failWithLog(
                    "Target profile is not ready for $targetPkg. Open the target browser once, " +
                        "complete any first-run/setup screen, close it, then retry. " +
                        "Geckorium will not copy data into an unused synthetic profile."
                )
            }

            val caps = TransferCapabilities.forPair(
                EngineKind.WEBVIEW, targetEngine, targetPkg, sourceProfile.adapter.id
            )
            fun allowed(category: TransferCategory): Boolean =
                caps.firstOrNull { it.category == category }?.copiesData == true
            val wantHistory = options.includeHistory && allowed(TransferCategory.HISTORY)
            val wantBookmarks = options.includeBookmarks && allowed(TransferCategory.BOOKMARKS)
            val wantCookies = options.includeCookies && allowed(TransferCategory.COOKIES)
            val wantTabs = options.includeOpenTabs && allowed(TransferCategory.OPEN_TABS)
            if (options.includeHistory && !wantHistory) {
                warnings.add("History is not available from this WebView source.")
            }
            if (options.includeBookmarks && !wantBookmarks) {
                warnings.add("Bookmarks are not available from this WebView source.")
            }
            if (options.includeOpenTabs && !wantTabs) {
                warnings.add("Open tabs are not available from this WebView source.")
            }
            if (options.includeCookies && !wantCookies) {
                warnings.add("Cookies are not available from this WebView source.")
            }
            if (options.includePasswords) {
                warnings.add("Passwords are not available from WebView sources.")
            }
            if (options.includeExtensions) {
                warnings.add("Extensions are not available from WebView sources.")
            }

            emit(onProgress, 0, "WebView source", "Stopping source and target apps...", 10)
            RootHelper.exec(
                "input keyevent 3 >/dev/null 2>&1 || true; " +
                    "am start -a android.intent.action.MAIN -c android.intent.category.HOME " +
                    ">/dev/null 2>&1 || true; sleep 3; " +
                    "am force-stop ${BrowserPaths.q(sourcePkg)}; sleep 1; " +
                    "am force-stop ${BrowserPaths.q(targetPkg)}"
            )

            val cached = mutableMapOf<String, String>()
            val cacheProfile = sourceProfile.copy(
                historyDb = if (wantHistory) {
                    cacheWebViewDb(sourceProfile.historyDb, "webview_history.db", cached)
                } else {
                    null
                },
                tabsDb = if (wantTabs) {
                    cacheWebViewDb(sourceProfile.tabsDb, "webview_tabs.db", cached)
                } else {
                    null
                },
                bookmarksDb = if (wantBookmarks) {
                    cacheWebViewDb(sourceProfile.bookmarksDb, "webview_bookmarks.db", cached)
                } else {
                    null
                },
                cookiesDb = if (wantCookies) {
                    cacheWebViewDb(sourceProfile.cookiesDb, "webview_cookies.db", cached)
                } else {
                    null
                }
            )
            val sourceData = adapter.read(
                profile = cacheProfile,
                rows = AndroidSqliteRowReader(),
                readCookies = { path -> CrossEngineConverter.readChromiumCookies(path) },
                nowMillis = System.currentTimeMillis()
            )
            warnings.addAll(sourceData.warnings)
            val places = if (wantHistory) sourceData.places else emptyList()
            val bookmarks = if (wantBookmarks) sourceData.bookmarks else emptyList()
            val tabs = if (wantTabs) sourceData.tabs else emptyList()
            val cookies = if (wantCookies) sourceData.cookies else emptyList()
            if (wantCookies && sourceData.encryptedCookiesSkipped > 0) {
                val hosts = sourceData.encryptedCookieHosts.take(8).joinToString(", ")
                val extra = if (sourceData.encryptedCookieHosts.size > 8) {
                    " (+${sourceData.encryptedCookieHosts.size - 8} more)"
                } else {
                    ""
                }
                warnings.add(
                    "${sourceData.encryptedCookiesSkipped} encrypted WebView cookie(s) were skipped" +
                        (if (hosts.isNotBlank()) " for $hosts$extra" else "") +
                        "; those sites may ask you to sign in again."
                )
            }
            if (places.isEmpty() && bookmarks.isEmpty() && tabs.isEmpty() && cookies.isEmpty()) {
                journal.end(20)
                return@withContext failWithLog(
                    "No readable WebView data was found for the selected categories in " +
                        "$sourcePkg. Open the source app once where supported, then retry."
                )
            }

            val spaceError = checkFreeSpace(
                targetGecko?.let { it.profileDir ?: it.filesDir },
                targetChromium?.profileDir
            )
            if (spaceError != null) {
                journal.end(20)
                return@withContext failWithLog(spaceError)
            }

            emit(onProgress, 0, "WebView source", "Backing up target data...", 14)
            val backup = backupTarget(
                targetPkg, targetType, targetChromium, targetGecko, options.fullBackupHash
            )
            if (backup == null) {
                journal.end(20)
                val message = "Could not create a target backup. Migration stopped before " +
                    "changing $targetPkg."
                appendLog("FAILED: $message")
                return@withContext MigrationResult.Failure(message, "", LOG_FILE, Aftermath.UNTOUCHED)
            }
            backupPath = backup
            journal.backup(backup)
            cacheRoot.mkdirs()
            journal.markTargetChanged()

            var failureMessage: String? = null
            ledger.begin(TransferCategory.HISTORY)
            if (places.isNotEmpty() || bookmarks.isNotEmpty()) {
                emit(onProgress, 1, "Importing WebView data", "Writing history and bookmarks...", 55)
                if (targetType == BrowserType.GECKO) {
                    val gecko = targetGecko!!
                    val targetPlaces = exportToCache(gecko.placesDb, "webview_target_places.db")
                    if (targetPlaces == null) {
                        failureMessage = "Could not copy the target places.sqlite"
                    } else {
                        val imported = CrossEngineConverter.importIntoGecko(
                            targetPlaces, ChromiumData(places, bookmarks)
                        )
                        if (!imported.success) {
                            failureMessage = imported.message
                        } else if (!writeToTarget(targetPlaces, gecko.placesDb, targetPkg)) {
                            failureMessage = "Could not write the target places.sqlite"
                        } else {
                            ledger.moved(TransferCategory.HISTORY, imported.visits.toLong())
                            ledger.moved(
                                TransferCategory.BOOKMARKS,
                                imported.bookmarks.toLong(), imported.bookmarksSkipped.toLong()
                            )
                            appendLog("WebView import into $targetLabel: ${imported.message}")
                        }
                    }
                } else {
                    val chromium = targetChromium!!
                    val targetHistory = exportToCache(chromium.history, "webview_target_history.db")
                    if (targetHistory == null) {
                        failureMessage = "$targetLabel History not found. Open the target browser once, then retry."
                    } else {
                        val imported = CrossEngineConverter.importIntoChromium(
                            targetHistory, GeckoData(places, bookmarks)
                        )
                        if (!imported.success) {
                            failureMessage = imported.message
                        } else if (!writeToTarget(targetHistory, chromium.history, targetPkg)) {
                            failureMessage = "Could not write the target History database"
                        } else {
                            ledger.moved(TransferCategory.HISTORY, imported.visits.toLong())
                            appendLog("WebView import into $targetLabel: ${imported.message}")
                            if (bookmarks.isNotEmpty()) {
                                val raw = readRootText(chromium.bookmarks)
                                val merged = CrossEngineConverter.mergeChromiumBookmarks(raw, bookmarks)
                                if (!writeTextToTarget(merged.json, chromium.bookmarks, targetPkg)) {
                                    failureMessage = "Could not write the target Bookmarks file"
                                } else {
                                    ledger.moved(
                                        TransferCategory.BOOKMARKS,
                                        merged.added.toLong(), merged.skipped.toLong()
                                    )
                                    RootHelper.exec(
                                        "rm -f ${BrowserPaths.q(chromium.bookmarks + ".bak")} " +
                                            "${BrowserPaths.q(chromium.bookmarks + ".tmp")}"
                                    )
                                    appendLog(
                                        "Merged ${merged.added} bookmark(s) into $targetLabel" +
                                            if (merged.skipped > 0) {
                                                " (${merged.skipped} duplicate(s) skipped)."
                                            } else {
                                                "."
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (failureMessage == null) {
                ledger.finish(TransferCategory.HISTORY)
                ledger.finish(TransferCategory.BOOKMARKS)
                ledger.begin(TransferCategory.COOKIES)
            }
            if (failureMessage == null && cookies.isNotEmpty()) {
                emit(onProgress, 2, "Importing cookies", "Writing WebView cookies...", 70)
                val targetCookiePath = if (targetType == BrowserType.CHROMIUM) {
                    targetChromium?.let { BrowserPaths.chromiumCookies(it) }
                } else {
                    targetGecko?.let { BrowserPaths.geckoCookies(it) }
                }
                if (targetCookiePath == null) {
                    warnings.add(
                        "Target has no cookie database yet; WebView cookies were not imported. " +
                            "Open the target browser once and retry for cookies."
                    )
                } else {
                    val cookieCopy = exportToCache(targetCookiePath, "webview_target_cookies.db")
                    if (cookieCopy == null) {
                        warnings.add("Could not copy the target cookie database; cookies were not imported.")
                    } else {
                        val imported = try {
                            if (targetType == BrowserType.CHROMIUM) {
                                CrossEngineConverter.importCookiesIntoChromium(
                                    cookieCopy, cookies, targetLabel
                                )
                            } else {
                                CrossEngineConverter.importCookiesIntoGecko(
                                    cookieCopy, cookies, targetLabel
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            warnings.add("WebView cookie import failed: ${e.message}")
                            null
                        }
                        if (imported != null) {
                            if (imported.imported == 0) {
                                warnings.add(imported.message)
                            } else if (!writeToTarget(cookieCopy, targetCookiePath, targetPkg)) {
                                warnings.add("Could not write target cookies; WebView cookies were not imported.")
                                ledger.failed(TransferCategory.COOKIES, "write")
                            } else {
                                ledger.moved(
                                    TransferCategory.COOKIES,
                                    imported.imported.toLong(),
                                    (imported.skipped + sourceData.encryptedCookiesSkipped).toLong()
                                )
                                warnings.add(imported.message)
                                val google = CrossEngineConverter.googleAuthCookieCount(cookies)
                                if (google > 0) {
                                    warnings.add(
                                        "Google sign-in cookies: $google were included in the " +
                                            "WebView import. Open google.com in $targetLabel and verify the session."
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (failureMessage == null) {
                ledger.finish(TransferCategory.COOKIES)
                ledger.begin(TransferCategory.OPEN_TABS)
            }
            if (failureMessage == null && tabs.isNotEmpty()) {
                emit(
                    onProgress, 3, "Open tabs",
                    "Opening ${tabs.size} WebView source tab(s) in the target browser...", 90
                )
                val openTabs = tabs.mapIndexed { index, tab ->
                    TabMigrator.OpenTab(
                        url = tab.url,
                        title = tab.title,
                        windowIndex = 0,
                        tabIndex = if (tab.order >= 0) tab.order else index,
                        lastAccessMillis = tab.lastAccessMillis
                    )
                }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val listPath = writeWorkText(
                    openTabs.joinToString("\n") { "${it.title}\t${it.url}" },
                    "$WORK_DIR/open_tabs_$stamp.txt"
                )
                if (listPath != null) warnings.add("Open-tab URL list: $listPath")
                val opened = TabMigrator.openInTarget(targetPkg, openTabs)
                countTabs(opened.opened, openTabs.size)
                if (opened.opened > 0) {
                    warnings.add(
                        "Open tabs were launched as new tabs in the target browser. " +
                            "Tab groups, pinned state, and per-tab back/forward history are not preserved."
                    )
                    opened.warning?.let { warnings.add(it) }
                    val timed = opened.openedTabs.filter { it.lastAccessMillis > 0 }
                    if (timed.isNotEmpty()) {
                        val repaired = repairRestoredTabVisits(
                            targetPkg = targetPkg,
                            targetEngine = targetType,
                            targetChromium = targetChromium,
                            targetGecko = targetGecko,
                            tabs = opened.openedTabs,
                            openedAtMillis = opened.openedAtMillis,
                            warnings = warnings
                        )
                        if (repaired > 0) {
                            warnings.add(
                                "Restored $repaired open-tab history visit(s) to their original " +
                                    "browsing dates instead of the migration time."
                            )
                        } else {
                            warnings.add(
                                "Open tabs could not be re-dated; they appear in the target " +
                                    "history at migration time."
                            )
                        }
                    } else {
                        warnings.add(
                            "The WebView source did not record access times for its open tabs, " +
                                "so they appear in the target history at migration time."
                        )
                    }
                } else {
                    warnings.add(
                        opened.warning ?: "The target browser did not accept any open-tab intents."
                    )
                }
            }

            if (failureMessage != null) {
                appendLog("FAILED: $failureMessage")
                android.util.Log.e("Geckorium", "WebView migration failed: $failureMessage")
                val rolledBack = backupPath?.let { rollbackCrossEngineBackup(it) } ?: false
                journal.end(if (rolledBack) 21 else 22)
                val detail = if (rolledBack) {
                    "$failureMessage\nThe target was restored from backup: $backupPath"
                } else {
                    "$failureMessage\nRollback incomplete; target backup: $backupPath"
                }
                return@withContext MigrationResult.Failure(
                    detail, "", LOG_FILE, aftermath(journal, rolledBack)
                )
            }

            val summary = "WebView source transfer completed. Imported " +
                "${places.size} history item(s), ${bookmarks.size} bookmark(s), " +
                "${tabs.size} tab(s), ${cookies.size} cookie(s). Backup: $backupPath"
            appendLog(summary)
            for (warning in warnings) appendLog("WARN: $warning")
            journal.end(0)
            android.util.Log.i("Geckorium", "WebView source migration completed")
            MigrationResult.Success(summary, warnings.distinct(), LOG_FILE)
        } catch (e: TransferCancelled) {
            finishCancelled(journal, backupPath)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            var rolledBack = true
            if (journal.started) {
                if (journal.targetChanged && !backupPath.isNullOrBlank()) {
                    rolledBack = rollbackCrossEngineBackup(backupPath!!)
                }
                journal.end(
                    when {
                        !journal.targetChanged -> 20
                        rolledBack -> 21
                        else -> 22
                    }
                )
            }
            appendLog("ERROR: ${e.message}")
            android.util.Log.e("Geckorium", "WebView migration error: ${e.message}", e)
            MigrationResult.Failure(
                "WebView migration error: ${e.message}",
                e.stackTraceToString().take(1500),
                LOG_FILE,
                aftermath(journal, rolledBack)
            )
        } finally {
            cleanupCache()
        }
    }

    private suspend fun cacheWebViewDb(
        source: String?,
        name: String,
        cached: MutableMap<String, String>
    ): String? {
        if (source.isNullOrBlank()) return null
        cached[source]?.let { return it }
        val local = exportToCache(source, name) ?: return null
        cached[source] = local
        return local
    }

    /**
     * Open tabs are read from the source engine's session files and launched
     * in the target browser as ordinary VIEW intents. This is intentionally
     * not a binary session-file transplant: SNSS and MozLz4 session formats
     * are private, engine-specific, and unsafe to write across browsers.
     */
    private suspend fun restoreOpenTabs(
        sourceEngine: BrowserType,
        sourceChromium: ChromiumProfile?,
        sourceGecko: GeckoProfile?,
        targetEngine: BrowserType,
        targetChromium: ChromiumProfile?,
        targetGecko: GeckoProfile?,
        targetPkg: String,
        onProgress: suspend (MigrationResult.Progress) -> Unit,
        warnings: MutableList<String>
    ): String? {
        ledger.begin(TransferCategory.OPEN_TABS)
        emit(onProgress, 4, "Open tabs", "Reading source browser tabs...", 92)
        val read = try {
            when (sourceEngine) {
                BrowserType.CHROMIUM -> {
                    val profile = sourceChromium
                    if (profile == null) TabMigrator.ReadResult(
                        emptyList(), "Source Chromium profile is unavailable."
                    ) else TabMigrator.collectChromium(profile) { source, name ->
                        exportToCache(source, name)
                    }
                }
                BrowserType.GECKO -> {
                    val profile = sourceGecko
                    if (profile == null) TabMigrator.ReadResult(
                        emptyList(), "Source Gecko profile is unavailable."
                    ) else TabMigrator.collectGecko(profile) { source, name ->
                        exportToCache(source, name)
                    }
                }
                else -> TabMigrator.ReadResult(
                    emptyList(), "Unsupported source engine for open tabs."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TabMigrator.ReadResult(emptyList(), "Could not read open tabs: ${e.message}")
        }

        if (read.tabs.isEmpty()) {
            read.warning?.let {
                warnings.add(it)
                ledger.partial(TransferCategory.OPEN_TABS, it)
            } ?: ledger.moved(TransferCategory.OPEN_TABS, 0)
            ledger.finish(TransferCategory.OPEN_TABS)
            return null
        }

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val listPath = writeWorkText(
            read.tabs.joinToString("\n") { "${it.title}\t${it.url}" },
            "$WORK_DIR/open_tabs_$stamp.txt"
        )
        if (listPath != null) {
            warnings.add("Open-tab URL list: $listPath")
        }

        emit(
            onProgress, 4, "Open tabs",
            "Opening ${read.tabs.size} source tab(s) in the target browser...",
            96
        )
        val opened = TabMigrator.openInTarget(targetPkg, read.tabs)
        countTabs(opened.opened, read.tabs.size)
        if (opened.opened > 0) {
            warnings.add(
                "Open tabs were launched as new tabs in the target browser. " +
                    "Tab groups, pinned state, and per-tab back/forward history are not preserved."
            )
            if (opened.warning != null) warnings.add(opened.warning)

            val timedTabs = opened.openedTabs.filter { it.lastAccessMillis > 0 }
            if (timedTabs.isNotEmpty()) {
                emit(
                    onProgress, 4, "Open tabs",
                    "Restoring the original visit dates for ${timedTabs.size} tab(s)...", 97
                )
                val repaired = repairRestoredTabVisits(
                    targetPkg = targetPkg,
                    targetEngine = targetEngine,
                    targetChromium = targetChromium,
                    targetGecko = targetGecko,
                    tabs = opened.openedTabs,
                    openedAtMillis = opened.openedAtMillis,
                    warnings = warnings
                )
                if (repaired > 0) {
                    warnings.add(
                        "Restored $repaired open-tab history visit(s) to their original " +
                            "browsing dates instead of the migration time."
                    )
                } else {
                    warnings.add(
                        "Open tabs could not be re-dated; they appear in the target history " +
                            "at migration time. Imported history still keeps its original dates."
                    )
                }
            } else {
                warnings.add(
                    "The source browser did not record access times for its open tabs, " +
                        "so they appear in the target history at migration time."
                )
            }
            return "Opened ${opened.opened} of ${read.tabs.size} source tab(s) in the target browser."
        }

        warnings.add(opened.warning ?: "The target browser did not accept any open-tab intents.")
        return null
    }

    /**
     * VIEW intents insert a history visit at the moment the tab opens. Once
     * the target has flushed its session, stop it, rewrite those new visits
     * to the source tab timestamps, and start it again. This keeps the tab
     * list and its original dates instead of showing every restored tab as
     * "visited just now".
     */
    private suspend fun repairRestoredTabVisits(
        targetPkg: String,
        targetEngine: BrowserType,
        targetChromium: ChromiumProfile?,
        targetGecko: GeckoProfile?,
        tabs: List<TabMigrator.OpenTab>,
        openedAtMillis: Long,
        warnings: MutableList<String>
    ): Int {
        val now = System.currentTimeMillis()
        // Access times from the session file are Unix milliseconds. Reject
        // obviously broken values instead of writing year-1601 or future
        // history rows into the target.
        val timed = tabs.filter {
            CrossEngineConverter.isValidTabAccessMillis(it.lastAccessMillis, now)
        }
        if (timed.isEmpty()) return 0
        // Only visits created by the launch are candidates. Imported history
        // was written before the target launched, so any visit timestamp at
        // or after openedAtMillis must come from the tab intents. Do not use a
        // negative margin: a tab visited just before migration would already
        // have an imported row inside the rewrite window.
        val since = if (openedAtMillis > 0) openedAtMillis else now

        val dbPath = when (targetEngine) {
            BrowserType.CHROMIUM -> targetChromium?.history
                ?: BrowserPaths.chromiumProfile(targetPkg)?.history
            BrowserType.GECKO -> targetGecko?.placesDb
                ?: BrowserPaths.geckoProfile(targetPkg)?.placesDb
            else -> null
        }
        if (dbPath == null) {
            warnings.add("Open-tab dates: target history database was not found.")
            return 0
        }

        // A cold browser start writes the VIEW-intent history visits
        // asynchronously, often several seconds after am start returns. Wait
        // for them to land before force-stopping the target; otherwise the
        // rewrite finds no rows, returns 0, and the target writes fresh
        // migration-time visits when it restarts.
        val urls = timed.map { it.url }
        val expected = urls.distinct().size
        var seen = 0
        val deadline = System.currentTimeMillis() + TAB_VISIT_WAIT_MS
        while (true) {
            val probe = exportToCache(dbPath, "tab_visit_probe.db")
            if (probe != null) {
                seen = try {
                    when (targetEngine) {
                        BrowserType.CHROMIUM ->
                            CrossEngineConverter.countChromiumTabVisitsSince(
                                probe, urls, since
                            )
                        BrowserType.GECKO ->
                            CrossEngineConverter.countGeckoTabVisitsSince(
                                probe, urls, since
                            )
                        else -> 0
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
                if (seen >= expected) break
            }
            if (System.currentTimeMillis() >= deadline) break
            delay(TAB_VISIT_POLL_MS)
        }
        if (seen < expected) {
            warnings.add(
                "Open-tab dates: target recorded $seen of $expected new tab visit(s) " +
                    "within ${TAB_VISIT_WAIT_MS / 1000}s."
            )
        }

        // Let the target write its session on pause before force-stopping it.
        RootHelper.exec(
            "input keyevent 3 >/dev/null 2>&1 || true; " +
                "am start -a android.intent.action.MAIN -c android.intent.category.HOME " +
                ">/dev/null 2>&1 || true; sleep 2; " +
                "am force-stop ${BrowserPaths.q(targetPkg)}; sleep 1"
        )

        val local = exportToCache(dbPath, "tab_visit_repair.db")
        if (local == null) {
            warnings.add("Open-tab dates: target history could not be copied for repair.")
            restartTarget(targetPkg)
            return 0
        }
        val visits = timed.map {
            TabVisit(it.url, it.lastAccessMillis)
        }
        val rewriteErrors = mutableListOf<String>()
        val repaired = try {
            when (targetEngine) {
                BrowserType.CHROMIUM ->
                    CrossEngineConverter.repairChromiumTabVisits(local, visits, since) {
                        rewriteErrors.add(it)
                    }
                BrowserType.GECKO ->
                    CrossEngineConverter.repairGeckoTabVisits(local, visits, since) {
                        rewriteErrors.add(it)
                    }
                else -> 0
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warnings.add("Open-tab dates: repair failed (${e.message}).")
            0
        }
        if (rewriteErrors.isNotEmpty()) {
            warnings.add(
                "Open-tab dates: ${rewriteErrors.distinct().joinToString("; ")}."
            )
        }

        var applied = repaired
        if (repaired > 0 && !writeToTarget(local, dbPath, targetPkg)) {
            warnings.add("Open-tab dates: repaired history could not be written back.")
            applied = 0
        }

        // Leave the target running, as it was before the repair.
        restartTarget(targetPkg)
        return applied
    }

    private fun countTabs(opened: Int, total: Int) {
        ledger.moved(
            TransferCategory.OPEN_TABS, opened.toLong(), (total - opened).coerceAtLeast(0).toLong()
        )
        if (opened == 0) ledger.failed(TransferCategory.OPEN_TABS, "The target did not open any tab")
        else ledger.finish(TransferCategory.OPEN_TABS)
    }

    private suspend fun restartTarget(pkg: String) {
        RootHelper.exec(
            "am start -a android.intent.action.MAIN " +
                "-c android.intent.category.LAUNCHER -p ${BrowserPaths.q(pkg)} " +
                ">/dev/null 2>&1 || true"
        )
    }

    private suspend fun migrateExtensionInventory(
        sourcePkg: String,
        targetPkg: String,
        sourceEngine: BrowserType,
        targetEngine: BrowserType,
        sourceChromium: ChromiumProfile?,
        sourceGecko: GeckoProfile?,
        targetChromium: ChromiumProfile?,
        targetGecko: GeckoProfile?,
        options: MigrationOptions,
        onProgress: suspend (MigrationResult.Progress) -> Unit,
        warnings: MutableList<String>,
        pendingStoreUrls: MutableList<String>
    ): String? {
        ledger.begin(TransferCategory.EXTENSIONS)
        return try {
            val source = when (sourceEngine) {
                BrowserType.CHROMIUM -> sourceChromium?.let {
                    ExtensionMigrator.collectChromium(it)
                }.orEmpty()
                BrowserType.GECKO -> sourceGecko?.let {
                    ExtensionMigrator.collectGecko(it)
                }.orEmpty()
                else -> emptyList()
            }
            val target = when (targetEngine) {
                BrowserType.CHROMIUM -> targetChromium?.let {
                    ExtensionMigrator.collectChromium(it)
                }.orEmpty()
                BrowserType.GECKO -> targetGecko?.let {
                    ExtensionMigrator.collectGecko(it)
                }.orEmpty()
                else -> emptyList()
            }

            val report = ExtensionMigrator.buildReport(
                sourceEngine, targetEngine, source, target,
                targetPackage = targetPkg,
                options = options
            )
            if (report.source.isEmpty()) {
                warnings.add("No source extensions were found to inventory.")
                ledger.moved(TransferCategory.EXTENSIONS, 0)
                ledger.finish(TransferCategory.EXTENSIONS)
                return null
            }

            // Firefox -> Chromium is the direction where reinstallation and
            // storage conversion are technically possible. Run the bridge only
            // for extensions the user selected whose eligibility says BRIDGE.
            val selectedForBridge = report.decisions
                .filter { it.selected && it.usesStoreBridge }
                .map { it.extension }
            val bridge = if (sourceEngine == BrowserType.GECKO &&
                targetEngine == BrowserType.CHROMIUM &&
                sourceGecko != null && targetChromium != null &&
                selectedForBridge.isNotEmpty()
            ) {
                bridgeGeckoExtensions(
                    sourceGecko, targetChromium, targetPkg, selectedForBridge, target,
                    onProgress, warnings, pendingStoreUrls
                )
            } else {
                emptyList()
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val jsonPath = writeWorkText(
                report.json,
                "$WORK_DIR/extension_report_$stamp.json"
            )
            val htmlPath = writeWorkText(
                report.html,
                "$WORK_DIR/extension_report_$stamp.html"
            )
            warnings.addAll(report.warnings)
            val archive = exportExtensionData(
                sourceEngine, sourceChromium, sourceGecko, stamp
            )
            if (archive != null) {
                warnings.add(
                    "Raw extension data backup: $archive"
                )
            }
            val targetLabel = BrowserCatalog.labelFor(targetPkg)
            if (bridge.isNotEmpty()) {
                warnings.add(
                    ExtensionOutcomeMessages.bridgeSummary(
                        targetLabel = targetLabel,
                        converted = bridge.count { it.imported > 0 },
                        installed = bridge.count { it.alreadyInstalled },
                        installedNoData = bridge.count { it.alreadyInstalled && it.imported == 0 },
                        crxCount = bridge.count { it.crxPath != null }
                    )
                )
            }
            val path = htmlPath ?: jsonPath
            ledger.moved(
                TransferCategory.EXTENSIONS, report.decisions.count { it.selected }.toLong()
            )
            ledger.finish(TransferCategory.EXTENSIONS)
            if (path != null) {
                warnings.add("Extension report: $path")
                if (bridge.isNotEmpty()) {
                    val lines = bridge.joinToString("\n") { it.describe() }
                    val bridgePath = writeWorkText(
                        lines,
                        "$WORK_DIR/extension_bridge_$stamp.txt"
                    )
                    if (bridgePath != null) {
                        warnings.add("Extension bridge log: $bridgePath")
                    }
                }
            } else {
                warnings.add("Could not write the extension report to $WORK_DIR.")
            }
            path
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warnings.add("Extension inventory failed: ${e.message}")
            ledger.failed(TransferCategory.EXTENSIONS, e.message.orEmpty())
            null
        }
    }

    private data class BridgeOutcome(
        val sourceName: String,
        val targetId: String,
        val targetName: String,
        val storeUrl: String,
        val imported: Int,
        val crxPath: String?,
        val alreadyInstalled: Boolean = false,
        val warning: String? = null
    ) {
        fun describe(): String = buildString {
            append(sourceName)
            append(" -> ")
            append(targetName)
            append(" (")
            append(targetId)
            append(") imported=")
            append(imported)
            if (alreadyInstalled) append(" already-installed")
            append(" crx=")
            append(crxPath ?: "-")
            append(" store=")
            append(storeUrl)
            if (!warning.isNullOrBlank()) {
                append(" warning=")
                append(warning)
            }
        }
    }

    /**
     * Resolve each source extension in the extension store, download the CRX
     * and convert Firefox storage.local into Chromium LevelDB. Store pages are
     * queued in [pendingStoreUrls] and opened after the tab restore, because
     * TabMigrator force-stops the target while launching the source tabs.
     */
    private suspend fun bridgeGeckoExtensions(
        sourceGecko: GeckoProfile,
        targetChromium: ChromiumProfile,
        targetPkg: String,
        source: List<ExtensionMigrator.Extension>,
        target: List<ExtensionMigrator.Extension>,
        onProgress: suspend (MigrationResult.Progress) -> Unit,
        warnings: MutableList<String>,
        pendingStoreUrls: MutableList<String>
    ): List<BridgeOutcome> {
        // Do not cap the list: a dropped extension is silent data loss. The
        // progress screen shows one extension at a time and each has its own
        // 90-second timeout, so a large profile degrades gracefully.
        val candidates = source.filter { it.enabled }.distinctBy { it.id }
        if (candidates.isEmpty()) return emptyList()
        val outcomes = mutableListOf<BridgeOutcome>()

        // Every importData() writes a LevelDB under the target profile. The
        // target was stopped before the migration, but be defensive: a prior
        // step or a stray launch must not race that write.
        RootHelper.exec(
            "am force-stop ${BrowserPaths.q(targetPkg)} >/dev/null 2>&1 || true; sleep 1"
        )

        for ((index, ext) in candidates.withIndex()) {
            emit(
                onProgress, 4, "Extensions",
                "Resolving ${ext.name} (${index + 1}/${candidates.size})...",
                88
            )
            val outcome = try {
                withTimeoutOrNull(90_000) {
                    bridgeOneGeckoExtension(
                        sourceGecko, targetChromium, targetPkg, ext, target, warnings
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BridgeOutcome(
                    ext.name, "", ext.name, "", 0, null,
                    warning = "bridge error: ${e.message}"
                )
            }
            if (outcome == null) {
                warnings.add("${ext.name}: extension bridge timed out.")
                outcomes.add(
                    BridgeOutcome(
                        ext.name, "", ext.name, "", 0, null,
                        warning = "timed out"
                    )
                )
            } else {
                outcome.warning?.let {
                    if (!it.isBlank()) warnings.add("${ext.name}: $it")
                }
                outcomes.add(outcome)
                if (outcome.storeUrl.isNotBlank()) {
                    pendingStoreUrls.add(outcome.storeUrl)
                }
            }
            delay(800)
        }
        return outcomes
    }

    private suspend fun bridgeOneGeckoExtension(
        sourceGecko: GeckoProfile,
        targetChromium: ChromiumProfile,
        targetPkg: String,
        ext: ExtensionMigrator.Extension,
        target: List<ExtensionMigrator.Extension>,
        warnings: MutableList<String>
    ): BridgeOutcome {
        // The exact same add-on may already be installed (same ID or name).
        // Resolving it through a web search and opening its store page would
        // risk installing it twice and writing settings into the wrong ID;
        // import straight into the installed extension instead.
        val installed = target.firstOrNull { it.id.equals(ext.id, ignoreCase = true) }
            ?: target.firstOrNull {
                it.normalizedName.isNotBlank() && it.normalizedName == ext.normalizedName
            }
        val targetLabel = BrowserCatalog.labelFor(targetPkg)
        if (installed != null) {
            val storageImport = importFirefoxStorage(
                sourceGecko, targetChromium, targetPkg, ext, installed.id, warnings
            )
            val outcomeWarning = ExtensionOutcomeMessages.installedWarning(
                imported = storageImport.imported,
                noData = storageImport.noData,
                failed = storageImport.failed,
                warning = storageImport.warning,
                existingPreserved = storageImport.existingPreserved
            )
            return BridgeOutcome(
                sourceName = ext.name,
                targetId = installed.id,
                targetName = installed.name,
                storeUrl = "",
                imported = storageImport.imported,
                crxPath = null,
                alreadyInstalled = true,
                warning = outcomeWarning
            )
        }

        val store = when (val resolved = ExtensionBridge.resolveStore(ext.name)) {
            is StoreResolution.Found -> resolved.match
            is StoreResolution.Blocked -> {
                val searchUrl = ExtensionBridge.storeSearchUrl(ext.name)
                return BridgeOutcome(
                    ext.name, "", ext.name, searchUrl, 0, null,
                    warning = ExtensionOutcomeMessages.lookupBlockedWarning(targetLabel)
                )
            }
            StoreResolution.NotFound -> {
                // Equivalent add-ons sometimes use a different store title.
                // Keep the search URL in the report and open it with the
                // other store pages after the target tab restore.
                val searchUrl = ExtensionBridge.storeSearchUrl(ext.name)
                return BridgeOutcome(
                    ext.name, "", ext.name, searchUrl, 0, null,
                    warning = ExtensionOutcomeMessages.unmatchedWarning(targetLabel)
                )
            }
        }

        val storageImport = importFirefoxStorage(
            sourceGecko, targetChromium, targetPkg, ext, store.id, warnings
        )
        var warning = storageImport.warning

        // Keep the downloaded package in app-private storage only. Users can
        // export it explicitly if a target build offers an Install CRX flow.
        val crx = try {
            ExtensionBridge.downloadCrx(store.id, store.name, cacheRoot)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (crx != null) {
            warning = listOfNotNull(
                warning,
                "CRX downloaded to app-private cache; no shared-storage copy was made"
            ).joinToString("; ")
        }

        return BridgeOutcome(
            sourceName = ext.name,
            targetId = store.id,
            targetName = store.name,
            storeUrl = store.storeUrl,
            imported = storageImport.imported,
            crxPath = crx,
            warning = warning
        )
    }

    private data class StorageImport(
        val imported: Int,
        val warning: String? = null,
        val noData: Boolean = false,
        val failed: Boolean = false,
        val existingPreserved: Int = 0
    )

    /**
     * Read Firefox storage.local and convert it into the target Chromium
     * extension's LevelDB. Kept separate so the already-installed path and the
     * store-install path cannot drift apart.
     */
    private suspend fun importFirefoxStorage(
        sourceGecko: GeckoProfile,
        targetChromium: ChromiumProfile,
        targetPkg: String,
        ext: ExtensionMigrator.Extension,
        targetId: String,
        warnings: MutableList<String>
    ): StorageImport {
        val storage = try {
            FirefoxStorageReader.read(sourceGecko, ext.id, cacheRoot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warnings.add("${ext.name}: extension storage read failed: ${e.message}")
            return StorageImport(
                imported = 0,
                warning = "storage read failed",
                failed = true
            )
        }
        if (storage == null || storage.values.isEmpty()) {
            return StorageImport(
                imported = 0,
                warning = "no storage.local data was found in the source browser",
                noData = true
            )
        }
        storage.warning?.let { warnings.add("${ext.name}: $it") }
        val result = ExtensionBridge.importData(
            targetPkg = targetPkg,
            targetProfileDir = targetChromium.profileDir,
            targetId = targetId,
            targetName = ext.name,
            values = storage.values,
            source = storage.source,
            cacheDir = cacheRoot,
            preserveExisting = true
        ) ?: return StorageImport(
            imported = 0,
            warning = "storage conversion produced no values",
            failed = true
        )
        val preservedOnly = result.valuesImported == 0 &&
            result.existingPreserved > 0 &&
            result.warning == "existing target settings preserved; no new keys to import"
        return StorageImport(
            imported = result.valuesImported,
            warning = result.warning,
            failed = result.warning != null && result.valuesImported == 0 && !preservedOnly,
            existingPreserved = result.existingPreserved
        )
    }

    /**
     * Open the store/search pages after the target tab restore. Doing this
     * earlier would be undone by TabMigrator.openInTarget(), which
     * force-stops the target before launching the source tabs.
     */
    private suspend fun openExtensionStorePages(pkg: String, urls: List<String>): Int {
        val unique = urls.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return 0
        val commands = mutableListOf<String>()
        unique.forEachIndexed { index, url ->
            commands.add(
                "am start ${if (index == 0) "-W " else ""}" +
                    "-a android.intent.action.VIEW " +
                    "-d ${BrowserPaths.q(url)} -p ${BrowserPaths.q(pkg)} " +
                    ">/dev/null 2>&1 && echo STORE_OK_$index || echo STORE_FAIL_$index"
            )
            commands.add("sleep 0.35")
        }
        val result = RootHelper.execMultiple(commands)
        return result.stdout.lineSequence()
            .count { it.trim().startsWith("STORE_OK_") }
    }

    private suspend fun exportExtensionData(
        engine: BrowserType,
        chromium: ChromiumProfile?,
        gecko: GeckoProfile?,
        stamp: String
    ): String? {
        val base = when (engine) {
            BrowserType.CHROMIUM -> chromium?.profileDir
            BrowserType.GECKO -> gecko?.profileDir ?: gecko?.filesDir
            else -> null
        } ?: return null
        val archive = "$WORK_DIR/extension_data_$stamp.tar.gz"
        val items = when (engine) {
            BrowserType.CHROMIUM -> listOf(
                "Local Extension Settings",
                "Sync Extension Settings",
                "Extension State",
                "Extension Rules",
                "IndexedDB/chrome-extension_*"
            )
            BrowserType.GECKO -> listOf(
                "extensions.json",
                "extension-preferences.json",
                "browser-extension-data",
                "storage/default/moz-extension+++*"
            )
            else -> return null
        }
        // The archive contains raw extension storage (cookies, tokens and
        // per-extension settings). Keep it only in the app-private work dir;
        // never copy it to shared storage where other apps could read it.
        val command = "cd ${BrowserPaths.q(base)} 2>/dev/null && " +
            "command -v tar >/dev/null 2>&1 && " +
            "tar -czf ${BrowserPaths.q(archive)} ${items.joinToString(" ")} " +
            "2>/dev/null; " +
            "if [ -s ${BrowserPaths.q(archive)} ]; then " +
            "chmod 600 ${BrowserPaths.q(archive)} 2>/dev/null || true; " +
            "echo __ARCHIVE_OK__; fi"
        val result = RootHelper.exec(command)
        return if (result.stdout.contains("__ARCHIVE_OK__") &&
            BrowserPaths.exists(archive)
        ) archive else null
    }

    private suspend fun writeWorkText(content: String, target: String): String? {
        cacheRoot.mkdirs()
        val temp = File(cacheRoot, "report_${System.currentTimeMillis()}.txt")
        return try {
            temp.writeText(content, Charsets.UTF_8)
            val result = RootHelper.execMultiple(
                listOf(
                    "mkdir -p ${BrowserPaths.q(WORK_DIR)}",
                    "cp -f ${BrowserPaths.q(temp.absolutePath)} ${BrowserPaths.q(target)}",
                    "chmod 600 ${BrowserPaths.q(target)}",
                    "command -v restorecon >/dev/null 2>&1 && " +
                        "restorecon -F ${BrowserPaths.q(target)} 2>/dev/null || true"
                )
            )
            if (!result.success) return null
            // The app process cannot stat files under WORK_DIR (root 0700),
            // so verify the copy through the same privileged shell.
            val verify = RootHelper.exec(
                "test -f ${BrowserPaths.q(target)} && echo GECKORIUM_REPORT_OK"
            )
            if (verify.success && verify.stdout.contains("GECKORIUM_REPORT_OK")) target else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            temp.delete()
        }
    }

    // ------------------------------------------------------------------
    //  Direction handlers
    // ------------------------------------------------------------------

    private suspend fun chromiumToGecko(
        targetPkg: String,
        source: ChromiumProfile,
        target: GeckoProfile,
        options: MigrationOptions,
        onProgress: suspend (MigrationResult.Progress) -> Unit,
        warnings: MutableList<String>,
        sourceLabel: String = "Source browser",
        targetLabel: String = "Target browser"
    ): ConversionResult {
        if (options.includeHistory) ledger.begin(TransferCategory.HISTORY)
        if (options.includeBookmarks) ledger.begin(TransferCategory.BOOKMARKS)
        emit(onProgress, 1, "Reading $sourceLabel", "Copying $sourceLabel History and Bookmarks...", 18)

        val history = if (options.includeHistory) {
            exportToCache(source.history, "chrome_history.db").also {
                if (it == null) warnings.add("$sourceLabel History not found; bookmarks will be imported if selected.")
            }
        } else {
            null
        }
        val bookmarksRaw = if (options.includeBookmarks) {
            readRootText(source.bookmarks).also {
                if (it == null) warnings.add("$sourceLabel Bookmarks file not found; history will be imported if selected.")
            }
        } else {
            null
        }

        val targetPlaces = exportToCache(target.placesDb, "gecko_places.db")
            ?: return ConversionResult(false, "Could not copy the target places.sqlite")

        val data = try {
            CrossEngineConverter.readChromium(history, bookmarksRaw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ConversionResult(false, "Could not read $sourceLabel data: ${e.message}")
        }

        if (data.places.isEmpty() && data.bookmarks.isEmpty()) {
            // Nothing to copy is a normal answer. The other categories go on.
            val selected = listOfNotNull(
                "history".takeIf { options.includeHistory },
                "bookmarks".takeIf { options.includeBookmarks }
            ).joinToString(" or ")
            val message = "$sourceLabel has no $selected to import."
            warnings.add(message)
            countPlaces(ConversionResult(true, message), options)
            return ConversionResult(true, message)
        }

        emit(onProgress, 2, "Importing into $targetLabel", "Writing bookmarks and history...", 55)
        val imported = CrossEngineConverter.importIntoGecko(targetPlaces, data)
        if (!imported.success) return imported

        emit(onProgress, 3, "Writing $targetLabel data", "Restoring places.sqlite...", 85)
        if (!writeToTarget(targetPlaces, target.placesDb, targetPkg)) {
            return ConversionResult(false, "Could not write the target places.sqlite")
        }

        countPlaces(imported, options)
        return ConversionResult(true, imported.message, warnings)
    }

    /** Publishes the history and bookmark counters of one finished import. */
    private fun countPlaces(result: ConversionResult, options: MigrationOptions) {
        if (options.includeHistory) {
            ledger.moved(TransferCategory.HISTORY, result.visits.toLong())
            ledger.finish(TransferCategory.HISTORY)
        }
        if (options.includeBookmarks) {
            // Duplicates stay in the target, so they are not "skipped" data.
            ledger.moved(TransferCategory.BOOKMARKS, result.bookmarks.toLong())
            ledger.finish(TransferCategory.BOOKMARKS)
        }
    }

    private suspend fun geckoToChromium(
        targetPkg: String,
        source: GeckoProfile,
        target: ChromiumProfile,
        options: MigrationOptions,
        onProgress: suspend (MigrationResult.Progress) -> Unit,
        warnings: MutableList<String>,
        sourceLabel: String = "Source browser",
        targetLabel: String = "Target browser"
    ): ConversionResult {
        if (options.includeHistory) ledger.begin(TransferCategory.HISTORY)
        if (options.includeBookmarks) ledger.begin(TransferCategory.BOOKMARKS)
        emit(onProgress, 1, "Reading $sourceLabel", "Copying $sourceLabel places.sqlite...", 18)

        val sourcePlaces = exportToCache(source.placesDb, "gecko_places.db")
            ?: return ConversionResult(false, "Could not copy the source places.sqlite")
        val targetHistory = exportToCache(target.history, "chromium_history.db")
            ?: return ConversionResult(
                false,
                "$targetLabel History not found. Open the target browser once, then retry."
            )
        val targetBookmarksRaw = if (options.includeBookmarks) {
            readRootText(target.bookmarks)
        } else {
            null
        }

        val full = try {
            CrossEngineConverter.readGecko(sourcePlaces)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ConversionResult(false, "Could not read $sourceLabel data: ${e.message}")
        }
        val data = full.copy(
            places = if (options.includeHistory) full.places else emptyList(),
            bookmarks = if (options.includeBookmarks) full.bookmarks else emptyList()
        )

        if (data.places.isEmpty() && data.bookmarks.isEmpty()) {
            // Nothing to copy is a normal answer. The other categories go on.
            val selected = listOfNotNull(
                "history".takeIf { options.includeHistory },
                "bookmarks".takeIf { options.includeBookmarks }
            ).joinToString(" or ")
            val message = "$sourceLabel has no $selected to import."
            warnings.add(message)
            countPlaces(ConversionResult(true, message), options)
            return ConversionResult(true, message)
        }

        emit(onProgress, 2, "Importing into $targetLabel", "Writing bookmarks and history...", 55)
        val imported = CrossEngineConverter.importIntoChromium(targetHistory, data)
        if (!imported.success) return imported

        emit(onProgress, 3, "Writing $targetLabel data", "Restoring History and Bookmarks...", 85)
        if (!writeToTarget(targetHistory, target.history, targetPkg)) {
            return ConversionResult(false, "Could not write the target History database")
        }

        var bookmarkMessage = ""
        var bookmarksAdded = 0
        if (options.includeBookmarks && data.bookmarks.isNotEmpty()) {
            val bookmarksJson = CrossEngineConverter.mergeChromiumBookmarks(
                targetBookmarksRaw, data.bookmarks
            )
            if (!writeTextToTarget(bookmarksJson.json, target.bookmarks, targetPkg)) {
                return ConversionResult(false, "Could not write the target Bookmarks file")
            }
            // Without checksum Chromium rebuilds it, but only if an old .bak does
            // not win the recovery path. The backup copy is in WORK_DIR already.
            RootHelper.exec(
                "rm -f ${BrowserPaths.q(target.bookmarks + ".bak")} " +
                    "${BrowserPaths.q(target.bookmarks + ".tmp")}"
            )
            bookmarksAdded = bookmarksJson.added
            bookmarkMessage = " ${bookmarksJson.added} new bookmark(s) were merged into $targetLabel" +
                " (${bookmarksJson.skipped} duplicate or already-present bookmark(s) skipped)."
        }

        countPlaces(imported.copy(bookmarks = bookmarksAdded), options)
        return ConversionResult(
            true,
            imported.message + bookmarkMessage,
            warnings
        )
    }

    // ------------------------------------------------------------------
    //  Site sessions / cookies
    // ------------------------------------------------------------------

    private suspend fun transferCookiesToGecko(
        source: ChromiumProfile,
        target: GeckoProfile,
        warnings: MutableList<String>,
        sourceLabel: String = "Source browser",
        targetLabel: String = "Target browser"
    ) {
        ledger.begin(TransferCategory.COOKIES)
        try {
            val sourcePath = BrowserPaths.chromiumCookies(source)
            val targetPath = BrowserPaths.geckoCookies(target)
            if (sourcePath == null) {
                return cookiesFailed(warnings, "$sourceLabel has no cookie database yet; website sessions could not be imported.")
            }
            if (targetPath == null) {
                return cookiesFailed(warnings, "$targetLabel has no cookie database yet; open it once, then migrate again for website sessions.")
            }
            val sourceCopy = exportToCache(sourcePath, "chrome_cookies.db") ?: run {
                return cookiesFailed(warnings, "Could not read $sourceLabel cookies; website sessions were not imported.")
            }
            val targetCopy = exportToCache(targetPath, "gecko_cookies.db") ?: run {
                return cookiesFailed(warnings, "Could not read $targetLabel cookies; website sessions were not imported.")
            }
            val read = try {
                CrossEngineConverter.readChromiumCookies(sourceCopy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return cookiesFailed(warnings, "$sourceLabel cookie read failed: ${e.message}")
            }
            if (read.cookies.isEmpty()) {
                return cookiesFailed(warnings, "$sourceLabel returned no readable cookies; website sessions were not imported.")
            }
            val result = CrossEngineConverter.importCookiesIntoGecko(targetCopy, read.cookies, targetLabel)
            if (result.imported == 0) {
                warnings.add(result.message)
                ledger.moved(TransferCategory.COOKIES, 0, result.skipped.toLong())
                ledger.finish(TransferCategory.COOKIES)
                return
            }
            val targetPkg = target.dataDir.substringAfterLast('/')
            if (!writeToTarget(targetCopy, targetPath, targetPkg)) {
                return cookiesFailed(warnings, "Could not write $targetLabel cookies; website sessions were not imported.")
            }
            warnings.add(result.message)
            ledger.moved(
                TransferCategory.COOKIES,
                result.imported.toLong(),
                (result.skipped + read.encryptedSkipped).toLong()
            )
            ledger.finish(TransferCategory.COOKIES)
            val googleCookies = CrossEngineConverter.googleAuthCookieCount(read.cookies)
            if (googleCookies > 0 && result.imported > 0) {
                warnings.add(
                    "Google sign-in cookies: $googleCookies were included in the import. " +
                        "Open google.com in $targetLabel and verify the session. Google's Android " +
                        "account is not copied; Firefox Account sign-in is handled separately."
                )
            }
            if (read.encryptedSkipped > 0) {
                val hosts = read.encryptedHosts
                val shown = hosts.take(8).joinToString(", ")
                val extra = if (hosts.size > 8) " (+${hosts.size - 8} more)" else ""
                warnings.add(
                    "${read.encryptedSkipped} encrypted $sourceLabel cookie(s) were skipped" +
                        (if (shown.isNotBlank()) " for $shown$extra" else "") +
                        "; those sites may ask you to sign in again."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cookiesFailed(warnings, "Cookie transfer failed: ${e.message}")
        }
    }

    private suspend fun transferCookiesToChromium(
        source: GeckoProfile,
        target: ChromiumProfile,
        warnings: MutableList<String>,
        sourceLabel: String = "Source browser",
        targetLabel: String = "Target browser"
    ) {
        ledger.begin(TransferCategory.COOKIES)
        try {
            val sourcePath = BrowserPaths.geckoCookies(source)
            val targetPath = BrowserPaths.chromiumCookies(target)
            if (sourcePath == null) {
                return cookiesFailed(warnings, "$sourceLabel has no cookie database; website sessions could not be imported.")
            }
            if (targetPath == null) {
                return cookiesFailed(warnings, "$targetLabel has no cookie database yet; open it once, then migrate again for website sessions.")
            }
            val sourceCopy = exportToCache(sourcePath, "gecko_cookies.db") ?: run {
                return cookiesFailed(warnings, "Could not read $sourceLabel cookies; website sessions were not imported.")
            }
            val targetCopy = exportToCache(targetPath, "chrome_cookies.db") ?: run {
                return cookiesFailed(warnings, "Could not read $targetLabel cookies; website sessions were not imported.")
            }
            val read = try {
                CrossEngineConverter.readGeckoCookies(sourceCopy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return cookiesFailed(warnings, "$sourceLabel cookie read failed: ${e.message}")
            }
            if (read.cookies.isEmpty()) {
                return cookiesFailed(warnings, "$sourceLabel returned no cookies; website sessions were not imported.")
            }
            val result = CrossEngineConverter.importCookiesIntoChromium(targetCopy, read.cookies, targetLabel)
            if (result.imported == 0) {
                warnings.add(result.message)
                ledger.moved(TransferCategory.COOKIES, 0, result.skipped.toLong())
                ledger.finish(TransferCategory.COOKIES)
                return
            }
            val targetPkg = target.dataDir.substringAfterLast('/')
            if (!writeToTarget(targetCopy, targetPath, targetPkg)) {
                return cookiesFailed(warnings, "Could not write $targetLabel cookies; website sessions were not imported.")
            }
            warnings.add(result.message)
            ledger.moved(
                TransferCategory.COOKIES,
                result.imported.toLong(),
                (result.skipped + read.encryptedSkipped).toLong()
            )
            ledger.finish(TransferCategory.COOKIES)
            val googleCookies = CrossEngineConverter.googleAuthCookieCount(read.cookies)
            if (googleCookies > 0 && result.imported > 0) {
                warnings.add(
                    "Google sign-in cookies: $googleCookies were included in the import. " +
                        "Open google.com in $targetLabel and verify the session. Google's Android " +
                        "account is not copied; $targetLabel can use the device account separately."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cookiesFailed(warnings, "Cookie transfer failed: ${e.message}")
        }
    }

    private fun cookiesFailed(warnings: MutableList<String>, reason: String) {
        warnings.add(reason)
        ledger.failed(TransferCategory.COOKIES, reason)
    }

    // ------------------------------------------------------------------
    //  Root file plumbing
    // ------------------------------------------------------------------

    private suspend fun backupTarget(
        targetPkg: String,
        engine: BrowserType,
        chromium: ChromiumProfile?,
        gecko: GeckoProfile?,
        fullHash: Boolean
    ): String? {
        val source = if (engine == BrowserType.CHROMIUM) chromium?.profileDir else gecko?.filesDir
        if (source == null) return null

        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val backupId = "backup_$stamp"
        val backup = "$WORK_DIR/$backupId"
        val dest = if (engine == BrowserType.CHROMIUM) {
            "$backup/target_original_profile"
        } else {
            "$backup/target_files"
        }
        val profile = chromium?.profileDir ?: gecko?.profileDir ?: gecko?.filesDir.orEmpty()
        val dataDir = chromium?.dataDir ?: gecko?.dataDir.orEmpty()
        val baseDir = if (engine == BrowserType.CHROMIUM) chromium?.baseDir.orEmpty() else ""
        val manifest = targetBackupManifest(
            targetPkg = targetPkg,
            engine = engine,
            profile = profile,
            dataDir = dataDir,
            baseDir = baseDir,
            backupId = backupId,
            createdAtMs = now,
            date = Date(now).toString()
        )

        val sharedSrc = if (engine == BrowserType.GECKO) {
            gecko?.let { "${it.dataDir}/shared_prefs" }
        } else {
            null
        }
        val localStorage = if (engine == BrowserType.CHROMIUM) {
            chromium?.let { "${it.baseDir}/Local State" }
        } else {
            null
        }
        val backupCmd = targetBackupScript(
            backup = backup,
            source = source,
            dest = dest,
            sharedSrc = sharedSrc,
            localStorage = localStorage,
            manifest = manifest,
            fullHash = fullHash
        )
        val result = RootHelper.exec(backupCmd)
        if (!result.success) return null
        val verify = RootHelper.exec(
            ". ${BrowserPaths.q("$SCRIPTS_DIR/common.sh")} >/dev/null 2>&1 || exit 1; " +
                "verify_backup_dir ${BrowserPaths.q(backup)} >/dev/null 2>&1 && " +
                "echo BACKUP_VERIFIED"
        )
        return if (verify.success && verify.stdout.contains("BACKUP_VERIFIED")) backup else null
    }

    private suspend fun checkFreeSpace(vararg paths: String?): String? {
        val valid = paths.mapNotNull { it?.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (valid.isEmpty()) return null
        val q: (String) -> String = { BrowserPaths.q(it) }
        val command = buildString {
            append("total=0; ")
            append("avail=\$(df /data 2>/dev/null | tail -1 | awk '{print \$4}'); ")
            for (path in valid) {
                append("n=\$(du -sk ${q(path)} 2>/dev/null | awk '{print \$1}'); ")
                append("case \"\$n\" in ''|*[!0-9]*) n=0;; esac; ")
                append("total=\$((total + n)); ")
            }
            append("echo SPACE total=\$total avail=\$avail")
        }
        val result = RootHelper.exec(command)
        val line = result.stdout.lineSequence().firstOrNull { it.contains("SPACE ") } ?: return null
        val total = StorageSpacePolicy.parseKeyValue(line, "total") ?: return null
        val avail = StorageSpacePolicy.parseKeyValue(line, "avail") ?: return null
        val required = StorageSpacePolicy.requiredKb(total)
        return if (StorageSpacePolicy.fits(avail, required)) {
            null
        } else {
            StorageSpacePolicy.failureMessage(avail, required)
        }
    }

    /**
     * Restore a verified cross-engine backup through the same rollback script
     * users invoke manually. The script verifies backup v2, keeps a safety
     * backup of the current target and reports deterministic exit codes.
     */
    private suspend fun rollbackCrossEngineBackup(backupPath: String): Boolean {
        if (backupPath.isBlank()) return false
        return try {
            val result = RootHelper.exec(
                "sh ${BrowserPaths.q("$SCRIPTS_DIR/rollback.sh")} " +
                    "${BrowserPaths.q(backupPath)} >/dev/null 2>&1"
            )
            result.exitCode == 0
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Copy a root-only file into the app's cache. Root also changes ownership
     * so SQLiteDatabase can open and, where needed, write the copy.
     */
    private suspend fun exportToCache(source: String, name: String): String? {
        cacheRoot.mkdirs()
        val dest = File(cacheRoot, name)
        val path = dest.absolutePath
        val uid = android.os.Process.myUid()

        val commands = mutableListOf(
            "rm -f ${BrowserPaths.q(path)} ${BrowserPaths.q("$path-wal")} " +
                "${BrowserPaths.q("$path-shm")} ${BrowserPaths.q("$path-journal")}",
            "cp -f ${BrowserPaths.q(source)} ${BrowserPaths.q(path)} 2>/dev/null"
        )
        // Never copy -shm: it is shared memory rebuilt by SQLite, not data.
        for (suffix in listOf("-wal", "-journal")) {
            commands.add(
                "[ -f ${BrowserPaths.q(source + suffix)} ] && " +
                    "cp -f ${BrowserPaths.q(source + suffix)} ${BrowserPaths.q(path + suffix)} " +
                    "2>/dev/null || true"
            )
        }
        commands.add("chown $uid:$uid ${BrowserPaths.q(path)} 2>/dev/null || true")
        commands.add("chmod 600 ${BrowserPaths.q(path)}")
        for (suffix in listOf("-wal", "-journal")) {
            commands.add(
                "[ -f ${BrowserPaths.q(path + suffix)} ] && " +
                    "chown $uid:$uid ${BrowserPaths.q(path + suffix)} 2>/dev/null || true"
            )
            commands.add(
                "[ -f ${BrowserPaths.q(path + suffix)} ] && " +
                    "chmod 600 ${BrowserPaths.q(path + suffix)} 2>/dev/null || true"
            )
        }

        RootHelper.execMultiple(commands)
        if (!dest.isFile || dest.length() <= 0) return null
        if (looksLikeSqlite(dest)) {
            val snapshot = SqliteSnapshot.checkpointAndCheck(path, fullIntegrity = false)
            if (!snapshot.ok) return null
        }
        return path
    }

    private fun looksLikeSqlite(file: File): Boolean {
        if (!file.isFile || file.length() < 16L) return false
        val header = ByteArray(16)
        return try {
            file.inputStream().use { input ->
                if (input.read(header) != header.size) return false
            }
            String(header, Charsets.US_ASCII).startsWith("SQLite format 3")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun writeToTarget(local: String, target: String, pkg: String): Boolean =
        SafeDbSwap.install(local, target, BrowserPaths.uid(pkg))

    private suspend fun writeTextToTarget(content: String, target: String, pkg: String): Boolean {
        cacheRoot.mkdirs()
        val tmp = File(cacheRoot, "write_${System.currentTimeMillis()}.json")
        return try {
            tmp.writeText(content, Charsets.UTF_8)
            writeToTarget(tmp.absolutePath, target, pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            tmp.delete()
        }
    }

    private suspend fun readRootText(path: String): String? {
        val result = RootHelper.exec("cat ${BrowserPaths.q(path)} 2>/dev/null")
        return if (result.success && result.stdout.isNotBlank()) result.stdout else null
    }

    private suspend fun emit(
        callback: suspend (MigrationResult.Progress) -> Unit,
        phase: Int,
        name: String,
        detail: String,
        percent: Int
    ) {
        throwIfCancelled()
        callback(MigrationResult.Progress(phase, name, detail, percent))
    }

    private fun throwIfCancelled() {
        if (cancelled()) throw TransferCancelled()
    }

    private fun aftermath(journal: JournalSession, rolledBack: Boolean): Aftermath = when {
        !journal.targetChanged -> Aftermath.UNTOUCHED
        rolledBack -> Aftermath.ROLLED_BACK
        else -> Aftermath.ROLLBACK_INCOMPLETE
    }

    /** Puts the target back and reports what is true, not what we hoped for. */
    private suspend fun finishCancelled(journal: JournalSession, backupPath: String?): MigrationResult {
        val restored = !journal.targetChanged ||
            (!backupPath.isNullOrBlank() && rollbackCrossEngineBackup(backupPath))
        journal.end(
            when {
                !journal.targetChanged -> 20
                restored -> 30
                else -> 31
            }
        )
        appendLog("Cancelled by the user; target restored=$restored")
        return MigrationResult.Failure(
            if (restored) "Cancelled. The target browser is as it was before."
            else "Cancelled, but the target could not be restored completely.",
            "",
            LOG_FILE,
            if (restored) Aftermath.CANCELLED else Aftermath.CANCELLED_INCOMPLETE
        )
    }

    private suspend fun failWithLog(message: String): MigrationResult.Failure {
        android.util.Log.e("Geckorium", "Cross-engine failed: $message")
        appendLog("FAILED: $message")
        return MigrationResult.Failure(message, "", LOG_FILE, Aftermath.UNTOUCHED)
    }

    private suspend fun appendLog(message: String) {
        val command = SafeLog.appendCommand(LOG_FILE, message) ?: return
        RootHelper.exec(command)
    }

    private fun cleanupCache() {
        try {
            cacheRoot.listFiles()?.forEach { it.delete() }
            cacheRoot.delete()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
}

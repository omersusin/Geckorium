package com.omersusin.geckorium.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.model.BrowserInfo
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferRoute
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.model.BrowserType
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class DataMover(private val context: Context) {

    companion object {
        private const val WORK_DIR = "/data/local/tmp/geckorium"
        private const val SCRIPTS_DIR = "$WORK_DIR/scripts"
        private const val LOG_FILE = "$WORK_DIR/migration.log"
        private const val JOURNAL_FILE = "$WORK_DIR/${TransferJournal.FILE_NAME}"
        private const val MERGE_MANIFEST = "$WORK_DIR/gecko_merge_pending.tsv"

        private val SCRIPT_FILES = listOf(
            "scripts/common.sh",
            "scripts/gecko_migrate.sh",
            "scripts/chromium_migrate.sh",
            "scripts/rollback.sh"
        )

        private val DATABASE_SIDECARS = listOf("-wal", "-shm", "-journal")
        private val DATABASE_COPY_SIDECARS = listOf("-wal", "-journal")
        private val DATABASE_SIDECARS_WITH_MAIN = listOf("", "-wal", "-shm", "-journal")
        private val PHASE_RE = Regex("""PHASE\s+(\d+):\s*(.*)""")
        private val BACKUP_PATH_RE =
            Regex("""^/data/local/tmp/geckorium/backup_\d{8}_\d{6}$""")

        /** Never run a same-engine migration unless both sides are Gecko or Chromium. */
        internal fun migrationEngine(
            source: EngineKind,
            target: EngineKind
        ): EngineKind? = when {
            source != EngineKind.GECKO && source != EngineKind.CHROMIUM -> null
            target != EngineKind.GECKO && target != EngineKind.CHROMIUM -> null
            source == target -> source
            else -> null
        }

        /** Explicit argv passed to gecko_migrate.sh / chromium_migrate.sh. */
        internal fun scriptArguments(
            sourcePkg: String,
            targetPkg: String,
            migratorPackage: String,
            migratorApk: String,
            options: MigrationOptions
        ): List<String> = listOf(
            sourcePkg,
            targetPkg,
            if (options.copyFirefoxAccount) "1" else "0",
            if (options.includeExtensions) "1" else "0",
            if (options.includeOpenTabs) "1" else "0",
            migratorPackage,
            migratorApk,
            if (options.includeHistory) "1" else "0",
            if (options.includeBookmarks) "1" else "0",
            if (options.includeCookies) "1" else "0",
            if (options.includePasswords) "1" else "0",
            if (options.enableGeckoSideloadedExtensions) "1" else "0"
        )
    }

    private val jsonPatcher = JsonPatcher(context)

    /** Set by [requestCancel]. Kotlin steps check it between two writes. */
    private val cancelRequested = AtomicBoolean(false)

    private suspend fun detectEngine(
        pkg: String,
        includeGenericWebView: Boolean = false
    ): EngineKind {
        // Catalog, label hints and APK markers first. This catches known forks
        // such as Waterfox/Iceraven and explicit WebView sources without root.
        val browser = BrowserCatalog.findByPackage(context, pkg)
        if (browser != null && browser.engine != EngineKind.UNKNOWN) return browser.engine

        // Fallback for renamed or not-yet-listed forks: add root-side profile
        // evidence to the weighted score, and only trust a single unambiguous
        // profile marker when no APK/label evidence was available.
        val signals = BrowserPaths.profileSignals(pkg)
        val detected = EngineDetector.detect(context, pkg, browser?.label, signals)
        if (detected != EngineKind.UNKNOWN) return detected
        val byProfile = when {
            signals.gecko && !signals.chromium -> EngineKind.GECKO
            signals.chromium && !signals.gecko -> EngineKind.CHROMIUM
            else -> EngineKind.UNKNOWN
        }
        if (byProfile != EngineKind.UNKNOWN) return byProfile
        // A package with no native engine evidence is treated as the generic
        // read-only WebView source only when the caller opted in explicitly.
        return if (includeGenericWebView) EngineKind.WEBVIEW else EngineKind.UNKNOWN
    }

    suspend fun migrate(
        sourcePkg: String,
        targetPkg: String,
        options: MigrationOptions = MigrationOptions(),
        ledger: TransferLedger = TransferLedger(),
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): MigrationResult = withContext(Dispatchers.IO) {

        cancelRequested.set(false)
        try {
            PackageValidator.validateOrThrow(sourcePkg, "Source")
            PackageValidator.validateOrThrow(targetPkg, "Target")

            if (sourcePkg == targetPkg) {
                return@withContext untouched("Source and target cannot be the same!")
            }

            if (!RootHelper.checkRoot()) {
                return@withContext untouched(
                    "Root access is required. Grant root permission to Geckorium, " +
                        "or use a Shizuku server started with root (Shizuku's ADB/UID 2000 backend " +
                        "cannot read app-private browser data)."
                )
            }

            emitProgress(onProgress, 0, "Detection", "Detecting browser engines...", 3)
            val srcEngine = detectEngine(sourcePkg, includeGenericWebView = true)
            val dstEngine = detectEngine(targetPkg)

            if (dstEngine == EngineKind.WEBVIEW) {
                return@withContext untouched(
                    "WebView apps are read-only sources and cannot be a migration target."
                )
            }
            val routeAdapterId = BrowserCatalog.adapterIdFor(sourcePkg)
                ?: if (srcEngine == EngineKind.WEBVIEW) SourceAdapterId.GENERIC.id else null
            val route = TransferRouter.route(
                srcEngine, dstEngine, sourceAdapterId = routeAdapterId
            )
            if (srcEngine == EngineKind.UNKNOWN || dstEngine == EngineKind.UNKNOWN ||
                !route.canStart
            ) {
                return@withContext untouched(
                    "Could not determine the browser engine for $sourcePkg or $targetPkg. " +
                        "Open both browsers once and retry."
                )
            }
            emitProgress(onProgress, 0, "Preparation", "Extracting scripts...", 5)
            if (!extractScripts()) {
                return@withContext untouched("Script extraction failed!")
            }

            if (route.route == TransferRoute.WEBVIEW_SOURCE) {
                emitProgress(
                    onProgress, 0, "WebView source",
                    "WebView source transfer to ${dstEngine.name}", 6
                )
                return@withContext CrossEngineMigrator(context, ledger, cancelRequested::get).migrateWebViewSource(
                    sourcePkg = sourcePkg,
                    targetPkg = targetPkg,
                    targetEngine = dstEngine,
                    sourceAdapterId = routeAdapterId,
                    options = options,
                    onProgress = onProgress
                )
            }
            val srcType = TransferCapabilities.toBrowserType(srcEngine)
            val dstType = TransferCapabilities.toBrowserType(dstEngine)
            if (srcType == null || dstType == null) {
                return@withContext untouched(
                    "Could not determine the browser engine for $sourcePkg or $targetPkg. " +
                        "Open both browsers once and retry."
                )
            }

            if (srcType != dstType) {
                emitProgress(
                    onProgress, 0, "Cross-engine",
                    "Cross-engine transfer: ${srcType.name} -> ${dstType.name}", 6
                )
                return@withContext CrossEngineMigrator(context, ledger, cancelRequested::get).migrate(
                    sourcePkg, targetPkg, srcType, dstType, options, onProgress
                )
            }

            val engineKind = migrationEngine(srcEngine, dstEngine)
                ?: return@withContext untouched(
                    "Could not determine the browser engine for $sourcePkg or $targetPkg. " +
                        "Open both browsers once and retry."
                )
            val engine = TransferCapabilities.toBrowserType(engineKind)
                ?: return@withContext untouched("Engine selection failed")

            val scriptName = when (engine) {
                BrowserType.GECKO -> "gecko_migrate.sh"
                BrowserType.CHROMIUM -> "chromium_migrate.sh"
                else -> return@withContext untouched("Engine selection failed")
            }

            emitProgress(onProgress, 0, "Initializing", "Engine: ${engine.name}", 8)
            val logLines = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            val errors = mutableListOf<String>()
            val protocolEvents = mutableListOf<ScriptProtocol.Event>()

            // Same-engine extension copy is only claimed where the target can
            // actually expose extensions. Chrome for Android, Firefox Focus
            // and Klar keep their extension files untouched.
            val extensionsSupported = TransferCapabilities.targetSupportsExtensions(dstEngine, targetPkg)
            val effectiveOptions = if (!extensionsSupported) {
                ledger.skipped(TransferCategory.EXTENSIONS, "TARGET_HAS_NO_EXTENSION_UI")
                options.copy(includeExtensions = false)
            } else {
                options
            }
            if (options.includeExtensions && !extensionsSupported) {
                warnings.add(
                    "Extensions: ${BrowserCatalog.labelFor(targetPkg)} does not expose an " +
                        "extension UI, so extension files were not copied. Use an extension-capable " +
                        "browser build."
                )
            }
            var phase = 0
            var phaseName = ""

            // A cancel marker left by an earlier transfer must not cancel this
            // run. The script itself preserves markers created while it runs.
            RootHelper.exec(
                "rm -f ${BrowserPaths.q("$WORK_DIR/cancel_requested")} " +
                    "${BrowserPaths.q("$WORK_DIR/.protocol_error")} 2>/dev/null || true"
            )
            if (!writeExtensionSelection(effectiveOptions)) {
                return@withContext untouched(
                    "Could not prepare the selected extensions for transfer."
                )
            }

            val handleLogLine: suspend (String) -> Unit = { line ->
                val safeLine = SafeLog.redactLine(line, 2000)
                logLines.add(safeLine)
                if (logLines.size > 10_000) logLines.subList(0, 2_000).clear()
                val phaseMatch = PHASE_RE.find(safeLine)
                if (phaseMatch != null) {
                    phase = phaseMatch.groupValues[1].toIntOrNull() ?: phase
                    phaseName = phaseMatch.groupValues[2].trim()
                    trackPhase(ledger, engine, phase)
                }
                emitProgress(onProgress, phase, phaseName, safeLine, progressPct(phase, engine))
                if ("[WARN]" in safeLine) warnings.add(safeLine.substringAfter("[WARN]").trim())
                if ("[ERR]" in safeLine) errors.add(safeLine.substringAfter("[ERR]").trim())
            }

            val exitCode = RootHelper.execStreaming(
                scriptPath = "$SCRIPTS_DIR/$scriptName",
                args = scriptArguments(
                    sourcePkg = sourcePkg,
                    targetPkg = targetPkg,
                    migratorPackage = context.packageName,
                    migratorApk = context.applicationInfo.sourceDir,
                    options = effectiveOptions
                ),
                environment = mapOf(
                    "FAIL_FAST" to if (options.failFast) "1" else "0",
                    "HASH_MODE" to if (options.fullBackupHash) "full" else "none"
                ),
                onProtocolLine = { line ->
                    val event = ScriptProtocol.parse(line)
                    if (event == null) {
                        handleLogLine(line)
                    } else {
                        protocolEvents.add(event)
                        if (event.code == "PHASE") {
                            phase = event.phase
                            trackPhase(ledger, engine, phase)
                        }
                    }
                },
                onLogLine = handleLogLine
            )

            val patchFailures = mutableListOf<String>()
            val mergeReports = mutableListOf<String>()
            if (exitCode == ScriptProtocol.EXIT_COMPLETE ||
                exitCode == ScriptProtocol.EXIT_PARTIAL
            ) {
                emitProgress(onProgress, 6, "Finishing", "Finishing: patching and verifying the target profile...", 96)
                if (engine == BrowserType.CHROMIUM) {
                    kotlinPatchChromium(sourcePkg, targetPkg, effectiveOptions).forEach {
                        if (!it.success) patchFailures.add(it.message)
                    }
                    if (effectiveOptions.includeExtensions) {
                        patchFailures.addAll(
                            verifyChromiumExtensions(sourcePkg, targetPkg, effectiveOptions, ledger)
                        )
                    }
                } else if (engine == BrowserType.GECKO) {
                    val (reports, mergeFailures) = mergeGeckoPending(targetPkg, ledger, onProgress)
                    mergeReports.addAll(reports)
                    patchFailures.addAll(mergeFailures)
                    if (effectiveOptions.includeExtensions) {
                        kotlinPatchGecko(sourcePkg, targetPkg, effectiveOptions).forEach {
                            if (!it.success) patchFailures.add(it.message)
                        }
                        patchFailures.addAll(
                            verifyGeckoExtensions(sourcePkg, targetPkg, effectiveOptions, ledger)
                        )
                    }
                    if (options.copyFirefoxAccount) {
                        val problems = listOfNotNull(
                            repairFirefoxAccount(sourcePkg, targetPkg),
                            verifyFirefoxAccount(sourcePkg, targetPkg)
                        )
                        patchFailures.addAll(problems)
                        if (problems.isEmpty()) ledger.finish(TransferCategory.FIREFOX_ACCOUNT)
                        else ledger.failed(TransferCategory.FIREFOX_ACCOUNT, problems.first())
                    }
                }
            }

            val finalErrors = errors.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val finalWarnings = warnings.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val finalPatchFailures = patchFailures
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val scriptFailedItems = protocolEvents
                .filter {
                    it.status.equals("FAILED", ignoreCase = true) ||
                        it.status.equals("ERROR", ignoreCase = true)
                }
                .map { "${it.itemType}: ${it.itemId}" }
                .distinct()
            buildResult(
                exit = exitCode,
                errs = finalErrors,
                warns = finalWarnings,
                patchFailures = finalPatchFailures,
                lines = logLines,
                mergeReports = mergeReports,
                scriptFailedItems = scriptFailedItems,
                journal = readJournalSnapshot()
            )

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MigrationResult.Failure("Error: ${e.message}", e.stackTraceToString().take(1000), LOG_FILE)
        }
    }

    suspend fun listBackups(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            val res = RootHelper.exec(
                "for d in ${BrowserPaths.q(WORK_DIR)}/backup_*; do " +
                    "[ -f \"\$d/manifest.txt\" ] && [ -f \"\$d/COMPLETE\" ] && echo \"\$d\"; done | sort -r"
            )
            val pattern = Regex("""backup_(\d{8})_(\d{6})""")
            res.outputLines.mapNotNull { path ->
                val match = pattern.find(path) ?: return@mapNotNull null
                val (datePart, timePart) = match.destructured
                val date = "${datePart.substring(0, 4)}/${datePart.substring(4, 6)}/${datePart.substring(6, 8)}"
                val time = "${timePart.substring(0, 2)}:${timePart.substring(2, 4)}:${timePart.substring(4, 6)}"
                path to "$date $time"
            }
        } catch (_: Exception) { emptyList() }
    }

    suspend fun clearBackups(): Int = withContext(Dispatchers.IO) {
        try {
            val count = RootHelper.exec("ls -d ${BrowserPaths.q(WORK_DIR)}/backup_* 2>/dev/null | wc -l").stdout.trim().toIntOrNull() ?: 0
            if (count > 0) {
                RootHelper.exec("rm -rf ${BrowserPaths.q(WORK_DIR)}/backup_*")
            }
            count
        } catch (_: Exception) { 0 }
    }

    /**
     * Explicit Settings cleanup: remove only Geckorium's own logs, reports and
     * temporary workspace files while preserving every backup_* directory and
     * never touching the legacy /data/local/tmp/browser_relay workspace. Never
     * called while a transfer or restore is active.
     */
    suspend fun clearLogsAndTemp(): Boolean = withContext(Dispatchers.IO) {
        try {
            val result = RootHelper.exec(WorkspaceCleanupPolicy.clearCommand())
            MigrationCacheCleaner.cleanup(context.cacheDir)
            result.success && result.stdout.contains("__CLEAR_OK__")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Explicit retention action from Settings. The newest [keep] backups stay
     * untouched; older ones are deleted only after the user confirms. This is
     * never called automatically, because a backup is the only way back from
     * a migration that looked successful but was not.
     */
    suspend fun pruneBackups(keep: Int): Int = withContext(Dispatchers.IO) {
        if (keep < 0) return@withContext 0
        try {
            val stale = listBackups().drop(keep)
            var deleted = 0
            for ((path, _) in stale) {
                if (!BACKUP_PATH_RE.matches(path)) continue
                if (RootHelper.exec("rm -rf ${BrowserPaths.q(path)}").success) deleted++
            }
            deleted
        } catch (_: Exception) { 0 }
    }

    suspend fun rollback(backupPath: String, onLine: suspend (String) -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (!extractScripts()) return@withContext false
        val code = RootHelper.execStreaming(
            scriptPath = "$SCRIPTS_DIR/rollback.sh",
            args = listOf(backupPath),
            environment = emptyMap(),
            onProtocolLine = {},
            onLogLine = onLine
        )
        code == ScriptProtocol.EXIT_COMPLETE
    }

    private fun untouched(error: String, detail: String = "") =
        MigrationResult.Failure(error, detail, LOG_FILE, Aftermath.UNTOUCHED)

    /** Same-engine scripts report phases; the ledger speaks in categories. */
    private fun trackPhase(ledger: TransferLedger, engine: BrowserType, phase: Int) {
        if (engine == BrowserType.GECKO) {
            when (phase) {
                2 -> ledger.begin(TransferCategory.OPEN_TABS)
                3 -> ledger.finish(TransferCategory.OPEN_TABS)
                4 -> ledger.begin(TransferCategory.EXTENSIONS)
                5 -> ledger.begin(TransferCategory.FIREFOX_ACCOUNT)
            }
        } else {
            when (phase) {
                1 -> ledger.begin(TransferCategory.HISTORY)
                2 -> {
                    ledger.finish(TransferCategory.HISTORY)
                    ledger.finish(TransferCategory.BOOKMARKS)
                    ledger.finish(TransferCategory.COOKIES)
                    ledger.begin(TransferCategory.OPEN_TABS)
                }
                3 -> {
                    ledger.finish(TransferCategory.OPEN_TABS)
                    ledger.begin(TransferCategory.EXTENSIONS)
                }
            }
        }
    }

    /**
     * Read the last transfer journal. A snapshot in INTERRUPTED or CORRUPT
     * state with a verified backup path tells the recovery UI to offer a
     * restore before the next transfer overwrites the workspace.
     */
    suspend fun inspectJournal(): TransferJournal.Snapshot? = withContext(Dispatchers.IO) {
        readJournalSnapshot()
    }

    /**
     * Preserve an interrupted journal under a timestamped archive name after
     * the user restores or explicitly dismisses recovery. Complete journals
     * are left for the next transfer's normal initialization.
     */
    suspend fun archiveRecoveryJournal(): Boolean = withContext(Dispatchers.IO) {
        try {
            val result = RootHelper.exec(
                "f=${BrowserPaths.q(JOURNAL_FILE)}; " +
                    "[ -s \"\$f\" ] || { echo __NO_JOURNAL__; exit 0; }; " +
                    "grep -q '^END' \"\$f\" 2>/dev/null && { echo __NO_RECOVERY__; exit 0; }; " +
                    "d=${BrowserPaths.q(WORK_DIR)}; " +
                    "stamp=\$(date +%Y%m%d_%H%M%S 2>/dev/null || echo unknown); " +
                    "base=\"\$d/journal_interrupted_\${stamp}\"; " +
                    "dest=\"\${base}.tsv\"; n=1; " +
                    "while [ -e \"\$dest\" ]; do dest=\"\${base}_\${n}.tsv\"; n=\$((n + 1)); done; " +
                    "mv -f \"\$f\" \"\$dest\" && chmod 600 \"\$dest\" 2>/dev/null || true; " +
                    "echo __ARCHIVED__"
            )
            result.success && result.stdout.contains("__ARCHIVED__")
        } catch (_: Exception) {
            false
        }
    }

    /** Request cooperative cancellation of the running script. */
    suspend fun requestCancel(): Boolean = withContext(Dispatchers.IO) {
        cancelRequested.set(true)
        RootHelper.exec(
            "mkdir -p ${BrowserPaths.q(WORK_DIR)} && " +
                "touch ${BrowserPaths.q("$WORK_DIR/cancel_requested")}"
        ).success
    }

    private suspend fun readJournalSnapshot(): TransferJournal.Snapshot? {
        val result = try {
            RootHelper.exec("cat ${BrowserPaths.q(JOURNAL_FILE)} 2>/dev/null")
        } catch (_: Exception) {
            return null
        }
        if (!result.success || result.stdout.isBlank()) return null
        return TransferJournal.inspectText(result.stdout)
    }

    private suspend fun extractScripts(): Boolean = withContext(Dispatchers.IO) {
        try {
            RootHelper.exec("mkdir -p ${BrowserPaths.q(SCRIPTS_DIR)}")
            for (path in SCRIPT_FILES) {
                val name = File(path).name
                val target = "$SCRIPTS_DIR/$name"
                val content = try { context.assets.open(path).bufferedReader().readText() } catch (e: Exception) { return@withContext false }
                val tmp = File(context.cacheDir, "s_$name").apply { writeText(content) }
                val cmd = "cp -f ${BrowserPaths.q(tmp.absolutePath)} ${BrowserPaths.q(target)} && " +
                    "chmod 755 ${BrowserPaths.q(target)} && " +
                    "sed -i 's/\\r$//' ${BrowserPaths.q(target)}"
                val result = RootHelper.exec(cmd)
                tmp.delete()
                if (!result.success) return@withContext false
            }
            true
        } catch (_: Exception) { false }
    }

    private suspend fun kotlinPatchChromium(
        srcPkg: String,
        dstPkg: String,
        options: MigrationOptions
    ): List<JsonPatcher.PatchResult> {
        val results = mutableListOf<JsonPatcher.PatchResult>()
        val dst = BrowserPaths.chromiumProfile(dstPkg)
        if (dst != null) {
            val dstBaseName = dst.baseDir.substringAfterLast('/')
            val srcBaseName = BrowserPaths.chromiumProfile(srcPkg)
                ?.baseDir?.substringAfterLast('/') ?: dstBaseName
            // Secure Preferences is created lazily by Chromium. Its absence is
            // normal and must not turn a successful migration into a warning.
            if (BrowserPaths.exists(dst.securePreferences)) {
                val result = jsonPatcher.mergeChromiumSecurePreferences(
                    dst.securePreferences
                )
                if (!result.success) results.add(result)
            }
            if (BrowserPaths.exists(dst.preferences)) {
                val excluded = excludedChromiumExtensions(srcPkg, options)
                val result = jsonPatcher.patchPreferences(
                    dst.preferences, srcPkg, dstPkg, srcBaseName, dstBaseName,
                    excludedExtensionIds = excluded
                )
                if (!result.success) results.add(result)
                val sanitized = jsonPatcher.sanitizeChromiumAccountState(dst.preferences)
                if (!sanitized.success) results.add(sanitized)
            }
            results.addAll(patchChromiumPathReferences(srcPkg, dstPkg))
        } else {
            results.add(JsonPatcher.PatchResult(false, "Could not locate Chromium profile for $dstPkg"))
        }
        return results
    }

    /**
     * Replace the source package name inside Chromium's SQLite databases.
     * The shell script cannot do this reliably: Android ships no sqlite3 and
     * the app deliberately does not bundle a per-ABI binary. Each database is
     * copied to app cache, updated through Android's SQLite API, verified with
     * PRAGMA quick_check, and only then swapped back atomically. A failure
     * leaves the target database untouched.
     */
    private suspend fun patchChromiumPathReferences(
        srcPkg: String,
        dstPkg: String
    ): List<JsonPatcher.PatchResult> {
        val profile = try {
            BrowserPaths.chromiumProfile(dstPkg)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return listOf(
            JsonPatcher.PatchResult(false, "Chromium path rewrite: target profile not found")
        )
        val ownerUid = try { BrowserPaths.uid(dstPkg) } catch (_: Exception) { null }
        val appUid = android.os.Process.myUid()
        val databases = listOf(
            profile.history,
            profile.legacyCookies,
            profile.networkCookies,
            "${profile.profileDir}/Web Data",
            "${profile.profileDir}/Favicons"
        ).filter { BrowserPaths.exists(it) }.distinct()

        val results = mutableListOf<JsonPatcher.PatchResult>()
        for (target in databases) {
            val name = target.substringAfterLast('/')
            val local = File(
                context.cacheDir,
                "chromium_path_${name.replace(' ', '_')}_${System.nanoTime()}.db"
            )
            try {
                if (!copyDbToCache(target, local.absolutePath, appUid)) {
                    results.add(
                        JsonPatcher.PatchResult(
                            false, "$name: path rewrite skipped (database is unreadable)"
                        )
                    )
                    continue
                }
                val changed = try {
                    rewritePackageReferences(local.absolutePath, srcPkg, dstPkg)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    results.add(
                        JsonPatcher.PatchResult(false, "$name: path rewrite failed: ${e.message}")
                    )
                    continue
                }
                if (changed == 0) continue
                if (!installMergedDb(local.absolutePath, target, ownerUid)) {
                    results.add(
                        JsonPatcher.PatchResult(
                            false,
                            "$name: path rewrite could not be written back; target preserved"
                        )
                    )
                } else {
                    results.add(
                        JsonPatcher.PatchResult(true, "$name: rewrote $changed row(s)")
                    )
                }
            } finally {
                for (suffix in DATABASE_SIDECARS_WITH_MAIN) {
                    File(local.absolutePath + suffix).delete()
                }
            }
        }
        return results
    }

    private fun rewritePackageReferences(
        path: String,
        srcPkg: String,
        dstPkg: String
    ): Int {
        val db = SQLiteDatabase.openDatabase(
            path, null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        )
        try {
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            val tables = mutableListOf<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' " +
                    "AND name NOT LIKE 'sqlite_%'",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) tables.add(cursor.getString(0))
            }

            var changed = 0
            db.beginTransaction()
            try {
                for (table in tables) {
                    val quotedTable = quoteIdentifier(table)
                    val textColumns = mutableListOf<String>()
                    db.rawQuery("PRAGMA table_info($quotedTable)", null).use { cursor ->
                        val nameIndex = cursor.getColumnIndexOrThrow("name")
                        val typeIndex = cursor.getColumnIndexOrThrow("type")
                        while (cursor.moveToNext()) {
                            val type = cursor.getString(typeIndex)
                                ?.uppercase(Locale.US).orEmpty()
                            // Empty affinity is SQLite's BLOB/no-type case;
                            // only rewrite declared text columns.
                            if (type.isEmpty() ||
                                "CHAR" in type || "TEXT" in type || "CLOB" in type
                            ) {
                                textColumns.add(cursor.getString(nameIndex))
                            }
                        }
                    }
                    for (column in textColumns) {
                        val quotedColumn = quoteIdentifier(column)
                        val matches = db.rawQuery(
                            "SELECT COUNT(*) FROM $quotedTable " +
                                "WHERE INSTR($quotedColumn, ?) > 0",
                            arrayOf(srcPkg)
                        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
                        if (matches <= 0) continue
                        db.execSQL(
                            "UPDATE $quotedTable SET $quotedColumn = " +
                                "REPLACE($quotedColumn, ?, ?) " +
                                "WHERE INSTR($quotedColumn, ?) > 0",
                            arrayOf<Any>(srcPkg, dstPkg, srcPkg)
                        )
                        changed += matches.toInt()
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            val check = db.rawQuery("PRAGMA quick_check", null).use {
                if (it.moveToFirst()) it.getString(0) else null
            }
            if (check != null && !check.equals("ok", ignoreCase = true)) {
                throw IllegalStateException("quick_check: $check")
            }
            return changed
        } finally {
            db.close()
        }
    }

    private fun quoteIdentifier(name: String): String =
        "\"" + name.replace("\"", "\"\"") + "\""

    /**
     * The shell script copies fxaAppState.xml, but a failed cp/chown or a
     * leftover Keystore file on the target can still leave the account card
     * signed out. Retry the small, plaintext part in Kotlin once the heavy
     * profile copy has finished. Secure Nightly/debug state is UID-bound and
     * is intentionally never touched here.
     */
    private suspend fun repairFirefoxAccount(srcPkg: String, dstPkg: String): String? {
        val source = FirefoxAccountInspector.inspect(srcPkg)
        // Nightly's live state is handled by the migration script's Keystore
        // bridge. Do not overwrite that result with an older plaintext
        // fallback in the post-migration repair pass.
        if (!source.found || source.secureOnly || source.secureFallback) return null
        // Always rewrite the plaintext state from the source. The target may
        // already contain its own account (or a half-copied file), and leaving
        // it in place would silently keep the wrong account signed in.

        val dstData = BrowserPaths.dataDir(dstPkg) ?: return null
        val dstPrefs = "$dstData/shared_prefs"
        // fxaAppState.xml is the Beta/Release location; Nightly may only have
        // the same state in fxaStateAC_kp_pre_m.xml. Both use the fxaState key.
        val srcFile = source.plainFile ?: return null
        if (!BrowserPaths.exists(srcFile)) return null

        val dstFile = "$dstPrefs/fxaAppState.xml"
        val stagedFile = "$dstFile.geckorium-new"
        val targetUid = BrowserPaths.uid(dstPkg)
        val prefsFile = "$dstPrefs/fenix_preferences.xml"
        val pkgPrefsFile = "$dstPrefs/${dstPkg}_preferences.xml"
        val q: (String) -> String = { BrowserPaths.q(it) }

        // Stage the plaintext account state beside the target and only swap
        // it in after a successful, non-empty copy. Secure-store markers are
        // removed only after the new state is actually installed; any failure
        // leaves the target's original account files untouched.
        val script = buildString {
            append("mkdir -p ${q(dstPrefs)} 2>/dev/null || { echo __PREP_FAILED__; exit 0; }; ")
            append("rm -f ${q(stagedFile)} 2>/dev/null; ")
            append("if ! cp -f ${q(srcFile)} ${q(stagedFile)} 2>/dev/null || ")
            append("[ ! -s ${q(stagedFile)} ] || ")
            append("! grep -q 'fxaState' ${q(stagedFile)} 2>/dev/null; then ")
            append("rm -f ${q(stagedFile)} 2>/dev/null; echo __COPY_FAILED__; exit 0; fi; ")
            append("if ! mv -f ${q(stagedFile)} ${q(dstFile)} 2>/dev/null; then ")
            append("rm -f ${q(stagedFile)} 2>/dev/null; echo __INSTALL_FAILED__; exit 0; fi; ")
            if (!targetUid.isNullOrBlank()) {
                append(
                    "chown $targetUid:$targetUid ${q(dstFile)} ${q(prefsFile)} " +
                        "${q(pkgPrefsFile)} 2>/dev/null || true; "
                )
            }
            append(
                "chmod 660 ${q(dstFile)} ${q(prefsFile)} ${q(pkgPrefsFile)} " +
                    "2>/dev/null || true; "
            )
            // cp/sed create files as root; restore the SELinux label too, or
            // Firefox's own process cannot read the transplanted account.
            append(
                "command -v restorecon >/dev/null 2>&1 && " +
                    "restorecon -F ${q(dstFile)} ${q(prefsFile)} ${q(pkgPrefsFile)} " +
                    "2>/dev/null || true; "
            )
            // A target secure store wins over the plaintext one in the
            // inspector and can hide the transplanted account.
            append(
                "if ! rm -f ${q("$dstPrefs/fxaStateAC.xml")} " +
                    "${q("$dstPrefs/fxaStatePrefAC.xml")} " +
                    "${q("$dstPrefs/fxaStateAC_kp_post_m.xml")} " +
                    "${q("$dstPrefs/fxaStateAC_kp_pre_m.xml")} " +
                    "2>/dev/null; then echo __ACCOUNT_OK__; echo __STALE_FAILED__; exit 0; fi; "
            )
            append("for f in ${q(prefsFile)} ${q(pkgPrefsFile)}; do ")
            append("[ -f \"\$f\" ] || continue; ")
            append(
                "if grep -q 'name=\"pref_key_fxa_signed_in\"' \"\$f\" 2>/dev/null; then " +
                    "sed -i 's/name=\"pref_key_fxa_signed_in\" value=\"[^\"]*\"/" +
                    "name=\"pref_key_fxa_signed_in\" value=\"true\"/' \"\$f\" " +
                    "2>/dev/null || true; " +
                    "else sed -i 's#</map>#    <boolean name=\"pref_key_fxa_signed_in\" " +
                    "value=\"true\" />\\n</map>#' \"\$f\" 2>/dev/null || true; fi; done; "
            )
            append("echo __ACCOUNT_OK__")
        }
        val result = RootHelper.exec(script)
        if (!result.stdout.contains("__ACCOUNT_OK__")) {
            return "Firefox Account: the source account state could not be copied safely; " +
                "the target account was left unchanged."
        }
        if (result.stdout.contains("__STALE_FAILED__")) {
            return "Firefox Account: the account state was copied, but stale target keystore " +
                "markers could not be removed and may override it on next launch."
        }

        val after = FirefoxAccountInspector.inspect(dstPkg)
        return if (after.found && !after.secureOnly) {
            null
        } else {
            "Firefox Account: the copied plaintext state is still missing in the target. " +
                "Open Firefox once; if it shows signed out, sign in (the rest of the data is intact)."
        }
    }

    private suspend fun verifyFirefoxAccount(srcPkg: String, dstPkg: String): String? {
        val target = FirefoxAccountInspector.inspect(dstPkg)
        val source = FirefoxAccountInspector.inspect(srcPkg)
        if (!source.found) return null
        val sourceEmail = source.email?.trim()?.lowercase()
        val targetEmail = target.email?.trim()?.lowercase()
        if (!sourceEmail.isNullOrBlank() && !targetEmail.isNullOrBlank() &&
            sourceEmail != targetEmail
        ) {
            return "Firefox Account: the target is still signed in with a different account. " +
                "Open Firefox, sign out, and retry the transfer."
        }
        return when {
            target.found && !target.secureOnly -> null
            target.secureOnly ->
                "Firefox Account: the target still has a secure-store file. " +
                    "Open Firefox, sign out/in once if the account screen is blank."
            source.secureOnly ->
                "Firefox Account: Nightly's Keystore state could not be written to the target. " +
                    "The migration log contains the bridge error; the rest of the data is intact."
            else ->
                "Firefox Account: the copied state is missing in the target. " +
                    "Open Firefox once; if it shows signed out, sign in (the rest of the data is intact)."
        }
    }

    /**
     * Verify the real extensions after the target has been patched. Counting
     * manifest entries is not enough: a manifest can point at XPI files that
     * were left behind in the source profile, or it can live in a synthetic
     * profile the target browser never opens. Compare IDs and package paths so
     * that failure is visible in the result instead of ending green.
     */
    private suspend fun verifyGeckoExtensions(
        srcPkg: String,
        dstPkg: String,
        options: MigrationOptions,
        ledger: TransferLedger
    ): List<String> {
        val warnings = mutableListOf<String>()
        val src = BrowserPaths.geckoProfile(srcPkg) ?: return warnings
        val dst = BrowserPaths.geckoProfile(dstPkg) ?: return warnings
        val source = ExtensionMigrator.collectGecko(src)
            .filter { options.isExtensionSelected(it.id) }
        if (source.isEmpty()) return warnings
        val target = ExtensionMigrator.collectGecko(dst)

        val targetById = target.associateBy { it.id }
        val missing = source.filter { it.id !in targetById }
        ledger.moved(
            TransferCategory.EXTENSIONS, (source.size - missing.size).toLong(), missing.size.toLong()
        )
        ledger.finish(TransferCategory.EXTENSIONS)
        if (missing.isNotEmpty()) {
            val names = missing.take(6).joinToString(", ") { it.name }
            val suffix = if (missing.size > 6) " +${missing.size - 6} more" else ""
            warnings.add(
                "Extensions: ${missing.size} of ${source.size} are missing from the target " +
                    "manifest ($names$suffix). Open the target browser once and check its extensions screen."
            )
        }

        val packagePaths = target.mapNotNull { it.packagePath }
            .filter { it.startsWith("/") }
            .distinct()
        val existingPackages = BrowserPaths.existsAll(packagePaths)
        val missingPackages = target.filter { ext ->
            val path = ext.packagePath
            path != null && path.startsWith("/") && path !in existingPackages
        }
        if (missingPackages.isNotEmpty()) {
            val names = missingPackages.take(6).joinToString(", ") { it.name }
            val suffix = if (missingPackages.size > 6) " +${missingPackages.size - 6} more" else ""
            warnings.add(
                "Extensions: ${missingPackages.size} target entr(y/ies) point to missing XPI files " +
                    "($names$suffix). The target profile is probably not the profile the browser opens."
            )
        }
        return warnings
    }

    /**
     * Same-engine Chromium verification, mirroring the Gecko check: compare
     * installed extension IDs after the copy so missing extensions surface
     * as Partial instead of a silent Success.
     */
    private suspend fun verifyChromiumExtensions(
        srcPkg: String,
        dstPkg: String,
        options: MigrationOptions,
        ledger: TransferLedger
    ): List<String> {
        val warnings = mutableListOf<String>()
        val src = BrowserPaths.chromiumProfile(srcPkg) ?: return warnings
        val dst = BrowserPaths.chromiumProfile(dstPkg) ?: return warnings
        val source = ExtensionMigrator.collectChromium(src)
            .filter { options.isExtensionSelected(it.id) }
        if (source.isEmpty()) return warnings
        val targetIds = ExtensionMigrator.collectChromium(dst).map { it.id }.toSet()
        val missing = source.filter { it.id !in targetIds }
        ledger.moved(
            TransferCategory.EXTENSIONS, (source.size - missing.size).toLong(), missing.size.toLong()
        )
        ledger.finish(TransferCategory.EXTENSIONS)
        if (missing.isNotEmpty()) {
            val names = missing.take(6).joinToString(", ") { it.name }
            val suffix = if (missing.size > 6) " +${missing.size - 6} more" else ""
            warnings.add(
                "Extensions: ${missing.size} of ${source.size} are missing from the target " +
                    "($names$suffix). Open the target browser once and check its extensions screen."
            )
        }
        return warnings
    }

    private suspend fun kotlinPatchGecko(
        srcPkg: String,
        dstPkg: String,
        options: MigrationOptions
    ): List<JsonPatcher.PatchResult> {
        val results = mutableListOf<JsonPatcher.PatchResult>()
        val dst = BrowserPaths.geckoProfile(dstPkg)
        val src = BrowserPaths.geckoProfile(srcPkg)
        val dstProfile = dst?.profileDir
        val srcProfile = src?.profileDir
        if (dstProfile != null && srcProfile != null) {
            val srcName = srcProfile.substringAfterLast('/')
            val dstName = dstProfile.substringAfterLast('/')
            // The script writes the source manifest into both possible
            // extension roots. Patch every copy so a files/-root manifest
            // cannot keep source paths after the profile copy was fixed.
            val dstManifests = listOfNotNull(dstProfile, dst.filesDir)
                .map { "$it/extensions.json" }
                .filter { BrowserPaths.exists(it) }
                .distinct()
            val excluded = excludedGeckoExtensions(srcPkg, options)
            for (dstExtensions in dstManifests) {
                val result = jsonPatcher.patchGeckoExtensionsJson(
                    dstExtensions,
                    srcPkg,
                    dstPkg,
                    srcName,
                    dstName,
                    excludedSourceIds = excluded
                )
                if (!result.success) results.add(result)
            }

            // prefs.js normally lives in the profile even when the XPI
            // packages were found under files/.
            val srcPrefs = listOf(
                "$srcProfile/prefs.js", "${src.filesDir}/prefs.js"
            ).firstOrNull { BrowserPaths.exists(it) }
            val dstPrefs = "$dstProfile/prefs.js"
            if (srcPrefs != null && BrowserPaths.exists(dstPrefs)) {
                val result = jsonPatcher.syncGeckoUuids(srcPrefs, dstPrefs)
                if (!result.success) results.add(result)
            }
        } else {
            results.add(JsonPatcher.PatchResult(false, "Could not locate Gecko profile for $srcPkg/$dstPkg"))
        }
        return results
    }

    /**
     * `gecko_migrate.sh` never replaces an existing places/cookies/formhistory
     * database. It stages the source copy beside the target and writes a
     * manifest. Merge the staged copy here, then swap the merged file in.
     * A failure at any step leaves the target database untouched.
     */
    private suspend fun mergeGeckoPending(
        targetPkg: String,
        ledger: TransferLedger,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        val reports = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val manifest = try {
            RootHelper.exec("cat ${BrowserPaths.q(MERGE_MANIFEST)} 2>/dev/null").stdout
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        val pending = GeckoMerge.parseManifest(manifest)
        if (pending.isEmpty()) return@withContext (reports to failures)

        emitProgress(
            onProgress, 6, "Finishing",
            "Merging ${pending.size} Gecko database(s) without replacing target data...", 97
        )
        val targetUid = try { BrowserPaths.uid(targetPkg) } catch (_: Exception) { null }
        val appUid = android.os.Process.myUid()

        for (item in pending) {
            val touched = categoriesOf(item.kind)
            touched.forEach(ledger::begin)
            val srcLocal = File(context.cacheDir, "gecko_merge_src_${item.kind}.db")
            val dstLocal = File(context.cacheDir, "gecko_merge_dst_${item.kind}.db")
            try {
                if (!copyDbToCache(item.source, srcLocal.absolutePath, appUid) ||
                    !copyDbToCache(item.target, dstLocal.absolutePath, appUid)
                ) {
                    val detail = "${item.kind}: the staged database could not be read; " +
                        "the target database was preserved."
                    failures.add(detail)
                    touched.forEach { ledger.failed(it, detail) }
                    logMergeLine("Gecko merge failed: $detail")
                    continue
                }
                val outcome = GeckoMerge.merge(
                    GeckoMerge.Pending(item.kind, srcLocal.absolutePath, dstLocal.absolutePath)
                )
                if (!outcome.ok) {
                    failures.add(outcome.detail)
                    touched.forEach { ledger.failed(it, outcome.detail) }
                    logMergeLine("Gecko merge failed: ${outcome.detail}")
                    continue
                }
                if (!installMergedDb(dstLocal.absolutePath, item.target, targetUid)) {
                    val detail = "${item.kind}: the merged database could not be written back; " +
                        "the target database was preserved."
                    failures.add(detail)
                    touched.forEach { ledger.failed(it, detail) }
                    logMergeLine("Gecko merge failed: $detail")
                    continue
                }
                for (category in touched) {
                    val count = when (category) {
                        TransferCategory.HISTORY -> outcome.visits
                        TransferCategory.BOOKMARKS -> outcome.bookmarks
                        else -> outcome.cookies
                    }
                    ledger.moved(category, count.toLong())
                    ledger.finish(category)
                }
                reports.add("Gecko merge: ${outcome.detail}")
                logMergeLine("Gecko merge: ${outcome.detail}")
                cleanupStagedFiles(item.target)
            } finally {
                for (local in listOf(srcLocal, dstLocal)) {
                    for (suffix in DATABASE_SIDECARS_WITH_MAIN) {
                        File(local.absolutePath + suffix).delete()
                    }
                }
            }
        }
        RootHelper.exec("rm -f ${BrowserPaths.q(MERGE_MANIFEST)} 2>/dev/null || true")
        reports to failures
    }

    /** Categories whose counters a staged database carries. */
    private fun categoriesOf(kind: String): List<TransferCategory> = when (kind) {
        "places" -> listOf(TransferCategory.HISTORY, TransferCategory.BOOKMARKS)
        "places_history" -> listOf(TransferCategory.HISTORY)
        "places_bookmarks" -> listOf(TransferCategory.BOOKMARKS)
        "cookies" -> listOf(TransferCategory.COOKIES)
        else -> emptyList()
    }

    private suspend fun logMergeLine(line: String) {
        val safe = SafeLog.redactLine(line, 600)
        android.util.Log.i("Geckorium", safe)
        SafeLog.appendCommand(LOG_FILE, line)?.let { RootHelper.exec(it) }
    }

    private suspend fun copyDbToCache(source: String, dest: String, ownerUid: Int): Boolean {
        val commands = mutableListOf<String>()
        commands.add(
            "rm -f ${BrowserPaths.q(dest)} " +
                DATABASE_SIDECARS.joinToString(" ") { BrowserPaths.q("$dest$it") }
        )
        commands.add("cp -f ${BrowserPaths.q(source)} ${BrowserPaths.q(dest)} 2>/dev/null")
        // Snapshot only the durable sidecars; -shm is shared memory and must
        // never be transferred. Android SQLite replays -wal/-journal below.
        for (suffix in DATABASE_COPY_SIDECARS) {
            commands.add(
                "[ -f ${BrowserPaths.q("$source$suffix")} ] && " +
                    "cp -f ${BrowserPaths.q("$source$suffix")} " +
                    "${BrowserPaths.q("$dest$suffix")} 2>/dev/null || true"
            )
        }
        for (path in listOf(dest) + DATABASE_COPY_SIDECARS.map { "$dest$it" }) {
            commands.add(
                "[ -f ${BrowserPaths.q(path)} ] && " +
                    "chown $ownerUid:$ownerUid ${BrowserPaths.q(path)} 2>/dev/null || true"
            )
            commands.add(
                "[ -f ${BrowserPaths.q(path)} ] && " +
                    "chmod 600 ${BrowserPaths.q(path)} 2>/dev/null || true"
            )
        }
        commands.add("true")
        RootHelper.execMultiple(commands)

        val file = File(dest)
        if (!file.isFile || file.length() <= 0) return false
        // Checkpoint WAL content into the main database and verify integrity
        // with Android's SQLite before any merge or write-back touches the
        // target. A failed snapshot never reaches installMergedDb.
        val snapshot = SqliteSnapshot.checkpointAndCheck(dest, fullIntegrity = false)
        if (!snapshot.ok) {
            snapshot.errors.take(2).forEach {
                android.util.Log.w("Geckorium", "SQLite snapshot rejected: $it")
            }
            return false
        }
        return true
    }

    private suspend fun installMergedDb(
        local: String,
        target: String,
        ownerUid: String?
    ): Boolean = SafeDbSwap.install(local, target, ownerUid)

    private suspend fun cleanupStagedFiles(target: String) {
        RootHelper.exec(
            "rm -f " + DATABASE_SIDECARS_WITH_MAIN.joinToString(" ") {
                BrowserPaths.q("$target.geckorium-src$it")
            } + " 2>/dev/null || true"
        )
    }

    private suspend fun writeExtensionSelection(options: MigrationOptions): Boolean {
        val file = "$WORK_DIR/extension_selection.tsv"
        val selected = options.selectedExtensionIds
        val excluded = options.excludedExtensionIds
        if (selected == null && excluded.isEmpty()) {
            RootHelper.exec("rm -f ${BrowserPaths.q(file)} 2>/dev/null || true")
            return true
        }
        val mode = if (selected != null) "include" else "exclude"
        val ids = (selected ?: excluded)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 256 &&
                it.all { c -> c.code in 0x20..0x7e } }
            .distinct()
        val lines = listOf("MODE=$mode") + ids.map { "ID=$it" }
        val command = buildString {
            append("mkdir -p ${BrowserPaths.q(WORK_DIR)}; ")
            append("rm -f ${BrowserPaths.q(file)}; ")
            append("umask 077; printf '%s\\n' ")
            lines.forEach { append(BrowserPaths.q(it)); append(' ') }
            append("> ${BrowserPaths.q(file)}; chmod 600 ${BrowserPaths.q(file)}")
        }
        return RootHelper.exec(command).success
    }

    private suspend fun excludedChromiumExtensions(
        srcPkg: String,
        options: MigrationOptions
    ): Set<String> {
        if (options.selectedExtensionIds == null && options.excludedExtensionIds.isEmpty()) {
            return emptySet()
        }
        val profile = try { BrowserPaths.chromiumProfile(srcPkg) } catch (_: Exception) { null }
            ?: return options.excludedExtensionIds
        return try {
            ExtensionMigrator.collectChromium(profile)
                .filterNot { options.isExtensionSelected(it.id) }
                .map { it.id }
                .toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            options.excludedExtensionIds
        }
    }

    private suspend fun excludedGeckoExtensions(
        srcPkg: String,
        options: MigrationOptions
    ): Set<String> {
        if (options.selectedExtensionIds == null && options.excludedExtensionIds.isEmpty()) {
            return emptySet()
        }
        val profile = try { BrowserPaths.geckoProfile(srcPkg) } catch (_: Exception) { null }
            ?: return options.excludedExtensionIds
        return try {
            ExtensionMigrator.collectGecko(profile)
                .filterNot { options.isExtensionSelected(it.id) }
                .map { it.id }
                .toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            options.excludedExtensionIds
        }
    }

    private fun progressPct(p: Int, e: BrowserType) = if (e == BrowserType.GECKO) intArrayOf(12,22,45,70,85,92).getOrElse(p){92} else intArrayOf(8,22,38,52,62,75,85,92).getOrElse(p){95}

    // The callback updates a StateFlow, which is thread safe. Hopping to the
    // main thread for every log line made long transfers wait for the UI.
    private suspend fun emitProgress(
        cb: suspend (MigrationResult.Progress) -> Unit, ph: Int, nm: String, d: String, pct: Int
    ) = cb(MigrationResult.Progress(ph, nm, d, pct))

    private fun isBenignDiscoveryError(error: String): Boolean =
        error.contains("PROFILE NOT FOUND")

    private fun buildResult(
        exit: Int,
        errs: List<String>,
        warns: List<String>,
        patchFailures: List<String>,
        lines: List<String>,
        mergeReports: List<String> = emptyList(),
        scriptFailedItems: List<String> = emptyList(),
        journal: TransferJournal.Snapshot? = null
    ): MigrationResult {
        val hardScriptErrors = errs.filterNot { isBenignDiscoveryError(it) }
        val detailParts = mutableListOf<String>()
        detailParts.addAll(hardScriptErrors.take(6))
        detailParts.addAll(scriptFailedItems.take(6))
        if (journal != null && journal.state != TransferJournal.State.COMPLETE) {
            detailParts.add("Journal state: ${journal.state.name}")
        }
        detailParts.addAll(lines.takeLast(10))
        val detail = detailParts.distinct().joinToString("\n")
        val state = ScriptProtocol.exitState(exit)
        return when (state) {
            ScriptProtocol.ExitState.COMPLETE -> {
                if (patchFailures.isNotEmpty() || hardScriptErrors.isNotEmpty()) {
                    MigrationResult.Partial(
                        message = "The main data was copied, but some items need attention.",
                        successItems = (listOf("Profile data copied to the target.") + mergeReports).distinct(),
                        failedItems = (patchFailures + hardScriptErrors + scriptFailedItems).distinct(),
                        warnings = warns.distinct(),
                        logPath = LOG_FILE
                    )
                } else {
                    MigrationResult.Success(
                        mergeReports.joinToString("\n"),
                        warns.distinct(),
                        LOG_FILE
                    )
                }
            }
            ScriptProtocol.ExitState.PARTIAL -> MigrationResult.Partial(
                message = "The transfer finished with item errors. The target backup can be restored.",
                successItems = (listOf("Profile data was copied to the target.") + mergeReports).distinct(),
                failedItems = (patchFailures + hardScriptErrors + scriptFailedItems)
                    .distinct()
                    .ifEmpty { listOf("One or more items were skipped; see the migration log.") },
                warnings = warns.distinct(),
                logPath = LOG_FILE
            )
            ScriptProtocol.ExitState.VALIDATION_FAILED -> MigrationResult.Failure(
                "Migration stopped before changing the target (exit=20).",
                detail,
                LOG_FILE,
                Aftermath.UNTOUCHED
            )
            ScriptProtocol.ExitState.FAILED_ROLLED_BACK -> MigrationResult.Failure(
                "Migration failed; the target was restored from its backup (exit=21).",
                detail,
                LOG_FILE,
                Aftermath.ROLLED_BACK
            )
            ScriptProtocol.ExitState.FAILED_ROLLBACK_INCOMPLETE -> MigrationResult.Failure(
                "Migration failed and the rollback is incomplete (exit=22). " +
                    "Restore the backup before using the target.",
                detail,
                LOG_FILE,
                Aftermath.ROLLBACK_INCOMPLETE
            )
            ScriptProtocol.ExitState.CANCELLED_ROLLED_BACK -> MigrationResult.Failure(
                "Migration cancelled; the target was restored from its backup (exit=30).",
                detail,
                LOG_FILE,
                Aftermath.CANCELLED
            )
            ScriptProtocol.ExitState.CANCELLED_ROLLBACK_INCOMPLETE -> MigrationResult.Failure(
                "Migration cancelled and the rollback is incomplete (exit=31). " +
                    "Restore the backup before using the target.",
                detail,
                LOG_FILE,
                Aftermath.CANCELLED_INCOMPLETE
            )
            ScriptProtocol.ExitState.UNKNOWN -> MigrationResult.Failure(
                "Failed (exit=$exit)",
                detail,
                LOG_FILE
            )
        }
    }
}

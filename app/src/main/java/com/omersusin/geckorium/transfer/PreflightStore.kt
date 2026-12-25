package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.FirefoxAccountInspector
import com.omersusin.geckorium.core.FirefoxAccountState
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.MigrationCacheCleaner
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.detect.ProfileMap
import com.omersusin.geckorium.core.engine.Workspace
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionPlan
import com.omersusin.geckorium.core.extensions.ExtensionReader
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.probe.ProfileProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * What is known about the chosen pair before anything is written. Fields arrive
 * one after another, so every one has an "unknown" value.
 */
internal data class Preflight(
    /** "source>target". Empty when there is nothing to check. */
    val key: String = "",
    val loading: Boolean = false,
    /** Real number of items in the source, by category. */
    val counts: Map<TransferCategory, Long> = emptyMap(),
    val account: FirefoxAccountState? = null,
    val extensions: ExtensionPlan? = null,
    val extensionsLoaded: Boolean = false,
    /** What the profile of the target says. null = never opened, or nobody knows. */
    val targetRunsExtensions: Boolean? = null,
    /** The source is a Chrome that gave its passwords to Google. */
    val passwordsAtGoogle: Boolean = false,
    /** null = not checked yet. */
    val sourceReady: Boolean? = null,
    val targetReady: Boolean? = null,
    /** Size of the target profile, which is what the backup will hold. -1 = unknown. */
    val backupBytes: Long = -1,
    val freeBytes: Long = -1
) {
    val spaceNeeded: Long get() = if (backupBytes < 0) -1 else StorageSpacePolicy.requiredKb(backupBytes / 1024) * 1024
    val spaceTooLow: Boolean get() = spaceNeeded > 0 && freeBytes in 0 until spaceNeeded

    /** Extensions that can do something for this pair, also when only as a link. */
    val extensionIds: Set<String> get() = extensions?.ids.orEmpty()
}

/** Loads [Preflight] once per pair and keeps it across rotation. */
internal class PreflightStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow(Preflight())
    val state: StateFlow<Preflight> = _state.asStateFlow()
    private var job: Job? = null
    private val round = AtomicInteger()

    /** Cheap to call often. Starts work only when the pair really changed. */
    fun ensure(route: Route, accessReady: Boolean) {
        val source = route.source
        val target = route.target
        if (!accessReady || !route.isValid || source == null || target == null) {
            if (_state.value.key.isNotEmpty()) {
                job?.cancel()
                _state.value = Preflight()
            }
            return
        }
        val key = TransferSetup.pairKey(source.packageName, target.packageName)
        if (_state.value.key == key || graph.transfers.isBusy) return
        load(key, source, target)
    }

    /** Call after a transfer or restore: the numbers are old now. */
    fun invalidate() {
        job?.cancel()
        _state.value = Preflight()
    }

    private fun load(key: String, source: InstalledBrowser, target: InstalledBrowser) {
        job?.cancel()
        _state.value = Preflight(key = key, loading = true)
        job = graph.scope.launch(Dispatchers.IO) {
            // A folder per round: the last round may still be tidying up after itself.
            val folder = "${MigrationCacheCleaner.PREFLIGHT}/${round.incrementAndGet()}"
            RootFiles(graph.app.cacheDir, folder).use { files ->
                coroutineScope {
                    async { step { space(target) } }
                    if (source.engine == EngineKind.GECKO && target.engine == EngineKind.GECKO) {
                        async { step { account(source, files) } }
                    }
                    val from = step { BrowserPaths.scan(source.packageName) }
                    async { step { counts(source, from) } }
                    val to = step { BrowserPaths.scan(target.packageName) }
                    ready(target, to)
                    step { extensions(source, target, from, to, files) }
                }
            }
            _state.update { it.copy(loading = false) }
        }
    }

    /** One failed check leaves its field unknown; the others go on. */
    private suspend fun <T> step(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun counts(source: InstalledBrowser, from: ProfileMap?) {
        val probe = ProfileProbe(graph.app)
        val gecko = from?.gecko().takeIf { source.engine == EngineKind.GECKO }
        val chromium = from?.chromium().takeIf { source.engine == EngineKind.CHROMIUM }
        val isApp = source.engine != EngineKind.GECKO && source.engine != EngineKind.CHROMIUM
        _state.update {
            it.copy(
                sourceReady = gecko != null || chromium != null || (isApp && from != null),
                passwordsAtGoogle = chromium != null && from?.keepsPasswordsAtGoogle == true
            )
        }
        val counts = when {
            gecko != null -> probe.gecko(gecko)
            chromium != null -> probe.chromium(chromium)
            else -> return
        }
        _state.update { it.copy(counts = counts) }
    }

    private fun ready(target: InstalledBrowser, to: ProfileMap?) {
        val database = when (target.engine) {
            EngineKind.GECKO -> to?.gecko()?.placesDb
            EngineKind.CHROMIUM -> to?.chromium()?.history
            else -> null
        }
        _state.update {
            it.copy(
                targetReady = database != null && to?.exists(database) == true,
                targetRunsExtensions = to?.runsExtensions.takeIf { target.engine == EngineKind.CHROMIUM }
            )
        }
    }

    private suspend fun space(target: InstalledBrowser) {
        val space = Workspace.space(BrowserPaths.dataDir(target.packageName) ?: return) ?: return
        _state.update { it.copy(backupBytes = space.usedKb * 1024, freeBytes = space.freeKb * 1024) }
    }

    private suspend fun account(source: InstalledBrowser, files: RootFiles) {
        val found = FirefoxAccountInspector.inspect(source.packageName, files)
        _state.update { it.copy(account = found) }
    }

    private suspend fun extensions(
        source: InstalledBrowser, target: InstalledBrowser, from: ProfileMap?, to: ProfileMap?, files: RootFiles
    ) {
        val plan = try {
            val inSource = list(source, from, files)
            val runs = TransferCapabilities.runsExtensions(
                target.engine, target.packageName, _state.value.targetRunsExtensions
            )
            inSource?.let {
                ExtensionPlan.of(source.engine, target.engine, it, list(target, to, files).orEmpty(), runs, graph.twins)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        _state.update { it.copy(extensions = plan, extensionsLoaded = true) }
    }

    /** Null when the browser has no profile that could be read. */
    private suspend fun list(browser: InstalledBrowser, map: ProfileMap?, files: RootFiles): List<BrowserExtension>? {
        val reader = ExtensionReader(files)
        return when (browser.engine) {
            EngineKind.GECKO -> map?.gecko()?.let { reader.gecko(it) }
            EngineKind.CHROMIUM -> map?.chromium()?.let { reader.chromium(it) }
            else -> null
        }
    }
}

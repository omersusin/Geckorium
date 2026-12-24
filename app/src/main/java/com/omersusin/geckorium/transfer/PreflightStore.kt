package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.BrowserInspector
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.ExtensionMigrator
import com.omersusin.geckorium.core.FirefoxAccountInspector
import com.omersusin.geckorium.core.FirefoxAccountState
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.probe.ProfileProbe
import com.omersusin.geckorium.root.RootHelper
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
import kotlinx.coroutines.withContext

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
    val targetAccount: FirefoxAccountState? = null,
    val extensions: ExtensionMigrator.Report? = null,
    val extensionsLoaded: Boolean = false,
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
    val extensionIds: Set<String>
        get() = extensions?.decisions.orEmpty().filter { it.eligible }.mapTo(LinkedHashSet()) { it.extension.id }
}

/** Loads [Preflight] once per pair and keeps it across rotation. */
internal class PreflightStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow(Preflight())
    val state: StateFlow<Preflight> = _state.asStateFlow()
    private var job: Job? = null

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
            coroutineScope {
                async { step { profiles(source, target) } }
                async { step { space(target) } }
                if (source.engine == EngineKind.GECKO && target.engine == EngineKind.GECKO) {
                    async { step { accounts(source, target) } }
                }
                async { step { extensions(source, target) } }
            }
            _state.update { it.copy(loading = false) }
        }
    }

    /** One failed check leaves its field unknown; the others go on. */
    private suspend fun step(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Unit
        }
    }

    private suspend fun profiles(source: InstalledBrowser, target: InstalledBrowser) {
        val probe = ProfileProbe(graph.app)
        when (source.engine) {
            EngineKind.GECKO -> {
                val profile = BrowserPaths.geckoProfile(source.packageName)
                _state.update { it.copy(sourceReady = profile != null) }
                if (profile != null) publish(probe.gecko(profile))
            }
            EngineKind.CHROMIUM -> {
                val profile = BrowserPaths.chromiumProfile(source.packageName)
                _state.update { it.copy(sourceReady = profile != null) }
                if (profile != null) publish(probe.chromium(profile))
            }
            else -> _state.update {
                it.copy(sourceReady = BrowserPaths.dataDir(source.packageName) != null)
            }
        }
        val ready = when (target.engine) {
            EngineKind.GECKO -> BrowserPaths.geckoProfile(target.packageName)
                ?.let { BrowserPaths.exists(it.placesDb) } ?: false
            EngineKind.CHROMIUM -> BrowserPaths.chromiumProfile(target.packageName)
                ?.let { BrowserPaths.exists(it.history) } ?: false
            else -> false
        }
        _state.update { it.copy(targetReady = ready) }
    }

    private fun publish(counts: Map<TransferCategory, Long>) =
        _state.update { it.copy(counts = it.counts + counts) }

    private suspend fun space(target: InstalledBrowser) {
        val dir = BrowserPaths.dataDir(target.packageName) ?: return
        val out = RootHelper.exec(
            // The backup leaves caches out, so they are left out here as well.
            "u=\$(du -sk ${BrowserPaths.q(dir)} 2>/dev/null | cut -f1); " +
                "c=\$(du -sk ${BrowserPaths.q("$dir/cache")} 2>/dev/null | cut -f1); " +
                "a=\$(df -k /data 2>/dev/null | tail -1 | tr -s ' ' | cut -d' ' -f4); " +
                "echo \"USED=\${u:-0} CACHE=\${c:-0} FREE=\${a:-0}\""
        ).stdout
        val used = StorageSpacePolicy.parseKeyValue(out, "USED") ?: return
        val cache = StorageSpacePolicy.parseKeyValue(out, "CACHE") ?: 0
        val free = StorageSpacePolicy.parseKeyValue(out, "FREE") ?: return
        _state.update {
            it.copy(backupBytes = (used - cache).coerceAtLeast(0) * 1024, freeBytes = free * 1024)
        }
    }

    private suspend fun accounts(source: InstalledBrowser, target: InstalledBrowser) {
        val from = FirefoxAccountInspector.inspect(source.packageName)
        _state.update { it.copy(account = from) }
        val to = FirefoxAccountInspector.inspect(target.packageName)
        _state.update { it.copy(targetAccount = to) }
    }

    private suspend fun extensions(source: InstalledBrowser, target: InstalledBrowser) {
        val preview = withContext(Dispatchers.IO) {
            BrowserInspector.extensions(source.packageName, source.engine, target.packageName, target.engine)
        }
        _state.update { it.copy(extensions = preview.report, extensionsLoaded = true) }
    }
}

package com.omersusin.geckorium.transfer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.storage.SettingsSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Role { SOURCE, TARGET }

/** The chosen pair. Either side can be null when nothing fits. */
data class Route(val source: InstalledBrowser? = null, val target: InstalledBrowser? = null) {
    val isValid: Boolean
        get() = source != null && target != null &&
            source.packageName != target.packageName &&
            source.canBeSource && target.canBeTarget
}

data class BrowserState(
    val loaded: Boolean = false,
    val installed: List<InstalledBrowser> = emptyList(),
    val route: Route = Route()
) {
    fun candidates(role: Role): List<InstalledBrowser> = installed.filter {
        if (role == Role.SOURCE) it.canBeSource else it.canBeTarget
    }
}

enum class PickError { SAME_BROWSER, NOT_A_TARGET, UNSUPPORTED }

/**
 * Installed browsers and the selected route.
 *
 * The list follows package installs while the process lives, so a browser that
 * the user installs a moment ago shows up without restarting the app.
 */
class BrowserStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()
    private var job: Job? = null

    /** Browsers added by hand that the package manager did not offer. */
    private val manual = LinkedHashMap<String, InstalledBrowser>()

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            graph.app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = refresh()
            },
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = graph.scope.launch {
            graph.ready.await()
            val found = withContext(Dispatchers.IO) { BrowserCatalog.installed(graph.app) }
            val known = found.mapTo(HashSet()) { it.packageName }
            val extra = withContext(Dispatchers.IO) {
                manual.values.filter {
                    it.packageName !in known && BrowserCatalog.isInstalled(graph.app, it.packageName)
                }
            }
            val all = found + extra
            _state.value = BrowserState(loaded = true, installed = all, route = resolve(all))
        }
    }

    /** Returns null on success. */
    fun choose(role: Role, browser: InstalledBrowser): PickError? {
        val route = _state.value.route
        val allowed = if (role == Role.SOURCE) browser.canBeSource else browser.canBeTarget
        if (!allowed) {
            return if (TransferCapabilities.canBeSource(browser.engine)) PickError.NOT_A_TARGET
            else PickError.UNSUPPORTED
        }
        val other = if (role == Role.SOURCE) route.target else route.source
        if (other?.packageName == browser.packageName) {
            // Picking the other side's browser means "the other way round".
            return if (swap()) null else PickError.SAME_BROWSER
        }
        if (_state.value.installed.none { it.packageName == browser.packageName }) {
            manual[browser.packageName] = browser
        }
        val next = if (role == Role.SOURCE) route.copy(source = browser) else route.copy(target = browser)
        val installed = (_state.value.installed + browser).distinctBy { it.packageName }
        publish(_state.value.copy(installed = installed, route = next))
        return null
    }

    fun canSwap(): Boolean {
        val (source, target) = _state.value.route
        return (source == null || source.canBeTarget) && (target == null || target.canBeSource)
    }

    fun swap(): Boolean {
        if (!canSwap()) return false
        val (source, target) = _state.value.route
        publish(_state.value.copy(route = Route(target, source)))
        return true
    }

    /** Re-selects an earlier pair, for "Transfer again" in History. */
    fun selectPair(sourcePackage: String, targetPackage: String): Boolean {
        val all = _state.value.installed
        val route = Route(
            all.firstOrNull { it.packageName == sourcePackage },
            all.firstOrNull { it.packageName == targetPackage }
        )
        if (!route.isValid) return false
        publish(_state.value.copy(route = route))
        return true
    }

    private fun publish(next: BrowserState) {
        _state.value = next
        graph.settings.put(SettingsSchema.SOURCE_PACKAGE, next.route.source?.packageName.orEmpty())
        graph.settings.put(SettingsSchema.TARGET_PACKAGE, next.route.target?.packageName.orEmpty())
    }

    private fun resolve(all: List<InstalledBrowser>): Route {
        val savedSource = graph.settings.get(SettingsSchema.SOURCE_PACKAGE)
        val savedTarget = graph.settings.get(SettingsSchema.TARGET_PACKAGE)
        val source = all.firstOrNull { it.packageName == savedSource && it.canBeSource }
            ?: all.firstOrNull { it.canBeSource && it.packageName != savedTarget }
        val target = all.firstOrNull {
            it.packageName == savedTarget && it.canBeTarget && it.packageName != source?.packageName
        } ?: all.firstOrNull { it.canBeTarget && it.packageName != source?.packageName }
        return Route(source, target)
    }
}

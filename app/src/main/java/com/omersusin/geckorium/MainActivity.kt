package com.omersusin.geckorium

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import com.omersusin.geckorium.core.ForegroundLaunchPolicy
import com.omersusin.geckorium.core.ForegroundLaunchState
import com.omersusin.geckorium.core.SupportPromptPolicy
import com.omersusin.geckorium.core.SupportPromptStore
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.ActivityMainBinding
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.history.HistoryFragment
import com.omersusin.geckorium.ui.home.HomeFragment
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.run.RunFragment
import com.omersusin.geckorium.ui.settings.AppInfo
import com.omersusin.geckorium.ui.settings.SettingsFragment
import com.omersusin.geckorium.ui.shell.RecoverySheet
import com.omersusin.geckorium.ui.shell.Shell
import com.omersusin.geckorium.ui.shell.SupportSheet
import com.omersusin.geckorium.ui.transfer.TransferFragment
import com.omersusin.geckorium.updater.UpdaterController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The only Activity: four tabs, a stack of full screens above them, and the
 * bar that shows running work.
 *
 * It holds no app state. Everything that matters lives in [AppGraph], so the
 * Activity may be recreated at any time, also in the middle of a transfer.
 */
class MainActivity : AppCompatActivity(), Shell {

    private lateinit var binding: ActivityMainBinding
    private val app: AppGraph get() = applicationContext.graph
    private var tab = R.id.tab_home
    private var launches = ForegroundLaunchState()
    private val rail by lazy(LazyThreadSafetyMode.NONE) { resources.getBoolean(R.bool.nav_rail) }

    override var updater: UpdaterController? = null
        private set

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startPending() }

    // -------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        app.startupPrefs.languageTag()?.let(AppLanguage::apply)
        super.onCreate(savedInstanceState)
        app.feel.applyTo(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        updater = UpdaterController(this)
        styleSystemBars()
        applyInsets()

        tab = savedInstanceState?.getInt(STATE_TAB, tab) ?: tab
        binding.nav.selectedItemId = tab
        binding.nav.setOnItemSelectedListener { item ->
            if (item.itemId != tab) {
                Haptics.play(binding.nav, Haptics.Event.SELECT)
                showTab(item.itemId, animate = true)
            }
            true
        }
        binding.nav.setOnItemReselectedListener { (tabFragment(tab) as? ScreenFragment<*>)?.onReselected() }
        showTab(tab, animate = false)

        binding.workBar.onOpen(::openRun)
        supportFragmentManager.addOnBackStackChangedListener(::syncOverlays)
        onBackPressedDispatcher.addCallback(this, back)
        supportFragmentManager.setFragmentResultListener(KEY_NOTIFY, this) { _, answer ->
            if (answer.getBoolean("yes")) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else startPending()
        }
        observe()
        binding.root.post {
            syncOverlays()
            resumePendingTransfer()
        }
        if (savedInstanceState == null) openWorkFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openWorkFrom(intent)
    }

    override fun onStart() {
        super.onStart()
        val now = System.currentTimeMillis()
        val (next, count) = ForegroundLaunchPolicy.onStart(launches, now)
        launches = next
        if (count) app.scope.launch(Dispatchers.IO) {
            runCatching { SupportPromptStore.recordLaunch(applicationContext, now) }
        }
        // Root or Shizuku may have been granted in another app meanwhile.
        app.access.refresh(force = !app.access.state.value.ready)
    }

    override fun onResume() {
        super.onResume()
        updater?.onResume()
    }

    override fun onStop() {
        super.onStop()
        launches = ForegroundLaunchPolicy.onStop(launches, System.currentTimeMillis())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, tab)
    }

    override fun onDestroy() {
        updater?.onDestroy()
        updater = null
        super.onDestroy()
    }

    private fun observe() {
        val look = app.feel.look.value
        lifecycleScope.launch {
            app.ready.await()
            val mode = app.settings.get(SettingsSchema.THEME_MODE)
            if (AppCompatDelegate.getDefaultNightMode() != mode) AppCompatDelegate.setDefaultNightMode(mode)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { app.feel.look.collect { if (it != look) recreate() } }
                launch { app.transfers.state.collect { renderWorkBar() } }
                launch {
                    app.access.state.collect {
                        if (!it.ready) return@collect
                        app.transfers.checkInterrupted()
                        app.backups.refresh()
                    }
                }
                launch {
                    app.transfers.interrupted.collect {
                        if (it != null && !recoveryOffered) {
                            recoveryOffered = true
                            RecoverySheet().open(supportFragmentManager)
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------- tabs

    private fun tagOf(id: Int) = "tab_" + resources.getResourceEntryName(id)

    private fun tabFragment(id: Int): Fragment? = supportFragmentManager.findFragmentByTag(tagOf(id))

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.tab_transfer -> TransferFragment()
        R.id.tab_history -> HistoryFragment()
        R.id.tab_settings -> SettingsFragment()
        else -> HomeFragment()
    }

    override fun openTab(tabId: Int) {
        closeOverlays()
        if (tab != tabId) binding.nav.selectedItemId = tabId
    }

    private fun showTab(id: Int, animate: Boolean) {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        manager.edit {
            if (animate && Motion.enabled(this@MainActivity)) setCustomAnimations(R.animator.tab_in, R.animator.tab_out)
            for (other in TABS) {
                val fragment = tabFragment(other) ?: continue
                if (other == id || fragment.isHidden) continue
                hide(fragment)
                setMaxLifecycle(fragment, Lifecycle.State.STARTED)
            }
            // Tabs are created on first use, so a cold start builds only Home.
            val existing = tabFragment(id)
            if (existing == null) add(R.id.tabs, createTab(id), tagOf(id))
            else {
                show(existing)
                setMaxLifecycle(existing, Lifecycle.State.RESUMED)
            }
        }
        tab = id
        back.isEnabled = hasBackTarget()
        renderWorkBar()
    }

    // --------------------------------------------------------------- overlays

    private fun overlays(): List<Fragment> =
        supportFragmentManager.fragments.filter { it.id == R.id.overlay && !it.isRemoving }

    override fun push(screen: Fragment) {
        val manager = supportFragmentManager
        if (manager.isStateSaved) return
        // Two quick taps must not open the same screen twice.
        if (overlays().lastOrNull()?.javaClass == screen.javaClass) return
        manager.edit {
            if (Motion.enabled(this@MainActivity)) {
                setCustomAnimations(R.animator.push_in, 0, 0, R.animator.push_out)
            }
            add(R.id.overlay, screen, screen.javaClass.name)
            addToBackStack(screen.javaClass.name)
        }
    }

    override fun pop() {
        if (!supportFragmentManager.isStateSaved) supportFragmentManager.popBackStack()
    }

    private fun closeOverlays() {
        val manager = supportFragmentManager
        if (manager.backStackEntryCount == 0 || manager.isStateSaved) return
        manager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
    }

    /** Only the top screen may be reached by TalkBack, keyboard or touch. */
    private fun syncOverlays() {
        val screens = overlays()
        val covered = supportFragmentManager.backStackEntryCount > 0
        expose(binding.shell, !covered)
        screens.forEachIndexed { index, screen -> screen.view?.let { expose(it, index == screens.lastIndex) } }
        back.isEnabled = hasBackTarget()
        renderWorkBar()
    }

    private fun expose(view: View, reachable: Boolean) {
        view.importantForAccessibility =
            if (reachable) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        (view as? ViewGroup)?.descendantFocusability =
            if (reachable) ViewGroup.FOCUS_BEFORE_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    private inline fun FragmentManager.edit(block: FragmentTransaction.() -> Unit) {
        beginTransaction().setReorderingAllowed(true).apply(block).commit()
    }

    // ------------------------------------------------------------------- back

    private fun hasBackTarget() = supportFragmentManager.backStackEntryCount > 0 || tab != R.id.tab_home

    private val back = object : OnBackPressedCallback(false) {
        private var dragged: View? = null
        private var radius = 0f
        private val rounded = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }

        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            if (!Motion.enabled(this@MainActivity)) return
            dragged = overlays().lastOrNull()?.view?.also {
                it.outlineProvider = rounded
                it.clipToOutline = true
            }
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            val view = dragged ?: return
            val t = backEvent.progress
            val side = if (backEvent.swipeEdge == BackEventCompat.EDGE_LEFT) 1 else -1
            view.scaleX = 1f - 0.1f * t
            view.scaleY = 1f - 0.1f * t
            view.translationX = side * view.dp(10f) * t
            radius = view.dp(32f) * t
            view.invalidateOutline()
        }

        override fun handleOnBackCancelled() {
            val view = dragged ?: return
            dragged = null
            Motion.spring(view, DynamicAnimation.SCALE_X, 1f)
            Motion.spring(view, DynamicAnimation.SCALE_Y, 1f)
            Motion.spring(view, DynamicAnimation.TRANSLATION_X, 0f) { view.clipToOutline = false }
        }

        override fun handleOnBackPressed() {
            dragged = null
            val top = overlays().lastOrNull()
            when {
                (top as? ScreenFragment<*>)?.onBack() == true -> handleOnBackCancelled()
                top != null -> pop()
                else -> openTab(R.id.tab_home)
            }
        }
    }

    // ------------------------------------------------------------------- work

    override fun start(request: TransferRequest) {
        app.transfers.rememberPending(request)
        val missing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (!missing || app.startupPrefs.notificationPermissionPrompted()) return startPending()
        // Ask once, before the first transfer. The transfer waits for the
        // answer: granting a permission may restart the process.
        app.startupPrefs.setNotificationPermissionPrompted()
        ConfirmSheet.open(
            supportFragmentManager, KEY_NOTIFY,
            ConfirmSheet.Spec(
                title = getString(R.string.notification_permission_title),
                text = getString(R.string.notification_permission_message),
                yes = getString(R.string.notification_permission_allow),
                no = getString(R.string.notification_permission_skip),
                icon = R.drawable.sym_notifications,
                shape = KitShape.SUNNY
            )
        )
    }

    private fun startPending() {
        val request = app.transfers.takePending() ?: return
        if (app.transfers.start(request)) openRun() else message(getString(R.string.transfer_busy))
    }

    /** Continues a request only after the permission is actually granted. */
    private fun resumePendingTransfer() {
        if (isFinishing || isDestroyed || !app.transfers.hasPending()) return
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startPending()
    }

    override fun restore(backupPath: String, targetPackage: String) {
        if (app.transfers.restore(backupPath, targetPackage)) openRun()
        else message(getString(R.string.transfer_busy))
    }

    override fun openRun() {
        if (overlays().lastOrNull() is RunFragment) return
        closeOverlays()
        push(RunFragment())
    }

    private fun openWorkFrom(intent: Intent?) {
        if (intent?.action != ACTION_SHOW_WORK) return
        intent.action = null
        if (app.transfers.state.value !is com.omersusin.geckorium.transfer.WorkState.Idle) {
            binding.root.post(::openRun)
        }
    }

    /** Home has its own big button for running work, so the bar stays away there. */
    private fun renderWorkBar() = binding.workBar.render(
        app.transfers.state.value, covered = tab == R.id.tab_home || overlays().any { it is RunFragment }
    )

    override fun resultClosed(complete: Boolean) {
        app.transfers.dismiss()
        pop()
        if (complete) lifecycleScope.launch { offerSupport() }
    }

    /** At most a quiet sheet after the third success. See SupportPromptPolicy. */
    private suspend fun offerSupport() {
        val now = System.currentTimeMillis()
        val show = withContext(Dispatchers.IO) {
            val data = runCatching { SupportPromptStore.read(applicationContext) }.getOrNull()
            val ok = data != null && SupportPromptPolicy.shouldShow(
                data, now, isSuccessResult = true, isMigrating = app.transfers.isBusy, isRestoring = false
            )
            if (ok) runCatching {
                SupportPromptStore.recordShown(applicationContext, now, AppInfo.versionName(applicationContext))
            }
            ok
        }
        if (show) SupportSheet().open(supportFragmentManager)
    }

    // ----------------------------------------------------------------- window

    override fun message(text: CharSequence) {
        val bar = Snackbar.make(binding.root, text, Snackbar.LENGTH_LONG)
        if (supportFragmentManager.backStackEntryCount == 0) {
            bar.anchorView = if (binding.workBar.isVisible) binding.workBar else binding.nav.takeIf { !rail }
        }
        bar.show()
    }

    private fun styleSystemBars() {
        val light = resources.getBoolean(R.bool.light_system_bars)
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    /**
     * The navigation view covers one system bar, so the tabs must not add
     * space for it again. Overlays get the untouched insets.
     */
    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            if (!rail) binding.nav.isVisible = !insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.tabs) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            when {
                rail && view.layoutDirection == View.LAYOUT_DIRECTION_RTL -> insets.inset(0, 0, bars.right, 0)
                rail -> insets.inset(bars.left, 0, 0, 0)
                insets.isVisible(WindowInsetsCompat.Type.ime()) -> insets
                else -> insets.inset(0, 0, 0, bars.bottom)
            }
        }
    }

    companion object {
        /** Sent by the progress and result notifications. */
        const val ACTION_SHOW_WORK = "com.omersusin.geckorium.action.SHOW_WORK"
        private const val STATE_TAB = "tab"
        private const val KEY_NOTIFY = "notify"
        private val TABS = intArrayOf(R.id.tab_home, R.id.tab_transfer, R.id.tab_history, R.id.tab_settings)

        /** Once per process, so rotation does not ask again. */
        private var recoveryOffered = false
    }
}

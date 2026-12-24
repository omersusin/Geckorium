package com.omersusin.geckorium.ui.settings

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as M
import com.omersusin.geckorium.AppLanguage
import com.omersusin.geckorium.LauncherIconManager
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.LauncherIcon
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentSettingsBinding
import com.omersusin.geckorium.root.RootHelper.AccessMode
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.transfer.BackupState
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatSize
import com.omersusin.geckorium.ui.kit.Accent
import com.omersusin.geckorium.ui.kit.BrowserIconView
import com.omersusin.geckorium.ui.kit.ChoiceSheet
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ShapeIconView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.attrColor
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.kit.formatCount
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.openLink
import com.omersusin.geckorium.ui.shell.AccessSheet
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One page with everything that can be changed. No sub-menus, no dead ends. */
class SettingsFragment : ScreenFragment<FragmentSettingsBinding>(FragmentSettingsBinding::inflate) {

    private val settings get() = graph.settings

    override fun onReady(binding: FragmentSettingsBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.settingsScroll.insetPadding(bottom = true, sides = false)
        bindAccess()
        bindProject()
        shell.updater?.attachSettings(binding.setUpdates)
        binding.setUpdatesTitle.isVisible = binding.setUpdates.childCount > 0
        binding.setUpdates.isVisible = binding.setUpdates.childCount > 0
        viewLifecycleOwner.lifecycleScope.launch {
            graph.ready.await()
            bindLook()
            bindFeel()
        }
        bindData()
    }

    override fun onDestroyView() {
        activity?.let { shell.updater?.detachSettings() }
        super.onDestroyView()
    }

    override fun onReselected() = binding.settingsScroll.smoothScrollTo(0, 0)

    // ----------------------------------------------------------------- access

    private fun bindAccess() {
        binding.setAccess.setAction { AccessSheet().open(childFragmentManager) }
        collect(graph.access.state) { drawAccess(it) }
    }

    private fun drawAccess(state: AccessState) {
        binding.setAccess.title = getString(
            when {
                state.checking -> R.string.access_pill_checking
                state.mode == AccessMode.SU_ROOT -> R.string.access_state_root
                state.mode == AccessMode.SHIZUKU_ROOT -> R.string.access_state_shizuku
                else -> R.string.access_pill_none
            }
        )
        binding.setAccess.text = getString(if (state.ready) R.string.check_access_ok else R.string.check_access_no)
        binding.setAccess.setIcon(
            if (state.ready) R.drawable.sym_verified_user else R.drawable.sym_gpp_maybe,
            if (state.ready) KitShape.SUNNY else KitShape.COOKIE_4,
            if (state.ready) Tone.MALACHITE else if (state.checking) Tone.NEUTRAL else Tone.CITRINE
        )
    }

    // ------------------------------------------------------------- appearance

    private fun bindLook() {
        val modes = listOf(
            SettingsSchema.THEME_FOLLOW_SYSTEM to binding.themeSystem,
            SettingsSchema.THEME_LIGHT to binding.themeLight,
            SettingsSchema.THEME_DARK to binding.themeDark
        )
        val current = settings.get(SettingsSchema.THEME_MODE)
        for ((mode, tile) in modes) {
            tile.isSelected = mode == current
            tile.setOnClickListener {
                if (settings.get(SettingsSchema.THEME_MODE) == mode) return@setOnClickListener
                Haptics.play(it, Haptics.Event.SELECT)
                modes.forEach { (m, other) -> other.isSelected = m == mode }
                settings.put(SettingsSchema.THEME_MODE, mode)
                graph.startupPrefs.setThemeMode(mode)
                // The ring finishes its move before the Activity is recreated.
                it.postDelayed({ AppCompatDelegate.setDefaultNightMode(mode) }, 160)
            }
        }
        bindAccents()
        binding.setBlack.setToggle(settings.get(SettingsSchema.BLACK_THEME)) { graph.feel.changeBlackTheme(it) }
        bindIcons()
        bindLanguage()
    }

    /** Circles that turn into their mineral when chosen. */
    private fun bindAccents() {
        val current = graph.feel.accent
        binding.accentGrid.removeAllViews()
        for (accent in Accent.available()) {
            val swatch = ShapeIconView(requireContext())
            val chosen = accent == current
            paintSwatch(swatch, accent, chosen, animate = false)
            val name = getString(accentName(accent))
            val cell = pickerCell(swatch, 52, name, chosen) { cell ->
                if (graph.feel.accent == accent) return@pickerCell
                Haptics.play(cell, Haptics.Event.SELECT)
                paintSwatch(swatch, accent, chosen = true, animate = true)
                cell.postDelayed({ graph.feel.changeAccent(accent) }, 220)
            }
            binding.accentGrid.addView(cell)
        }
    }

    private fun paintSwatch(view: ShapeIconView, accent: Accent, chosen: Boolean, animate: Boolean) {
        val tone = accent.tone
        val icon = if (chosen) R.drawable.sym_check else if (tone == null) R.drawable.sym_palette else 0
        view.set(icon, if (chosen) mineral(accent) else KitShape.CIRCLE, tone ?: Tone.NEUTRAL, animate)
        if (tone != null) {
            // The strong colour, because this is a colour sample, not a chip.
            view.colors(tone.accent(requireContext()), view.attrColor(M.attr.colorSurface), animate)
        }
    }

    private fun mineral(accent: Accent): KitShape = when (accent) {
        Accent.MALACHITE -> KitShape.COOKIE_9
        Accent.AZURITE -> KitShape.GEM
        Accent.CITRINE -> KitShape.SUNNY
        Accent.RHODONITE -> KitShape.CLOVER_4
        Accent.AMETHYST -> KitShape.COOKIE_6
        Accent.AQUAMARINE -> KitShape.PUFFY
        Accent.WALLPAPER -> KitShape.FLOWER
    }

    private fun accentName(accent: Accent): Int = when (accent) {
        Accent.MALACHITE -> R.string.accent_malachite
        Accent.AZURITE -> R.string.accent_azurite
        Accent.CITRINE -> R.string.accent_citrine
        Accent.RHODONITE -> R.string.accent_rhodonite
        Accent.AMETHYST -> R.string.accent_amethyst
        Accent.AQUAMARINE -> R.string.accent_aquamarine
        Accent.WALLPAPER -> R.string.accent_wallpaper
    }

    private fun bindIcons() {
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val current = withContext(Dispatchers.IO) { LauncherIconManager.currentIcon(app) }
            drawIcons(current)
        }
    }

    private fun drawIcons(current: LauncherIcon) {
        binding.iconGrid.removeAllViews()
        for (icon in LauncherIcon.entries) {
            val (drawable, label) = when (icon) {
                LauncherIcon.BRIDGE -> R.mipmap.ic_launcher_bridge to R.string.icon_bridge
                LauncherIcon.GECKOTAB -> R.mipmap.ic_launcher_geckotab to R.string.icon_geckotab
                LauncherIcon.DUALTONE -> R.mipmap.ic_launcher_dualtone to R.string.icon_dualtone
                LauncherIcon.MONOGRAM -> R.mipmap.ic_launcher_monogram to R.string.icon_monogram
            }
            val view = BrowserIconView(requireContext())
            view.setIcon(ContextCompat.getDrawable(requireContext(), drawable))
            view.morphTo(if (icon == current) KitShape.COOKIE_9 else KitShape.SQUARE, animate = false)
            binding.iconGrid.addView(pickerCell(view, 56, getString(label), icon == current) { switchIcon(it, view, icon) })
        }
    }

    private fun switchIcon(cell: View, view: BrowserIconView, icon: LauncherIcon) {
        // Android may restart the launcher entry; never do that mid-transfer.
        if (graph.transfers.isBusy) {
            Haptics.play(cell, Haptics.Event.REJECT)
            return shell.message(getString(R.string.set_busy))
        }
        Haptics.play(cell, Haptics.Event.SELECT)
        view.morphTo(KitShape.COOKIE_9)
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) { LauncherIconManager.select(app, icon) }
            drawIcons(done.icon)
            shell.message(getString(if (done.success) R.string.icon_switch_pending else R.string.icon_switch_failed))
        }
    }

    /** A picture with its name below: one cell of a visual picker. */
    private fun pickerCell(picture: View, sizeDp: Int, name: String, chosen: Boolean, onClick: (View) -> Unit): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(2), dp(8), dp(2), dp(8))
            addView(picture, dp(sizeDp), dp(sizeDp))
            addView(TextView(context).apply {
                setTextAppearance(R.style.Text_Small)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
                text = name
                if (chosen) setTextColor(attrColor(M.attr.colorOnSurface))
            })
            layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply { width = 0 }
            isSelected = chosen
            contentDescription = name
            setOnClickListener(onClick)
        }
    }

    // --------------------------------------------------------------- language

    private fun bindLanguage() {
        val tags = listOf("", "en", "tr")
        // Languages keep their own names, so everybody can find theirs.
        val names = listOf(getString(R.string.set_language_system), "English", "Türkçe")
        val current = tags.indexOf(settings.get(SettingsSchema.LANGUAGE_TAG)).coerceAtLeast(0)
        binding.setLanguage.value = names[current]
        binding.setLanguage.setAction {
            ChoiceSheet.open(this, KEY_LANGUAGE, getString(R.string.set_language), names, current)
        }
        onSheet(KEY_LANGUAGE) {
            val tag = tags.getOrElse(it.getInt("index")) { "" }
            if (tag == settings.get(SettingsSchema.LANGUAGE_TAG)) return@onSheet
            settings.put(SettingsSchema.LANGUAGE_TAG, tag)
            graph.startupPrefs.setLanguageTag(tag)
            AppLanguage.apply(tag)
        }
    }

    // ------------------------------------------------------- touch and motion

    private fun bindFeel() {
        val feel = graph.feel
        val names = listOf(R.string.haptic_off, R.string.haptic_some, R.string.haptic_all).map(::getString)
        binding.setHaptic.value = names[feel.hapticLevel]
        binding.setHaptic.setAction {
            ChoiceSheet.open(this, KEY_HAPTIC, getString(R.string.set_haptic), names, feel.hapticLevel)
        }
        onSheet(KEY_HAPTIC) {
            feel.changeHapticLevel(it.getInt("index"))
            binding.setHaptic.value = names[feel.hapticLevel]
            Haptics.landing(binding.setHaptic)
        }
        binding.setMotion.setToggle(feel.reduceMotion) { feel.changeReduceMotion(it) }
        binding.setSlide.setToggle(settings.get(SettingsSchema.START_CONTROL) == "slide") {
            settings.put(SettingsSchema.START_CONTROL, if (it) "slide" else "tap")
        }
        binding.setAwake.setToggle(settings.get(SettingsSchema.KEEP_SCREEN_ON)) {
            settings.put(SettingsSchema.KEEP_SCREEN_ON, it)
        }
    }

    // ------------------------------------------------------------------- data

    private fun bindData() {
        binding.setBackups.setAction { shell.push(BackupsFragment()) }
        collect(graph.backups.state) { drawBackups(it) }
        binding.setClear.setAction {
            if (graph.transfers.isBusy) return@setAction shell.message(getString(R.string.set_busy))
            ConfirmSheet.open(
                this, KEY_CLEAR,
                ConfirmSheet.Spec(
                    title = getString(R.string.set_clear_q),
                    text = getString(R.string.set_clear_q_text),
                    yes = getString(R.string.set_clear_yes),
                    no = getString(R.string.action_cancel),
                    icon = R.drawable.sym_cleaning_services,
                    shape = KitShape.CLOVER_4,
                    tone = Tone.AQUAMARINE
                )
            )
        }
        onSheet(KEY_CLEAR) { if (it.getBoolean("yes")) clear() }
        binding.setTrestle.setAction { TrestleSheet().open(childFragmentManager) }
    }

    private fun drawBackups(state: BackupState) {
        val items = state.items ?: return
        val count = resources.getQuantityString(
            R.plurals.n_backups, items.size, requireContext().formatCount(items.size.toLong())
        )
        binding.setBackups.text = if (items.isEmpty()) getString(R.string.bk_empty)
        else getString(R.string.bk_total, count, requireContext().formatSize(state.totalBytes))
    }

    private fun clear() {
        val shell = shell
        val ok = getString(R.string.set_cleared)
        val bad = getString(R.string.set_clear_failed)
        graph.scope.launch {
            val done = runCatching { graph.mover.clearLogsAndTemp() }.getOrDefault(false)
            shell.message(if (done) ok else bad)
        }
    }

    // ---------------------------------------------------------------- project

    private fun bindProject() {
        binding.setBug.setAction { DiagnosticsSheet().open(childFragmentManager) }
        binding.setFeature.setAction { openLink(SupportLinks.featureRequestUrl()) }
        binding.setBrowser.setAction { openLink(SupportLinks.browserSupportUrl()) }
        binding.setCode.setAction { openLink(SupportLinks.GITHUB_REPO) }
        binding.setContribute.setAction { openLink(SupportLinks.CONTRIBUTING) }
        binding.setSupport.setAction { openLink(SupportLinks.SUPPORT_HUB_GECKORIUM) }
        binding.setChannel.setAction { openLink(SupportLinks.TELEGRAM_CHANNEL) }
        binding.setGroup.setAction { openLink(SupportLinks.TELEGRAM_GROUP) }
        binding.setDeveloper.setAction { DeveloperSheet().open(childFragmentManager) }
        binding.setVersion.text = getString(R.string.set_version, AppInfo.versionName(requireContext())) +
            "\n" + getString(R.string.set_license)
    }

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val KEY_HAPTIC = "haptic"
        const val KEY_CLEAR = "clear"
    }
}

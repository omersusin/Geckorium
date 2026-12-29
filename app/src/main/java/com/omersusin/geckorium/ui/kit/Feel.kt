package com.omersusin.geckorium.ui.kit

import android.app.Activity
import android.content.res.Configuration
import androidx.annotation.ColorRes
import androidx.annotation.StyleRes
import com.google.android.material.color.DynamicColors
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.storage.SettingsSchema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Accent choices with the colour of their sample. "wallpaper" follows the system palette on Android 12+. */
enum class Accent(val id: String, @StyleRes val overlay: Int, @ColorRes val sample: Int) {
    MALACHITE("malachite", 0, R.color.gk_accent),
    AZURITE("azurite", R.style.ThemeOverlay_Geckorium_Accent_Azurite, R.color.tone_azurite_accent),
    CITRINE("citrine", R.style.ThemeOverlay_Geckorium_Accent_Citrine, R.color.tone_citrine_accent),
    RHODONITE("rhodonite", R.style.ThemeOverlay_Geckorium_Accent_Rhodonite, R.color.tone_rhodonite_accent),
    AMETHYST("amethyst", R.style.ThemeOverlay_Geckorium_Accent_Amethyst, R.color.tone_amethyst_accent),
    AQUAMARINE("aquamarine", R.style.ThemeOverlay_Geckorium_Accent_Aquamarine, R.color.tone_aquamarine_accent),
    WALLPAPER("wallpaper", 0, 0);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: MALACHITE
        fun available(): List<Accent> =
            entries.filter { it != WALLPAPER || DynamicColors.isDynamicColorAvailable() }
    }
}

/**
 * How the app looks and feels: accent, black background, haptics and motion.
 * Values are cached in fields because views read them while drawing.
 */
class Feel(private val graph: AppGraph) {

    @Volatile var reduceMotion = false
        private set
    @Volatile var hapticLevel = 2
        private set
    @Volatile var accent = Accent.MALACHITE
        private set
    @Volatile var blackTheme = false
        private set

    init {
        // Settings load off the main thread. Until then use the last known look.
        graph.startupPrefs.look()?.takeIf { it.size == 4 }?.let { (accentId, black, motion, haptics) ->
            accent = Accent.of(accentId)
            blackTheme = black.toBoolean()
            reduceMotion = motion.toBoolean()
            hapticLevel = haptics.toIntOrNull() ?: 2
        }
    }

    private val _look = MutableStateFlow(0)

    /** Increases when a change needs the Activity to be recreated. */
    val look: StateFlow<Int> = _look.asStateFlow()

    fun reload() {
        val before = accent to blackTheme
        reduceMotion = graph.settings.get(SettingsSchema.REDUCE_MOTION)
        hapticLevel = graph.settings.get(SettingsSchema.HAPTIC_LEVEL)
        accent = Accent.of(graph.settings.get(SettingsSchema.ACCENT))
        blackTheme = graph.settings.get(SettingsSchema.BLACK_THEME)
        graph.startupPrefs.setLook(
            listOf(accent.id, "$blackTheme", "$reduceMotion", "$hapticLevel")
        )
        if (before != accent to blackTheme) _look.value++
    }

    fun changeReduceMotion(value: Boolean) {
        graph.settings.put(SettingsSchema.REDUCE_MOTION, value)
        reload()
    }

    fun changeHapticLevel(value: Int) {
        graph.settings.put(SettingsSchema.HAPTIC_LEVEL, value)
        reload()
    }

    fun changeAccent(value: Accent) {
        graph.settings.put(SettingsSchema.ACCENT, value.id)
        reload()
    }

    fun changeBlackTheme(value: Boolean) {
        graph.settings.put(SettingsSchema.BLACK_THEME, value)
        reload()
    }

    /** Call in Activity.onCreate before inflating. */
    fun applyTo(activity: Activity) {
        if (accent == Accent.WALLPAPER) DynamicColors.applyToActivityIfAvailable(activity)
        else if (accent.overlay != 0) activity.theme.applyStyle(accent.overlay, true)
        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        if (blackTheme && night) activity.theme.applyStyle(R.style.ThemeOverlay_Geckorium_Black, true)
    }
}

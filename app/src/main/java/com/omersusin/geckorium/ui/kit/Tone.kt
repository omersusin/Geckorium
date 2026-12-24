package com.omersusin.geckorium.ui.kit

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import com.omersusin.geckorium.R

/**
 * Mineral tones. A tone is a ready-made colour trio that is contrast checked in
 * light and dark: text on [container] uses [onContainer]; [accent] is for
 * lines, chart parts and icons on a surface.
 *
 * Pick a tone by meaning, not by taste: one data category = one tone, always.
 */
enum class Tone(
    @ColorRes private val containerRes: Int,
    @ColorRes private val onContainerRes: Int,
    @ColorRes private val accentRes: Int
) {
    MALACHITE(R.color.tone_malachite_container, R.color.tone_malachite_on_container, R.color.tone_malachite_accent),
    AZURITE(R.color.tone_azurite_container, R.color.tone_azurite_on_container, R.color.tone_azurite_accent),
    CITRINE(R.color.tone_citrine_container, R.color.tone_citrine_on_container, R.color.tone_citrine_accent),
    RHODONITE(R.color.tone_rhodonite_container, R.color.tone_rhodonite_on_container, R.color.tone_rhodonite_accent),
    AMETHYST(R.color.tone_amethyst_container, R.color.tone_amethyst_on_container, R.color.tone_amethyst_accent),
    AQUAMARINE(R.color.tone_aquamarine_container, R.color.tone_aquamarine_on_container, R.color.tone_aquamarine_accent),
    NEUTRAL(R.color.md_surface_container_highest, R.color.md_on_surface_variant, R.color.md_outline),
    DANGER(R.color.md_error_container, R.color.md_on_error_container, R.color.md_error);

    @ColorInt fun container(context: Context): Int = ContextCompat.getColor(context, containerRes)
    @ColorInt fun onContainer(context: Context): Int = ContextCompat.getColor(context, onContainerRes)
    @ColorInt fun accent(context: Context): Int = ContextCompat.getColor(context, accentRes)

    companion object {
        fun of(index: Int): Tone = entries.getOrElse(index) { NEUTRAL }
    }
}

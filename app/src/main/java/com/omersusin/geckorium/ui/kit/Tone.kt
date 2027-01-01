package com.omersusin.geckorium.ui.kit

import android.view.View
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import com.google.android.material.R as M

/**
 * The meaning of an icon. Almost every icon is [NEUTRAL]: colour is kept for
 * things that need attention, and it never stands without words.
 *
 * The order must match the `tone` enum in res/values/attrs.xml.
 */
enum class Tone(@AttrRes private val attr: Int) {
    NEUTRAL(M.attr.colorOnSurfaceVariant),
    /** Selected, running or done. */
    ACCENT(androidx.appcompat.R.attr.colorPrimary),
    WARN(M.attr.colorTertiary),
    DANGER(androidx.appcompat.R.attr.colorError);

    @ColorInt fun color(view: View): Int = view.attrColor(attr)

    companion object {
        fun of(index: Int): Tone = entries.getOrElse(index) { NEUTRAL }
    }
}

package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

fun View.dp(value: Float): Float = value * resources.displayMetrics.density
fun View.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

/** Theme colour. Always prefer this over R.color: accents replace attributes. */
@ColorInt
fun Context.attrColor(@AttrRes attr: Int): Int = MaterialColors.getColor(this, attr, 0xFFFF00FF.toInt())

@ColorInt
fun View.attrColor(@AttrRes attr: Int): Int = context.attrColor(attr)

@ColorInt
fun mix(@ColorInt from: Int, @ColorInt to: Int, fraction: Float): Int =
    ColorUtils.blendARGB(from, to, fraction.coerceIn(0f, 1f))

fun rippleColor(@ColorInt content: Int): ColorStateList =
    ColorStateList.valueOf(ColorUtils.setAlphaComponent(content, 31))

/** Borderless-free press feedback for flat text rows. */
fun View.flatRipple() {
    background = RippleDrawable(
        rippleColor(attrColor(com.google.android.material.R.attr.colorOnSurface)), null, ColorDrawable(-1)
    )
}

/**
 * Collects while the view is at least STARTED. This is the only way screens
 * read app state, so nothing is drawn for a hidden screen.
 */
fun <T> Fragment.collect(flow: Flow<T>, block: suspend (T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { block(it) } }
    }
}

/** Adds system bar insets on top of the paddings from XML. */
fun View.insetPadding(top: Boolean = false, bottom: Boolean = false, sides: Boolean = true) {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        v.setPadding(
            l + if (sides) bars.left else 0,
            t + if (top) bars.top else 0,
            r + if (sides) bars.right else 0,
            b + if (bottom) bars.bottom else 0
        )
        insets
    }
    if (isAttachedToWindow) requestApplyInsets()
    else addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            v.requestApplyInsets()
        }

        override fun onViewDetachedFromWindow(v: View) = Unit
    })
}

/** 12480 → "12,480" or "12.480", by app language. */
fun Context.formatCount(value: Long): String = NumberFormat.getIntegerInstance(appLocale()).format(value)

fun Context.appLocale(): Locale = resources.configuration.locales[0] ?: Locale.getDefault()

val ViewGroup.children: List<View> get() = (0 until childCount).map(::getChildAt)

package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.button.MaterialButton

/**
 * Button that turns from a pill into a rounded square while it is pressed: the
 * Material 3 Expressive press response. Style it like any MaterialButton.
 */
class MorphButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialButtonStyle
) : MaterialButton(context, attrs, defStyleAttr) {

    private var press = 0f
    private val spring by lazy(LazyThreadSafetyMode.NONE) {
        Motion.springValue(context, 0f, Motion.Spatial.FAST, 0.01f) {
            press = it
            applyRadius()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyRadius()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        // The super constructor calls this before the fields above exist.
        if (isAttachedToWindow) spring.to(if (isPressed) 1f else 0f)
    }

    private fun applyRadius() {
        val visible = height - insetTop - insetBottom
        if (visible <= 0) return
        val full = visible / 2f
        val squared = minOf(full, dp(16f))
        cornerRadius = (full + (squared - full) * press).toInt().coerceAtLeast(0)
    }
}

package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.button.MaterialButton

/** A MaterialButton that gives way a little while it is pressed. */
class KitButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialButtonStyle
) : MaterialButton(context, attrs, defStyleAttr) {

    private var down = false

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        // The super constructor calls this before the button is on the screen.
        if (!isAttachedToWindow || isPressed == down) return
        down = isPressed
        val scale = if (down) 0.98f else 1f
        if (!Motion.enabled(context)) return
        animate().scaleX(scale).scaleY(scale).setStartDelay(0)
            .setDuration(resources.getInteger(com.omersusin.geckorium.R.integer.gk_press).toLong())
            .setInterpolator(Motion.CURVE).start()
    }
}

package com.omersusin.geckorium.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.kit.Accent
import com.omersusin.geckorium.ui.kit.attrColor
import com.omersusin.geckorium.ui.kit.dp

/** One accent colour. The chosen one has a check mark and a ring. */
class SwatchView(context: Context) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val check = ContextCompat.getDrawable(context, R.drawable.sym_check)?.mutate()
    private val palette = ContextCompat.getDrawable(context, R.drawable.sym_palette)?.mutate()
    private var plain = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(accent: Accent) {
        // The wallpaper has no colour of its own to show.
        plain = accent.sample == 0
        fill.color = if (plain) attrColor(M.attr.colorSurfaceContainerHigh) else ContextCompat.getColor(context, accent.sample)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = minOf(x, y)
        canvas.drawCircle(x, y, r - dp(5f), fill)
        if (isSelected) {
            ring.color = if (plain) attrColor(M.attr.colorOnSurface) else fill.color
            canvas.drawCircle(x, y, r - dp(1f), ring)
        }
        val icon = (if (isSelected) check else if (plain) palette else null) ?: return
        val half = dp(10)
        icon.setTint(attrColor(if (plain) M.attr.colorOnSurface else M.attr.colorSurface))
        icon.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
        icon.draw(canvas)
    }
}

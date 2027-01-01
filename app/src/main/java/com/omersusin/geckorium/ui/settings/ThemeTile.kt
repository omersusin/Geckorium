package com.omersusin.geckorium.ui.settings

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.attrColor
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.kit.mix

/** A tiny Home screen painted in one theme. The picture explains the choice. */
class ThemeTile @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private class Palette(
        @ColorInt val surface: Int,
        @ColorInt val panel: Int,
        @ColorInt val line: Int,
        @ColorInt val accent: Int,
        @ColorInt val ink: Int
    )

    private var mode = 0
    private val light by lazy(LazyThreadSafetyMode.NONE) { palette(night = false) }
    private val dark by lazy(LazyThreadSafetyMode.NONE) { palette(night = true) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val clip = Path()
    private val box = RectF()
    private var ring = 0f
    private val spring = Motion.springValue(context, 0f, Motion.Spatial.FAST) {
        ring = it
        invalidate()
    }

    init {
        context.withStyledAttributes(attrs, R.styleable.ThemeTile) { mode = getInt(R.styleable.ThemeTile_tileMode, 0) }
    }

    override fun setSelected(selected: Boolean) {
        val before = isSelected
        super.setSelected(selected)
        val to = if (selected) 1f else 0f
        if (before != selected && isLaidOut) spring.to(to) else spring.snap(to)
    }

    private fun palette(night: Boolean): Palette {
        val config = Configuration(resources.configuration)
        config.uiMode = config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val c = context.createConfigurationContext(config)
        val feel = context.graph.feel
        val black = night && feel.blackTheme
        return Palette(
            surface = if (black) 0xFF000000.toInt() else ContextCompat.getColor(c, R.color.gk_canvas),
            panel = ContextCompat.getColor(c, R.color.gk_surface),
            line = ContextCompat.getColor(c, R.color.gk_hairline),
            accent = ContextCompat.getColor(c, feel.accent.sample.takeIf { it != 0 } ?: R.color.gk_accent),
            ink = ContextCompat.getColor(c, R.color.gk_ink)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val inset = dp(3f)
        box.set(inset, inset, width - inset, height - inset)
        val radius = dp(12f)
        when (mode) {
            LIGHT -> paint(canvas, light, radius)
            DARK -> paint(canvas, dark, radius)
            else -> {
                paint(canvas, light, radius)
                clip.rewind()
                clip.moveTo(width.toFloat(), 0f)
                clip.lineTo(width.toFloat(), height.toFloat())
                clip.lineTo(0f, height.toFloat())
                clip.close()
                canvas.save()
                canvas.clipPath(clip)
                paint(canvas, dark, radius)
                canvas.restore()
            }
        }
        stroke.strokeWidth = dp(1f) + dp(2f) * ring.coerceIn(0f, 1.2f)
        stroke.color = mix(attrColor(M.attr.colorOutlineVariant), attrColor(androidx.appcompat.R.attr.colorPrimary), ring)
        canvas.drawRoundRect(box, radius, radius, stroke)
    }

    private fun paint(canvas: Canvas, p: Palette, radius: Float) {
        val w = box.width()
        val h = box.height()
        fill.color = p.surface
        canvas.drawRoundRect(box, radius, radius, fill)
        // The route card, two lines of the ledger and the button.
        val l = box.left + w * 0.13f
        val r = box.right - w * 0.13f
        val top = box.top + h * 0.14f
        val bottom = box.top + h * 0.72f
        val corner = dp(7f)
        fill.color = p.panel
        canvas.drawRoundRect(l, top, r, bottom, corner, corner, fill)
        stroke.color = p.line
        stroke.strokeWidth = dp(1f)
        canvas.drawRoundRect(l, top, r, bottom, corner, corner, stroke)
        val x = l + w * 0.14f
        stroke.strokeWidth = dp(2f)
        canvas.drawLine(x, top + h * 0.12f, x, bottom - h * 0.12f, stroke)
        stroke.color = p.accent
        canvas.drawLine(x, top + h * 0.12f, x, top + h * 0.30f, stroke)
        val half = w * 0.055f
        fill.color = p.accent
        for (y in floatArrayOf(top + h * 0.11f, bottom - h * 0.11f)) {
            canvas.drawRoundRect(x - half, y - half, x + half, y + half, half / 2, half / 2, fill)
            stroke.color = p.line
            stroke.strokeWidth = dp(3f)
            canvas.drawLine(x + w * 0.14f, y, r - w * 0.14f, y, stroke)
        }
        fill.color = p.ink
        canvas.drawRoundRect(l, box.top + h * 0.78f, r, box.top + h * 0.89f, dp(4f), dp(4f), fill)
    }

    private companion object {
        const val LIGHT = 1
        const val DARK = 2
    }
}

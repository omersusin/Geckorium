package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Big number whose digits roll like a mileage counter. It is a real TextView:
 * text appearance, large fonts and TalkBack work as usual, only drawing and
 * width are custom.
 */
class RollingNumberView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {

    /** Drawn before the digits: Turkish writes "%42". */
    private var prefix = ""

    /** Drawn after the digits in the same style: English writes "42%". */
    private var suffix = ""

    /** [pattern] is the number format with "0" in place of the number. */
    fun setPattern(pattern: String) {
        prefix = pattern.substringBefore('0')
        suffix = pattern.substringAfter('0', "")
        sync()
    }

    private var target = 0L
    private var shown = 0f
    private var formatted = "0"
    private val spring = Motion.springValue(context, 0f, Motion.Spatial.SLOW, 0.001f) {
        shown = it
        invalidate()
    }

    init {
        fontFeatureSettings = "tnum"
        includeFontPadding = false
        sync()
    }

    fun setNumber(value: Long, animate: Boolean = true) {
        if (value == target && formatted.isNotEmpty()) return
        target = value
        sync()
        if (animate && isShown) spring.to(value.toFloat()) else spring.snap(value.toFloat())
    }

    private fun sync() {
        formatted = context.formatCount(target)
        // Keeps accessibility, measuring and fallback drawing correct.
        text = prefix + formatted + suffix
    }

    override fun onDraw(canvas: Canvas) {
        val value = shown.coerceAtLeast(0f)
        if (abs(value - target) < 0.004f || target > 9_999_999L) {
            super.onDraw(canvas)
            return
        }
        val p: TextPaint = paint
        p.color = currentTextColor
        p.textAlign = Paint.Align.LEFT
        val digit = p.measureText("0")
        val line = ceil(p.fontMetrics.descent - p.fontMetrics.ascent)
        val baseline = (height - paddingTop - paddingBottom - line) / 2f + paddingTop - p.fontMetrics.ascent
        val total = p.measureText(prefix + formatted + suffix)
        val free = width - paddingLeft - paddingRight - total
        val rtlSafeGravity = android.view.Gravity.getAbsoluteGravity(gravity, layoutDirection) and
            android.view.Gravity.HORIZONTAL_GRAVITY_MASK
        var x = paddingLeft + when (rtlSafeGravity) {
            android.view.Gravity.CENTER_HORIZONTAL -> free / 2f
            android.view.Gravity.RIGHT -> free
            else -> 0f
        }
        canvas.save()
        canvas.clipRect(0f, baseline + p.fontMetrics.ascent, width.toFloat(), baseline + p.fontMetrics.descent)
        canvas.drawText(prefix, x, baseline, p)
        x += p.measureText(prefix)
        var place = formatted.count { it.isDigit() } - 1
        for (c in formatted) {
            if (!c.isDigit()) {
                canvas.drawText(c.toString(), x, baseline, p)
                x += p.measureText(c.toString())
                continue
            }
            drawWheel(canvas, p, value, place, x, baseline, line)
            x += digit
            place--
        }
        canvas.drawText(suffix, x, baseline, p)
        canvas.restore()
    }

    private fun drawWheel(canvas: Canvas, p: Paint, value: Float, place: Int, x: Float, baseline: Float, line: Float) {
        var unit = 1f
        repeat(place) { unit *= 10f }
        val scaled = value / unit
        val whole = scaled.toLong()
        // A higher wheel only turns while the lower one passes from 9 to 0.
        val fraction = if (place == 0) scaled - whole
        else (((value % unit) / unit - 0.9f) * 10f).coerceIn(0f, 1f)
        val current = (whole % 10).toInt()
        val hidden = whole == 0L && place > 0
        if (!hidden) canvas.drawText(DIGITS[current], x, baseline - fraction * line, p)
        if (fraction > 0f) canvas.drawText(DIGITS[(current + 1) % 10], x, baseline + (1f - fraction) * line, p)
    }

    private companion object {
        val DIGITS = Array(10) { it.toString() }
    }
}

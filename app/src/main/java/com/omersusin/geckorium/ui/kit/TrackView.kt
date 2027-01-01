package com.omersusin.geckorium.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.google.android.material.R as M
import com.omersusin.geckorium.R

/**
 * The thin line of one ledger row. It shows only facts: empty while the row
 * waits, a moving piece while the engine works on it, and afterwards the real
 * share that arrived.
 */
class TrackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var share = 0f
    private var busy = false
    private var tone = Tone.ACCENT
    private var place = 0f
    private var fill: ValueAnimator? = null
    private var run: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [share] 0..1 of the items that arrived. */
    fun show(share: Float, tone: Tone = Tone.ACCENT, animate: Boolean = true) {
        val from = if (busy) 0f else this.share
        setBusy(false)
        this.tone = tone
        fill?.cancel()
        if (!animate || !isShown || !Motion.enabled(context) || from == share) {
            this.share = share
            return invalidate()
        }
        fill = ValueAnimator.ofFloat(from, share).apply {
            duration = resources.getInteger(R.integer.gk_draw).toLong()
            interpolator = Motion.CURVE
            addUpdateListener {
                this@TrackView.share = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun showBusy() {
        fill?.cancel()
        share = 0f
        tone = Tone.ACCENT
        setBusy(true)
        invalidate()
    }

    private fun setBusy(next: Boolean) {
        busy = next
        if (!next) {
            run?.cancel()
            run = null
        } else if (run == null && isAttachedToWindow && Motion.enabled(context)) {
            run = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1400
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    place = it.animatedFraction
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (busy) setBusy(true)
    }

    override fun onDetachedFromWindow() {
        run?.cancel()
        run = null
        fill?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val half = h / 2
        val room = width - h
        if (room <= 0) return
        paint.strokeWidth = h
        paint.color = attrColor(M.attr.colorOutlineVariant)
        canvas.drawLine(half, half, half + room, half, paint)
        paint.color = tone.color(this)
        if (busy) {
            // Without motion a still piece says "in progress".
            val length = 0.28f
            val at = if (run == null) 0f else place * (1 + length) - length
            val from = at.coerceIn(0f, 1f)
            val to = (at + length).coerceIn(0f, 1f)
            line(canvas, half, room, from, to)
        } else if (share > 0f) line(canvas, half, room, 0f, share.coerceIn(0.01f, 1f))
    }

    private fun line(canvas: Canvas, half: Float, room: Float, from: Float, to: Float) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val a = if (rtl) 1 - from else from
        val b = if (rtl) 1 - to else to
        canvas.drawLine(half + a * room, half, half + b * room, half, paint)
    }
}

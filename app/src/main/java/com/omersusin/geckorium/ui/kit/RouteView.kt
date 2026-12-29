package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.core.content.withStyledAttributes
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.art.GeckoRig
import com.omersusin.geckorium.core.art.Sketch
import com.omersusin.geckorium.core.art.Track

/**
 * The line between two browsers. The gecko walks along it and its place is the
 * real progress: 0 is the source, 1 is the target.
 *
 * The frame loop stops by itself when nothing moves, so a resting gecko costs
 * no battery. It blinks from time to time while the view is visible.
 */
class RouteView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val length = dp(GECKO)
    private val rig = GeckoRig(length)
    private val sketch = CanvasSketch()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2f)
    }
    private var vertical = false
    private var progress = 0f
    private var way = 0f
    private var snap = true
    private var lastFrame = 0L
    private var lastStep = 0L
    private var arrived = false

    /** Set true only while the user watches real work. */
    var stepHaptics = false

    /** Runs once when the gecko reaches the place given to [walkTo]. */
    var onArrived: (() -> Unit)? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        context.withStyledAttributes(attrs, R.styleable.RouteView) {
            vertical = getBoolean(R.styleable.RouteView_routeVertical, false)
        }
        rig.onFootfall = { _, _, _ ->
            val now = SystemClock.uptimeMillis()
            if (stepHaptics && now - lastStep > 90) {
                lastStep = now
                Haptics.play(this, Haptics.Event.STEP)
            }
        }
    }

    private val blinker = object : Runnable {
        override fun run() {
            if (!isShown || !Motion.enabled(context)) return
            wake()
            postDelayed(this, 2600L + SystemClock.uptimeMillis() % 2400)
        }
    }

    /** The whole gecko stays on the line, so its nose starts one body length in. */
    private val target get() = length + (way - length) * progress

    fun walkTo(progress: Float, animate: Boolean = true) {
        val next = progress.coerceIn(0f, 1f)
        if (next == this.progress && !snap) return
        this.progress = next
        arrived = false
        if (!animate || !Motion.enabled(context)) snap = true
        wake()
    }

    fun look(side: Float) {
        rig.look(side)
        wake()
    }

    fun flick() {
        rig.flick()
        wake()
    }

    private fun wake() {
        lastFrame = 0
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(blinker, 1800)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blinker)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(blinker)
        if (visibility == VISIBLE) postDelayed(blinker, 1800)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = lay()

    override fun onRtlPropertiesChanged(layoutDirection: Int) = lay()

    private fun lay() {
        val w = width.toFloat()
        val h = height.toFloat()
        way = if (vertical) h else w
        if (way <= 0) return
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        rig.setTrack(
            Track(
                if (vertical) floatArrayOf(w / 2, 0f, w / 2, h)
                else if (rtl) floatArrayOf(w, h / 2, 0f, h / 2)
                else floatArrayOf(0f, h / 2, w, h / 2)
            )
        )
        snap = true
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val long = dp(160)
        val short = dp(56)
        setMeasuredDimension(
            resolveSize(if (vertical) short else long, widthMeasureSpec),
            resolveSize(if (vertical) long else short, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (way <= length) return
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrame = now
        if (snap) {
            rig.place(target)
            snap = false
        }
        val more = rig.advance(target, dt)
        paint.color = attrColor(M.attr.colorOutlineVariant)
        stretch(canvas, 0f, way)
        paint.color = attrColor(androidx.appcompat.R.attr.colorPrimary)
        val tail = rig.head - length * 0.9f
        if (tail > 0) stretch(canvas, 0f, tail)
        sketch.canvas = canvas
        rig.draw(
            sketch,
            body = attrColor(androidx.appcompat.R.attr.colorPrimary),
            marks = attrColor(M.attr.colorPrimaryContainer),
            eye = attrColor(M.attr.colorSurfaceContainer),
            pupil = attrColor(M.attr.colorOnSurface),
            tongueColor = attrColor(androidx.appcompat.R.attr.colorError)
        )
        if (!arrived && kotlin.math.abs(rig.head - target) < length * 0.05f) {
            arrived = true
            onArrived?.let { post(it) }
        }
        if (more && Motion.enabled(context)) postInvalidateOnAnimation() else lastFrame = 0
    }

    private fun stretch(canvas: Canvas, from: Float, to: Float) {
        val x = width / 2f
        val y = height / 2f
        when {
            vertical -> canvas.drawLine(x, from, x, to, paint)
            layoutDirection == LAYOUT_DIRECTION_RTL -> canvas.drawLine(way - from, y, way - to, y, paint)
            else -> canvas.drawLine(from, y, to, y, paint)
        }
    }

    private companion object {
        const val GECKO = 84f
    }
}

/** Android's side of the shared gecko drawing. */
private class CanvasSketch : Sketch {
    lateinit var canvas: Canvas
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    override fun circle(x: Float, y: Float, radius: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(x, y, radius, fill)
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawLine(x1, y1, x2, y2, stroke)
    }

    override fun curve(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float, width: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = width
        path.rewind()
        path.moveTo(x1, y1)
        path.quadTo(cx, cy, x2, y2)
        canvas.drawPath(path, stroke)
    }

    override fun shape(corners: FloatArray, color: Int) {
        val n = corners.size
        path.rewind()
        path.moveTo((corners[n - 2] + corners[0]) / 2, (corners[n - 1] + corners[1]) / 2)
        for (i in 0 until n step 2) {
            val j = (i + 2) % n
            path.quadTo(corners[i], corners[i + 1], (corners[i] + corners[j]) / 2, (corners[i + 1] + corners[j + 1]) / 2)
        }
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
    }
}

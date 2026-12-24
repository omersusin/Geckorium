package com.omersusin.geckorium.ui.kit

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.os.SystemClock
import android.view.View
import com.google.android.material.R as M
import com.omersusin.geckorium.graph

/**
 * Puts a [GeckoRig] on a path inside any View: route line, footprints, frame
 * loop, blinking and footstep haptics. The loop stops by itself when nothing
 * moves, so a resting gecko costs no battery.
 */
class GeckoActor(private val view: View, lengthDp: Float) {

    private val length = view.dp(lengthDp)
    private val rig = GeckoRig(length)
    private val path = Path()
    private val measure = PathMeasure()
    private val done = Path()

    private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = view.dp(5f)
        pathEffect = DashPathEffect(floatArrayOf(0.1f, view.dp(13f)), 0f)
    }
    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = view.dp(14f)
    }

    private val prints = ArrayDeque<FloatArray>()
    private var lastFrame = 0L
    private var lastStepHaptic = 0L
    private var target = 0f
    private var snapNext = true

    /** Set true only while the user watches real work. */
    var stepHaptics = false
    var showTrail = true
    val trackLength: Float get() = measure.length
    val head: Float get() = rig.head

    init {
        rig.onFootfall = { x, y, angle ->
            if (showTrail) {
                if (prints.size == MAX_PRINTS) prints.removeFirst()
                prints.addLast(floatArrayOf(x, y, angle))
            }
            val now = SystemClock.uptimeMillis()
            if (stepHaptics && now - lastStepHaptic > 90) {
                lastStepHaptic = now
                Haptics.play(view, Haptics.Event.STEP)
            }
        }
    }

    private val blinker = object : Runnable {
        override fun run() {
            if (!view.isShown || !Motion.enabled(view.context)) return
            lastFrame = 0
            view.invalidate()
            view.postDelayed(this, 2600L + (SystemClock.uptimeMillis() % 2400))
        }
    }

    fun attach() {
        view.removeCallbacks(blinker)
        view.postDelayed(blinker, 1800)
    }

    fun detach() = view.removeCallbacks(blinker)

    /** New geometry. The gecko keeps its relative place on the route. */
    fun setPath(next: Path) {
        val fraction = if (measure.length > 0) target / measure.length else 0f
        path.set(next)
        measure.setPath(path, false)
        rig.setTrack(path)
        prints.clear()
        target = fraction * measure.length
        snapNext = true
        view.invalidate()
    }

    fun walkTo(distance: Float, animate: Boolean = true) {
        target = distance
        if (!animate || !Motion.enabled(view.context)) snapNext = true
        lastFrame = 0
        view.invalidate()
    }

    fun clearTrail() = prints.clear()

    fun look(side: Float) {
        rig.look(side)
        view.invalidate()
    }

    fun flick() {
        rig.flick()
        lastFrame = 0
        view.invalidate()
    }

    fun drawRoute(canvas: Canvas) {
        if (measure.length <= 0f) return
        dots.color = view.attrColor(M.attr.colorOutlineVariant)
        canvas.drawPath(path, dots)
        if (!showTrail || rig.head <= 0f) return
        done.rewind()
        // The trail ends under the belly so the head points into open space.
        val end = (rig.head - length * 0.3f).coerceIn(0f, measure.length)
        if (end > 1f && measure.getSegment(0f, end, done, true)) {
            trail.color = view.attrColor(M.attr.colorPrimaryContainer)
            canvas.drawPath(done, trail)
        }
        val ink = view.attrColor(androidx.appcompat.R.attr.colorPrimary)
        prints.forEachIndexed { index, p ->
            val alpha = (0.42f * (index + 1) / prints.size * 255).toInt()
            rig.drawFoot(canvas, p[0], p[1], p[2], (ink and 0x00FFFFFF) or (alpha shl 24), 0.9f)
        }
    }

    /** Advances by the real frame time and draws. Call last in onDraw. */
    fun drawGecko(canvas: Canvas) {
        if (measure.length <= 0f) return
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrame = now
        if (snapNext) {
            rig.place(target)
            snapNext = false
        }
        val more = rig.advance(target, dt)
        rig.draw(
            canvas,
            body = view.attrColor(androidx.appcompat.R.attr.colorPrimary),
            marks = view.attrColor(M.attr.colorPrimaryContainer),
            eye = view.attrColor(M.attr.colorSurface),
            pupil = view.attrColor(M.attr.colorOnSurface),
            tongueColor = Tone.RHODONITE.accent(view.context)
        )
        if (more && Motion.enabled(view.context)) view.postInvalidateOnAnimation() else lastFrame = 0
    }

    private companion object {
        const val MAX_PRINTS = 36
    }
}

package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/**
 * The route on Home: a winding line between two browser icons with the gecko
 * on it. How far the gecko stands tells how ready the transfer is.
 *
 * The icons are normal Views on top of this one. Give their centres to
 * [setAnchors] after layout.
 */
class RouteHeroView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val actor = GeckoActor(this, 118f).apply { showTrail = false }
    private val path = Path()
    private var anchors = floatArrayOf(0f, 0f, 0f, 0f)
    private var readiness = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setAnchors(ax: Float, ay: Float, bx: Float, by: Float) {
        val next = floatArrayOf(ax, ay, bx, by)
        if (next.contentEquals(anchors)) return
        anchors = next
        path.rewind()
        path.moveTo(ax, ay)
        val dy = by - ay
        val dx = bx - ax
        if (kotlin.math.abs(dy) > kotlin.math.abs(dx) * 0.4f) {
            // Portrait: drop down, sweep across, drop down.
            path.cubicTo(ax, ay + dy * 0.62f, bx, by - dy * 0.62f, bx, by)
        } else {
            // Wide: one lazy wave.
            path.cubicTo(ax + dx * 0.35f, ay + height * 0.42f, bx - dx * 0.35f, by - height * 0.42f, bx, by)
        }
        actor.setPath(path)
        actor.walkTo(readiness * actor.trackLength, animate = false)
    }

    /** 0 = at the source, 1 = at the target. */
    fun setReadiness(value: Float, animate: Boolean = true) {
        if (value == readiness) return
        readiness = value
        actor.walkTo(value * actor.trackLength, animate)
    }

    fun look(side: Float) = actor.look(side)
    fun flick() = actor.flick()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        actor.attach()
    }

    override fun onDetachedFromWindow() {
        actor.detach()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        actor.drawRoute(canvas)
        actor.drawGecko(canvas)
    }
}

package com.omersusin.geckorium.ui.kit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A gecko seen from above that can walk along any path.
 *
 * How it moves
 * - The spine follows the path; the body sways only while the gecko moves.
 * - Every foot is planted in the world. A foot lifts when the body has moved
 *   too far away from it, and the diagonal pairs take turns. So the gait
 *   follows the real speed and the feet never slide.
 *
 * Units: every size is a fraction of [length] (nose to tail tip), so the rig
 * looks the same at any scale. The class has no Android View inside: call
 * [advance] with the elapsed time, then [draw].
 */
class GeckoRig(private val length: Float) {

    private class Foot(val front: Boolean, val side: Int) {
        var x = 0f
        var y = 0f
        var angle = 0f
        var fromX = 0f
        var fromY = 0f
        var fromAngle = 0f
        var toX = 0f
        var toY = 0f
        var toAngle = 0f
        var t = 1f
        var duration = 0.15f
        var home = floatArrayOf(0f, 0f, 0f)
        val swinging get() = t < 1f
    }

    // Front left + rear right move together, then front right + rear left.
    private val feet = arrayOf(Foot(true, -1), Foot(false, 1), Foot(true, 1), Foot(false, -1))

    private val measure = PathMeasure()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)
    private val sx = FloatArray(SPINE + 1)
    private val sy = FloatArray(SPINE + 1)
    private val sa = FloatArray(SPINE + 1)
    private val outline = Path()
    private val limb = Path()

    var head = 0f
        private set
    private var speed = 0f
    private var phase = 0f
    private var sway = 0f
    private var clock = 0f
    private var blink = 0f
    private var tongue = 0f
    private var nextBlink = 2.5f
    private var gaze = 0f
    private var gazeTarget = 0f
    private var placed = false

    /** Called once for every foot that touches down, with its position. */
    var onFootfall: ((x: Float, y: Float, angle: Float) -> Unit)? = null

    val isMoving: Boolean get() = abs(speed) > length * 0.02f || feet.any { it.swinging }

    fun setTrack(path: Path) {
        measure.setPath(path, false)
        placed = false
    }

    val trackLength: Float get() = measure.length

    /** Puts the gecko at [distance] without walking there. */
    fun place(distance: Float) {
        head = distance
        speed = 0f
        sway = 0f
        layoutSpine()
        for (foot in feet) {
            homeOf(foot)
            foot.x = foot.home[0]
            foot.y = foot.home[1]
            foot.angle = foot.home[2]
            foot.t = 1f
        }
        placed = true
    }

    /** Turns the head, for example towards a finger. Range -1..1. */
    fun look(side: Float) {
        gazeTarget = side.coerceIn(-1f, 1f)
    }

    /** Geckos clean their eyes with the tongue. A small answer to a tap. */
    fun flick() {
        tongue = 1f
        blink = 1f
    }

    /**
     * Moves towards [target] for [dt] seconds. Returns true while a new frame
     * is needed.
     */
    fun advance(target: Float, dt: Float): Boolean {
        if (!placed) place(target)
        clock += dt
        val gap = target - head
        val top = length * 2.4f
        // Fast when far away, soft landing at the end.
        val wanted = (gap * 3.2f).coerceIn(-top * 0.8f, top)
        speed += (wanted - speed) * min(1f, dt * 9f)
        if (abs(gap) < length * 0.004f && abs(speed) < length * 0.03f) {
            head = target
            speed = 0f
        } else {
            head += speed * dt
        }
        phase += speed * dt / length * 2f * PI.toFloat() * 1.05f
        val swayTarget = min(1f, abs(speed) / (length * 0.9f))
        sway += (swayTarget - sway) * min(1f, dt * 6f)
        gaze += (gazeTarget - gaze) * min(1f, dt * 8f)
        blink = max(0f, blink - dt / 0.16f)
        tongue = max(0f, tongue - dt / 0.42f)
        nextBlink -= dt
        if (nextBlink <= 0f) {
            blink = 1f
            nextBlink = 2.2f + (sin(clock * 12.9f) + 1f) * 1.6f
        }
        layoutSpine()
        stepFeet(dt)
        return isMoving || blink > 0f || tongue > 0f || abs(gazeTarget - gaze) > 0.01f || sway > 0.01f
    }

    private fun sample(distance: Float) {
        val total = measure.length
        val inside = distance.coerceIn(0f, total)
        if (!measure.getPosTan(inside, pos, tan)) {
            pos[0] = 0f; pos[1] = 0f; tan[0] = 1f; tan[1] = 0f
        }
        // Beyond the ends the track continues straight, for the tail and nose.
        val over = distance - inside
        pos[0] += tan[0] * over
        pos[1] += tan[1] * over
    }

    private fun layoutSpine() {
        for (i in 0..SPINE) {
            val s = i / SPINE.toFloat()
            sample(head - s * length)
            val nx = -tan[1]
            val ny = tan[0]
            // The head stays calm, the tail swings most.
            val amplitude = length * (0.012f + 0.062f * s * s) * sway
            val rest = length * 0.030f * s * s * sin(clock * 0.9f) * (1f - sway)
            val offset = sin(phase - s * 2f * PI.toFloat() * 1.15f) * amplitude + rest
            val turn = if (s < 0.17f) gaze * (0.17f - s) * length * 0.55f else 0f
            sx[i] = pos[0] + nx * (offset + turn)
            sy[i] = pos[1] + ny * (offset + turn)
        }
        for (i in 0..SPINE) {
            val a = max(0, i - 1)
            val b = min(SPINE, i + 1)
            sa[i] = atan2(sy[a] - sy[b], sx[a] - sx[b])
        }
    }

    private fun spineX(s: Float) = lerpArray(sx, s)
    private fun spineY(s: Float) = lerpArray(sy, s)
    private fun spineAngle(s: Float) = sa[(s * SPINE).toInt().coerceIn(0, SPINE)]

    private fun lerpArray(a: FloatArray, s: Float): Float {
        val f = s.coerceIn(0f, 1f) * SPINE
        val i = f.toInt().coerceAtMost(SPINE - 1)
        return a[i] + (a[i + 1] - a[i]) * (f - i)
    }

    private fun homeOf(foot: Foot) {
        val s = if (foot.front) SHOULDER else HIP
        val angle = spineAngle(s)
        val forward = if (foot.front) 0.105f else -0.045f
        val lateral = 0.165f * foot.side
        val c = cos(angle)
        val n = sin(angle)
        foot.home[0] = spineX(s) + (c * forward - n * lateral) * length
        foot.home[1] = spineY(s) + (n * forward + c * lateral) * length
        val splay = if (foot.front) 0.55f else 1.75f
        foot.home[2] = angle + splay * foot.side
    }

    private fun stepFeet(dt: Float) {
        val lead = speed * 0.085f
        for (index in feet.indices) {
            val foot = feet[index]
            homeOf(foot)
            if (foot.swinging) {
                foot.t = min(1f, foot.t + dt / foot.duration)
                val e = foot.t * foot.t * (3f - 2f * foot.t)
                foot.x = foot.fromX + (foot.toX - foot.fromX) * e
                foot.y = foot.fromY + (foot.toY - foot.fromY) * e
                foot.angle = foot.fromAngle + shortest(foot.toAngle - foot.fromAngle) * e
                if (!foot.swinging) onFootfall?.invoke(foot.x, foot.y, foot.angle)
                continue
            }
            val away = hypot(foot.home[0] - foot.x, foot.home[1] - foot.y)
            val otherPair = if (index < 2) 2 else 0
            val otherBusy = feet[otherPair].swinging || feet[otherPair + 1].swinging
            val urgent = away > length * 0.17f
            val idleFix = abs(speed) < length * 0.05f && away > length * 0.03f
            if (away > length * 0.085f && (!otherBusy || urgent) || idleFix && !otherBusy) {
                val heading = spineAngle(if (foot.front) SHOULDER else HIP)
                foot.fromX = foot.x
                foot.fromY = foot.y
                foot.fromAngle = foot.angle
                foot.toX = foot.home[0] + cos(heading) * lead
                foot.toY = foot.home[1] + sin(heading) * lead
                foot.toAngle = foot.home[2]
                foot.duration = (length * 0.16f / max(abs(speed), length * 0.5f)).coerceIn(0.07f, 0.2f)
                foot.t = 0f
            }
        }
    }

    private fun shortest(a: Float): Float {
        var r = a
        while (r > PI) r -= (2 * PI).toFloat()
        while (r < -PI) r += (2 * PI).toFloat()
        return r
    }

    // ---------------------------------------------------------------- drawing

    private val skin = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Flat colours only: [body], [marks] on the back, [eye] and [pupil]. */
    fun draw(canvas: Canvas, body: Int, marks: Int, eye: Int, pupil: Int, tongueColor: Int) {
        for (foot in feet) drawLeg(canvas, foot, body)
        if (tongue > 0f) drawTongue(canvas, tongueColor)
        skin.color = body
        buildOutline()
        canvas.drawPath(outline, skin)
        drawMarks(canvas, marks)
        drawEyes(canvas, body, eye, pupil)
    }

    private fun buildOutline() {
        outline.rewind()
        val count = SPINE + 1
        // Down the left side, up the right side, through the midpoints.
        var px = 0f
        var py = 0f
        for (k in 0 until count * 2) {
            val left = k < count
            val i = if (left) k else count * 2 - 1 - k
            val s = i / SPINE.toFloat()
            val w = halfWidth(s) * length * if (left) 1f else -1f
            val x = sx[i] - sin(sa[i]) * w
            val y = sy[i] + cos(sa[i]) * w
            if (k == 0) outline.moveTo(x, y) else outline.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            px = x
            py = y
        }
        outline.close()
    }

    private fun drawMarks(canvas: Canvas, color: Int) {
        skin.color = color
        for ((s, lateral, r) in SPOTS) {
            val a = spineAngle(s)
            val l = lateral * length
            canvas.drawCircle(spineX(s) - sin(a) * l, spineY(s) + cos(a) * l, r * length, skin)
        }
        line.color = color
        for (s in BANDS) {
            val a = spineAngle(s)
            val w = halfWidth(s) * length * 0.62f
            line.strokeWidth = length * 0.015f
            canvas.drawLine(
                spineX(s) - sin(a) * w, spineY(s) + cos(a) * w,
                spineX(s) + sin(a) * w, spineY(s) - cos(a) * w, line
            )
        }
    }

    private fun drawEyes(canvas: Canvas, body: Int, eye: Int, pupil: Int) {
        val s = 0.082f
        val a = spineAngle(s)
        val open = 1f - sin(blink * PI.toFloat())
        for (side in intArrayOf(-1, 1)) {
            val l = 0.066f * length * side
            val x = spineX(s) - sin(a) * l
            val y = spineY(s) + cos(a) * l
            skin.color = body
            canvas.drawCircle(x, y, length * 0.031f, skin)
            if (open < 0.15f) continue
            skin.color = eye
            canvas.drawCircle(x, y, length * 0.022f * open, skin)
            line.color = pupil
            line.strokeWidth = length * 0.011f
            val h = length * 0.011f * open
            canvas.drawLine(x - cos(a) * h, y - sin(a) * h, x + cos(a) * h, y + sin(a) * h, line)
        }
    }

    private fun drawTongue(canvas: Canvas, color: Int) {
        val a = spineAngle(0f)
        val reach = sin(tongue * PI.toFloat()) * length * 0.085f
        line.color = color
        line.strokeWidth = length * 0.022f
        canvas.drawLine(sx[0], sy[0], sx[0] + cos(a) * reach, sy[0] + sin(a) * reach, line)
    }

    private fun drawLeg(canvas: Canvas, foot: Foot, body: Int) {
        val s = if (foot.front) SHOULDER else HIP
        val a = spineAngle(s)
        val base = 0.045f * foot.side * length
        val ax = spineX(s) - sin(a) * base
        val ay = spineY(s) + cos(a) * base
        // Two-bone IK. Elbows point back, knees point forward.
        val bone = length * 0.108f
        val dx = foot.x - ax
        val dy = foot.y - ay
        val d = hypot(dx, dy).coerceIn(length * 0.02f, bone * 1.98f)
        val along = d / 2f
        val rise = sqrt(max(0f, bone * bone - along * along))
        val dirX = dx / max(d, 0.001f)
        val dirY = dy / max(d, 0.001f)
        val bend = (if (foot.front) 1f else -1f) * foot.side
        val ex = ax + dirX * along - dirY * rise * bend
        val ey = ay + dirY * along + dirX * rise * bend
        line.color = body
        line.strokeWidth = length * 0.046f
        limb.rewind()
        limb.moveTo(ax, ay)
        limb.quadTo(ex, ey, foot.x, foot.y)
        canvas.drawPath(limb, line)
        drawFoot(canvas, foot.x, foot.y, foot.angle, body, if (foot.swinging) 0.78f else 1f)
    }

    /** A foot with five toes and round pads. Also used for footprints. */
    fun drawFoot(canvas: Canvas, x: Float, y: Float, angle: Float, color: Int, scale: Float = 1f) {
        line.color = color
        line.strokeWidth = length * 0.016f * scale
        skin.color = color
        val reach = length * 0.056f * scale
        val pad = length * 0.0165f * scale
        for (i in -2..2) {
            val t = angle + i * 0.56f
            val r = if (i == 0) reach * 1.08f else reach
            val tx = x + cos(t) * r
            val ty = y + sin(t) * r
            canvas.drawLine(x, y, tx, ty, line)
            canvas.drawCircle(tx, ty, pad, skin)
        }
    }

    private companion object {
        const val SPINE = 40
        const val SHOULDER = 0.225f
        const val HIP = 0.455f

        // Position on the spine to half width. Big head, thin neck, fat tail.
        val PROFILE = arrayOf(
            0f to 0.012f, 0.02f to 0.034f, 0.055f to 0.058f, 0.10f to 0.071f, 0.135f to 0.064f,
            0.17f to 0.046f, 0.20f to 0.045f, 0.27f to 0.060f, 0.34f to 0.068f, 0.41f to 0.062f,
            0.47f to 0.047f, 0.51f to 0.033f, 0.55f to 0.036f, 0.62f to 0.041f, 0.70f to 0.036f,
            0.82f to 0.022f, 0.93f to 0.010f, 1f to 0.003f
        )
        val SPOTS = listOf(
            Triple(0.255f, 0.022f, 0.0135f), Triple(0.285f, -0.026f, 0.0165f),
            Triple(0.325f, 0.029f, 0.0190f), Triple(0.355f, -0.022f, 0.0150f),
            Triple(0.395f, 0.021f, 0.0165f), Triple(0.425f, -0.021f, 0.0125f),
            Triple(0.145f, 0.018f, 0.0090f), Triple(0.145f, -0.018f, 0.0090f)
        )
        val BANDS = floatArrayOf(0.575f, 0.625f, 0.675f, 0.73f, 0.785f, 0.84f)

        fun halfWidth(s: Float): Float {
            for (i in 1 until PROFILE.size) {
                val (s1, w1) = PROFILE[i]
                if (s <= s1) {
                    val (s0, w0) = PROFILE[i - 1]
                    val f = (s - s0) / (s1 - s0)
                    val e = f * f * (3f - 2f * f)
                    return w0 + (w1 - w0) * e
                }
            }
            return PROFILE.last().second
        }
    }
}

package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.R as M
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.CategoryTally
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory

/**
 * The transfer as a map: source on top, one station per data category, target
 * at the bottom, and the gecko walking between them.
 *
 * Nothing here is invented. A station changes only when the engine reports a
 * new state, the number under it is the engine's counter, and the gecko waits
 * in front of the station that is being copied.
 */
class TransferMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Mode { RUNNING, ARRIVED, RETURNED }

    private inner class Station(var tally: CategoryTally) {
        val look = CategoryLook.of(tally.category)
        val icon: Drawable? = ContextCompat.getDrawable(context, look.icon)?.mutate()
        val label: String = context.getString(look.label)
        var x = 0f
        var y = 0f
        var distance = 0f
        var morph = if (settled(tally.state)) 1f else 0f
        var pop = 1f
        var count = tally.moved.coerceAtLeast(0).toFloat()
        val morphSpring = Motion.springValue(context, morph) { morph = it; invalidate() }
        val popSpring = Motion.springValue(context, 1f, Motion.Spatial.FAST) { pop = it; invalidate() }
        val countSpring = Motion.springValue(context, count, Motion.Spatial.SLOW, 0.01f) { count = it; invalidate() }
    }

    private val actor = GeckoActor(this, 104f)
    private val route = Path()
    private val shapePath = Path()
    private val scratch = Matrix()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val name = textPaint(17f, medium = true)
    private val meta = textPaint(15f, medium = false).apply { fontFeatureSettings = "tnum" }

    private var stations: List<Station> = emptyList()
    private var sourceIcon: Drawable? = null
    private var targetIcon: Drawable? = null
    private var sourceShader: BitmapShader? = null
    private var targetShader: BitmapShader? = null
    private var mode = Mode.RUNNING
    private var landed = false
    private var arrival = 0f
    private val arrivalSpring = Motion.springValue(context, 0f) { arrival = it; invalidate() }
    private var camera = 0f
    private var contentHeight = 0f
    private var sourceDistance = 0f
    private var targetDistance = 0f
    private var spin = 0f
    private var lastSpin = 0L

    /** Called once when the gecko reaches the target. */
    var onArrived: (() -> Unit)? = null

    // Space that other views cover while work runs.
    private var padTop = 0f
    private var padBottom = 0f

    // The part that stays free next to the result panel. Empty = no panel.
    private var freeTop = 0f
    private var freeBottom = 0f

    /** Keeps the map clear of the header and the button that float above it. */
    fun setInsets(top: Float, bottom: Float) {
        if (padTop == top && padBottom == bottom) return
        padTop = top
        padBottom = bottom
        layoutMap()
    }

    /** Centres the end of the route in the strip that a panel leaves free. */
    fun setFreeArea(top: Float, bottom: Float, animate: Boolean) {
        freeTop = top
        freeBottom = bottom
        if (!animate) camera = cameraGoal()
        invalidate()
    }

    private val nodeRadius get() = dp(26f)
    private val endRadius get() = dp(36f)
    private val rowHeight get() = maxOf(dp(92f), name.textSize + meta.textSize + dp(48f))
    private val tightRow get() = maxOf(dp(76f), name.textSize + meta.textSize + dp(38f))

    fun setEnds(source: Drawable?, target: Drawable?) {
        if (sourceIcon === source && targetIcon === target) return
        sourceIcon = source
        targetIcon = target
        sourceShader = null
        targetShader = null
        invalidate()
    }

    fun render(tallies: List<CategoryTally>, next: Mode, animate: Boolean = true) {
        val sameStations = tallies.map { it.category } == stations.map { it.tally.category }
        if (!sameStations) {
            stations = tallies.map { Station(it) }
            actor.clearTrail()
            layoutMap()
        } else {
            tallies.forEachIndexed { i, tally -> update(stations[i], tally, animate) }
        }
        if (next != Mode.ARRIVED) {
            landed = false
            arrivalSpring.snap(0f)
        }
        mode = next
        actor.stepHaptics = next == Mode.RUNNING && animate
        actor.walkTo(goal(), animate && sameStations)
        invalidate()
    }

    private fun update(station: Station, tally: CategoryTally, animate: Boolean) {
        val before = station.tally
        station.tally = tally
        if (tally.moved >= 0) {
            if (animate) station.countSpring.to(tally.moved.toFloat())
            else station.countSpring.snap(tally.moved.toFloat())
        }
        if (before.state == tally.state) return
        val done = settled(tally.state)
        if (animate) station.morphSpring.to(if (done) 1f else 0f)
        else station.morphSpring.snap(if (done) 1f else 0f)
        if (animate && (done || tally.state == StepState.ACTIVE)) {
            station.popSpring.snap(if (done) 0.72f else 0.86f)
            station.popSpring.to(1f)
        }
        if (animate && done && isShown) Haptics.play(this, Haptics.Event.ARRIVE)
    }

    private fun settled(state: StepState) =
        state == StepState.DONE || state == StepState.PARTIAL || state == StepState.FAILED

    /** Where the gecko should be, derived from real station states. */
    private fun goal(): Float {
        if (mode == Mode.ARRIVED) return targetDistance
        if (mode == Mode.RETURNED) return sourceDistance
        val open = stations.indexOfFirst { it.tally.state == StepState.ACTIVE || it.tally.state == StepState.PENDING }
        if (open < 0) {
            val last = stations.lastOrNull()?.distance ?: sourceDistance
            return last + (targetDistance - last) * 0.45f
        }
        val from = if (open == 0) sourceDistance else stations[open - 1].distance
        val share = if (stations[open].tally.state == StepState.ACTIVE) 0.60f else 0.34f
        return from + (stations[open].distance - from) * share
    }

    // ---------------------------------------------------------------- layout

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutMap()

    private fun layoutMap() {
        if (width == 0 || height == 0) return
        val rows = stations.size + 2
        val margin = maxOf(endRadius + dp(20f), width * 0.18f)
        val left = margin
        val right = width - margin
        val area = height - padTop - padBottom
        // Fill a tall screen, move closer on a short one, and scroll only when
        // the stations would touch. Few stations stay close together.
        val rest = endRadius * 2 + dp(48f)
        val fit = (area - rest) / (rows - 1)
        val row = if (fit < tightRow) rowHeight else minOf(fit, rowHeight * 1.7f)
        contentHeight = (rows - 1) * row + rest
        val top = padTop + endRadius + dp(24f) + ((area - contentHeight) / 2f).coerceAtLeast(0f)
        val xs = FloatArray(rows) { if (it % 2 == 0) left else right }
        val ys = FloatArray(rows) { top + it * row }
        route.rewind()
        route.moveTo(xs[0], ys[0])
        for (i in 1 until rows) {
            val dy = ys[i] - ys[i - 1]
            route.cubicTo(xs[i - 1], ys[i - 1] + dy * 0.66f, xs[i], ys[i] - dy * 0.66f, xs[i], ys[i])
        }
        // Distances of the nodes: measure the prefix path up to each node.
        val prefix = Path()
        prefix.moveTo(xs[0], ys[0])
        val measure = PathMeasure()
        for (i in 1 until rows) {
            val dy = ys[i] - ys[i - 1]
            prefix.cubicTo(xs[i - 1], ys[i - 1] + dy * 0.66f, xs[i], ys[i] - dy * 0.66f, xs[i], ys[i])
            measure.setPath(prefix, false)
            if (i <= stations.size) {
                stations[i - 1].x = xs[i]
                stations[i - 1].y = ys[i]
                stations[i - 1].distance = measure.length
            } else {
                targetDistance = measure.length + dp(6f)
                targetX = xs[i]
                targetY = ys[i]
            }
        }
        sourceX = xs[0]
        sourceY = ys[0]
        sourceDistance = dp(30f)
        actor.setPath(route)
        actor.walkTo(goal(), animate = false)
        camera = cameraGoal()
        invalidate()
    }

    private var sourceX = 0f
    private var sourceY = 0f
    private var targetX = 0f
    private var targetY = 0f

    private fun cameraGoal(): Float {
        if (freeBottom > freeTop && mode != Mode.RUNNING) {
            return (if (mode == Mode.ARRIVED) targetY else sourceY) - (freeTop + freeBottom) / 2f
        }
        val area = height - padTop - padBottom
        val overflow = contentHeight - area
        if (overflow <= 0f) return 0f
        val y = actor.trackLength.takeIf { it > 0 }?.let { actor.head / it * contentHeight } ?: 0f
        return (y - area * 0.45f).coerceIn(0f, overflow)
    }

    // --------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        val goal = cameraGoal()
        val gap = goal - camera
        if (kotlin.math.abs(gap) > 0.5f && Motion.enabled(context)) {
            camera += gap * 0.08f
            postInvalidateOnAnimation()
        } else {
            camera = goal
        }
        canvas.save()
        canvas.translate(0f, -camera)
        actor.drawRoute(canvas)
        drawEnd(canvas, sourceX, sourceY, KitShape.COOKIE_4, KitShape.COOKIE_4, 0f, source = true)
        drawEnd(canvas, targetX, targetY, KitShape.COOKIE_4, KitShape.SOFT_BURST, arrival, source = false)
        var active = false
        for (station in stations) {
            drawStation(canvas, station)
            active = active || station.tally.state == StepState.ACTIVE
        }
        actor.drawGecko(canvas)
        canvas.restore()
        checkArrival()
        if (active && mode == Mode.RUNNING && Motion.enabled(context)) {
            val now = SystemClock.uptimeMillis()
            if (lastSpin != 0L) spin = (spin + (now - lastSpin).coerceAtMost(48) * 0.045f) % 360f
            lastSpin = now
            postInvalidateOnAnimation()
        } else {
            lastSpin = 0L
        }
    }

    private fun checkArrival() {
        if (mode != Mode.ARRIVED || landed) return
        if (kotlin.math.abs(actor.head - targetDistance) > dp(3f)) return
        landed = true
        arrivalSpring.to(1f)
        post { onArrived?.invoke() }
    }

    private fun drawEnd(
        canvas: Canvas, x: Float, y: Float, a: KitShape, b: KitShape, t: Float, source: Boolean
    ) {
        val size = (endRadius * 2 * (1f + 0.22f * t)).toInt()
        val base = (endRadius * 2).toInt()
        val existing = if (source) sourceShader else targetShader
        val shader = existing ?: BitmapShader(
            BrowserIcons.render(context, if (source) sourceIcon else targetIcon, base),
            Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
        ).also { if (source) sourceShader = it else targetShader = it }
        KitShape.morph(a, b).writeTo(shapePath, t, x, y, size.toFloat(), scratch = scratch)
        fill.color = attrColor(M.attr.colorSurfaceContainerHighest)
        canvas.drawPath(shapePath, fill)
        val scale = size / base.toFloat()
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(x - size / 2f, y - size / 2f)
        shader.setLocalMatrix(m)
        iconPaint.shader = shader
        canvas.drawPath(shapePath, iconPaint)
    }

    private fun drawStation(canvas: Canvas, s: Station) {
        val state = s.tally.state
        val failed = state == StepState.FAILED
        val tone = if (failed) Tone.DANGER else s.look.tone
        val lit = if (state == StepState.ACTIVE) 1f else s.morph.coerceIn(0f, 1f)
        val container = mix(attrColor(M.attr.colorSurfaceContainerHighest), tone.container(context), lit)
        val ink = mix(attrColor(M.attr.colorOnSurfaceVariant), tone.onContainer(context), lit)
        val shape = if (failed) KitShape.SOFT_BOOM else s.look.shape
        val size = nodeRadius * 2 * s.pop * if (state == StepState.ACTIVE) 1.12f else 1f
        val morph = if (state == StepState.ACTIVE) 1f else s.morph
        KitShape.morph(KitShape.CIRCLE, shape).writeTo(
            shapePath, morph, s.x, s.y, size,
            rotation = if (state == StepState.ACTIVE) spin else 0f, scratch = scratch
        )
        // A ring of surface colour lifts the station off the route line.
        fill.color = attrColor(M.attr.colorSurface)
        canvas.drawCircle(s.x, s.y, size / 2f + dp(5f), fill)
        fill.color = container
        canvas.drawPath(shapePath, fill)
        s.icon?.let {
            val half = dp(12)
            it.setBounds((s.x - half).toInt(), (s.y - half).toInt(), (s.x + half).toInt(), (s.y + half).toInt())
            it.setTint(ink)
            it.draw(canvas)
        }
        drawLabel(canvas, s)
    }

    private fun drawLabel(canvas: Canvas, s: Station) {
        val onRight = s.x < width / 2f
        val gap = nodeRadius + dp(18f)
        val start = if (onRight) s.x + gap else dp(16f)
        val end = if (onRight) width - dp(16f) else s.x - gap
        val room = end - start
        if (room <= 0) return
        val bright = s.tally.state != StepState.PENDING && s.tally.state != StepState.SKIPPED
        name.color = attrColor(if (bright) M.attr.colorOnSurface else M.attr.colorOnSurfaceVariant)
        meta.color = if (s.tally.state == StepState.FAILED) attrColor(androidx.appcompat.R.attr.colorError)
        else attrColor(M.attr.colorOnSurfaceVariant)
        val align = if (onRight) Paint.Align.LEFT else Paint.Align.RIGHT
        name.textAlign = align
        meta.textAlign = align
        val x = if (onRight) start else end
        val second = status(s)
        val block = if (second.isEmpty()) name.textSize else name.textSize + dp(4f) + meta.textSize
        val top = s.y - block / 2f + name.textSize * 0.82f
        canvas.drawText(TextUtils.ellipsize(s.label, name, room, TextUtils.TruncateAt.END).toString(), x, top, name)
        if (second.isNotEmpty()) {
            canvas.drawText(
                TextUtils.ellipsize(second, meta, room, TextUtils.TruncateAt.END).toString(),
                x, top + dp(5f) + meta.textSize, meta
            )
        }
    }

    private fun status(s: Station): String {
        val number = if (s.tally.hasCount) context.formatCount(s.count.toLong()) else ""
        return when (s.tally.state) {
            StepState.PENDING -> ""
            StepState.ACTIVE -> number.ifEmpty { context.getString(R.string.step_active) }
            StepState.DONE -> number.ifEmpty { context.getString(R.string.step_done) }
            StepState.PARTIAL -> when {
                s.tally.skipped > 0 && number.isNotEmpty() -> context.getString(
                    R.string.step_count_skipped, number, context.formatCount(s.tally.skipped)
                )
                number.isNotEmpty() -> number
                else -> context.getString(R.string.step_partial)
            }
            StepState.FAILED -> context.getString(R.string.step_failed)
            StepState.SKIPPED -> context.getString(R.string.step_skipped)
        }
    }

    /** One sentence for TalkBack, updated by the owner of the view. */
    fun describe(): String = stations.joinToString(". ") {
        val text = status(it)
        if (text.isEmpty()) it.label + ", " + context.getString(R.string.step_waiting) else it.label + ", " + text
    }

    fun stationOf(category: TransferCategory): Int = stations.indexOfFirst { it.tally.category == category }

    private fun textPaint(sp: Float, medium: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        actor.attach()
    }

    override fun onDetachedFromWindow() {
        actor.detach()
        super.onDetachedFromWindow()
    }
}

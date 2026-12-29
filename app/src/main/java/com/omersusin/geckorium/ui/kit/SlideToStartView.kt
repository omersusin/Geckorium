package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.R as M
import com.omersusin.geckorium.R

/**
 * A deliberate drag instead of a tap, for people who switched it on in
 * Settings. TalkBack, keyboard and switch users get a normal button: a click
 * runs the same action.
 */
class SlideToStartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Runs once when the knob reached the end. */
    var onStart: (() -> Unit)? = null

    var label: String = context.getString(R.string.transfer_slide)
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics)
        typeface = ResourcesCompat.getFont(context, R.font.instrument_sans_semibold)
        textAlign = Paint.Align.CENTER
    }
    private val arrow = ContextCompat.getDrawable(context, R.drawable.sym_arrow_forward)?.mutate()
    private val done = ContextCompat.getDrawable(context, R.drawable.sym_check)?.mutate()
    private var slide = 0f
    private var grab = 0f
    private var dragging = false
    private var armed = false
    private var finished = false
    private val spring = Motion.springValue(context, 0f) {
        slide = it
        invalidate()
    }

    init {
        isClickable = true
        isFocusable = true
        contentDescription = label
        minimumHeight = dp(56)
    }

    fun reset() {
        finished = false
        armed = false
        spring.snap(0f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec), resolveSize(dp(56), heightMeasureSpec)
    )

    private val pad get() = dp(4f)
    private val knobSize get() = height - pad * 2
    private val room get() = (width - pad * 2 - knobSize).coerceAtLeast(1f)
    private val rtl get() = layoutDirection == LAYOUT_DIRECTION_RTL

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || finished) return false
        val x = if (rtl) width - event.x else event.x
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val left = pad + slide * room
                // Only the knob can be dragged, so a scroll never starts work.
                if (x < left - dp(12) || x > left + knobSize + dp(12)) return false
                dragging = true
                grab = x - left
                parent?.requestDisallowInterceptTouchEvent(true)
                Haptics.play(this, Haptics.Event.SELECT)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                spring.snap(((x - grab - pad) / room).coerceIn(0f, 1f))
                val now = slide > ARM
                if (now != armed) {
                    armed = now
                    Haptics.play(this, if (now) Haptics.Event.THRESHOLD else Haptics.Event.SELECT)
                }
            }
            MotionEvent.ACTION_UP -> if (dragging) {
                dragging = false
                if (armed) finish() else spring.to(0f)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                armed = false
                spring.to(0f)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (isEnabled && !finished) finish()
        return true
    }

    private fun finish() {
        finished = true
        spring.to(1f)
        Haptics.play(this, Haptics.Event.CONFIRM)
        postDelayed({ onStart?.invoke() }, if (Motion.enabled(context)) 180L else 0L)
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val base = attrColor(M.attr.colorSurfaceContainerHigh)
        val strong = attrColor(M.attr.colorOnSurface)
        val r = dp(12f)
        track.color = base
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, r, r, track)
        val left = pad + slide * room
        val cx = if (rtl) width - (left + knobSize / 2f) else left + knobSize / 2f
        // The way that is already done fills with the strong colour.
        if (isEnabled && slide > 0.01f) {
            track.color = mix(base, strong, slide)
            val l = if (rtl) cx - knobSize / 2f - pad else 0f
            val end = if (rtl) width.toFloat() else cx + knobSize / 2f + pad
            canvas.drawRoundRect(l, 0f, end, h, r, r, track)
        }
        text.color = attrColor(if (isEnabled) M.attr.colorOnSurface else M.attr.colorOnSurfaceVariant)
        text.alpha = ((1f - slide * 1.8f).coerceIn(0f, 1f) * if (isEnabled) 255 else 150).toInt()
        val space = width - knobSize - pad * 2 - dp(32f)
        val shown = TextUtils.ellipsize(label, text, space, TextUtils.TruncateAt.END).toString()
        val middle = if (rtl) (width - knobSize - pad) / 2f else (width + knobSize + pad) / 2f
        canvas.drawText(shown, middle, h / 2f - (text.ascent() + text.descent()) / 2f, text)
        knob.color = if (isEnabled) strong else attrColor(M.attr.colorSurface)
        val half = knobSize / 2f
        canvas.drawRoundRect(cx - half, pad, cx + half, h - pad, r - dp(3f), r - dp(3f), knob)
        val icon = (if (finished) done else arrow) ?: return
        val size = dp(12)
        icon.setTint(attrColor(if (isEnabled) M.attr.colorSurface else M.attr.colorOnSurfaceVariant))
        icon.setBounds((cx - size).toInt(), height / 2 - size, (cx + size).toInt(), height / 2 + size)
        icon.draw(canvas)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    private companion object {
        /** Share of the way after which letting go starts the action. */
        const val ARM = 0.86f
    }
}

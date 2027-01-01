package com.omersusin.geckorium.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import com.omersusin.geckorium.R

/**
 * One line icon in the colour of its [tone]. No circle and no plate behind it.
 *
 * Decorative by default: put the meaning in the text next to it.
 */
class SymbolView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var icon: Drawable? = null
    private var iconRes = 0
    private var symbolSize = dp(24)
    private var fade: ValueAnimator? = null
    @ColorInt private var ink = 0

    var tone = Tone.NEUTRAL
        private set

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        context.withStyledAttributes(attrs, R.styleable.SymbolView) {
            tone = Tone.of(getInt(R.styleable.SymbolView_tone, 0))
            symbolSize = getDimensionPixelSize(R.styleable.SymbolView_symbolSize, symbolSize)
            iconRes = getResourceId(R.styleable.SymbolView_symbol, 0)
        }
        icon = load(iconRes)
        ink = tone.color(this)
    }

    /** [animate] fades the new icon in; the colour changes at the same time. */
    fun set(@DrawableRes res: Int, tone: Tone = Tone.NEUTRAL, animate: Boolean = false) {
        if (res == iconRes && tone == this.tone) return
        val changed = res != iconRes
        val before = ink
        iconRes = res
        this.tone = tone
        if (changed) icon = load(res)
        fade?.cancel()
        val to = tone.color(this)
        if (!animate || !isShown || !Motion.enabled(context)) {
            ink = to
            alpha = 1f
            return invalidate()
        }
        fade = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.FADE
            addUpdateListener {
                ink = mix(before, to, it.animatedFraction)
                if (changed) alpha = it.animatedFraction
                invalidate()
            }
            start()
        }
    }

    private fun load(@DrawableRes res: Int): Drawable? =
        if (res == 0) null else ContextCompat.getDrawable(context, res)?.mutate()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(symbolSize, widthMeasureSpec), resolveSize(symbolSize, heightMeasureSpec))

    override fun onDraw(canvas: Canvas) {
        val d = icon ?: return
        val size = minOf(symbolSize, width, height)
        val left = (width - size) / 2
        val top = (height - size) / 2
        d.setBounds(left, top, left + size, top + size)
        d.setTint(ink)
        d.draw(canvas)
    }
}

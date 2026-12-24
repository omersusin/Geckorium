package com.omersusin.geckorium.ui.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import com.omersusin.geckorium.R

/**
 * An icon that sits in a mineral shape. The shape morphs with a spring when
 * [shape] changes, and the fill crossfades when [tone] changes.
 *
 * Decorative by default: put the meaning in the text next to it.
 */
class ShapeIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private var icon: Drawable? = null
    private var iconSize = 0
    private var from = KitShape.CIRCLE
    private var progress = 1f
    private var colorProgress = 1f
    @ColorInt private var oldFill = 0
    @ColorInt private var newFill = 0
    @ColorInt private var oldInk = 0
    @ColorInt private var newInk = 0

    var shape = KitShape.CIRCLE
        private set
    var tone = Tone.NEUTRAL
        private set

    private val morphSpring by lazy(LazyThreadSafetyMode.NONE) {
        Motion.springValue(context, 0f) {
            progress = it
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        iconSize = dp(24)
        context.withStyledAttributes(attrs, R.styleable.ShapeIconView) {
            tone = Tone.of(getInt(R.styleable.ShapeIconView_tone, Tone.NEUTRAL.ordinal))
            shape = KitShape.of(getInt(R.styleable.ShapeIconView_kitShape, 0))
            iconSize = getDimensionPixelSize(R.styleable.ShapeIconView_shapeIconSize, iconSize)
            val res = getResourceId(R.styleable.ShapeIconView_shapeIcon, 0)
            if (res != 0) icon = load(res)
        }
        from = shape
        newFill = tone.container(context)
        newInk = tone.onContainer(context)
        oldFill = newFill
        oldInk = newInk
    }

    fun set(look: CategoryLook, animate: Boolean = false) = set(look.icon, look.shape, look.tone, animate)

    fun set(
        @DrawableRes iconRes: Int,
        shape: KitShape = this.shape,
        tone: Tone = this.tone,
        animate: Boolean = false
    ) {
        icon = load(iconRes)
        colors(tone.container(context), tone.onContainer(context), animate)
        this.tone = tone
        morphTo(shape, animate)
    }

    /** Custom colours, for example theme attributes instead of a tone. */
    fun colors(@ColorInt container: Int, @ColorInt ink: Int, animate: Boolean = false) {
        oldFill = mix(oldFill, newFill, colorProgress)
        oldInk = mix(oldInk, newInk, colorProgress)
        newFill = container
        newInk = ink
        colorProgress = if (animate && Motion.enabled(context)) 0f else 1f
        if (colorProgress == 0f) {
            animate().cancel()
            android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = Motion.FADE
                addUpdateListener {
                    colorProgress = it.animatedFraction
                    invalidate()
                }
            }.start()
        }
        invalidate()
    }

    fun morphTo(next: KitShape, animate: Boolean = true) {
        if (next == shape) {
            invalidate()
            return
        }
        from = shape
        shape = next
        if (animate) {
            morphSpring.snap(0f)
            morphSpring.to(1f)
        } else {
            morphSpring.snap(1f)
        }
    }

    private fun load(@DrawableRes res: Int): Drawable? =
        if (res == 0) null else ContextCompat.getDrawable(context, res)?.mutate()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wanted = dp(40)
        setMeasuredDimension(resolveSize(wanted, widthMeasureSpec), resolveSize(wanted, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        fill.color = mix(oldFill, newFill, colorProgress)
        KitShape.morph(from, shape).writeTo(path, progress, width / 2f, height / 2f, size, scratch = matrix)
        canvas.drawPath(path, fill)
        val d = icon ?: return
        val half = minOf(iconSize, (size * 0.62f).toInt()) / 2
        d.setBounds(width / 2 - half, height / 2 - half, width / 2 + half, height / 2 + half)
        d.setTint(mix(oldInk, newInk, colorProgress))
        d.draw(canvas)
    }
}

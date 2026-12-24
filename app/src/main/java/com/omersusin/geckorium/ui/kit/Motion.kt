package com.omersusin.geckorium.ui.kit

import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.view.animation.PathInterpolator
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.omersusin.geckorium.R
import com.omersusin.geckorium.graph

/**
 * Motion tokens. Position, size and shape use *spatial* springs and may
 * overshoot. Colour and alpha use *effects* values and never overshoot.
 *
 * Every helper checks [enabled]. With reduced motion the end state is applied
 * at once, so callers never need their own `if`.
 */
object Motion {

    /** A Material 3 Expressive spring: damping ratio + stiffness. */
    enum class Spatial(val damping: Float, val stiffness: Float) {
        /** Small parts: switches, chips, icons, press feedback. */
        FAST(0.6f, 800f),

        /** Most things that move. */
        DEFAULT(0.8f, 380f),

        /** Things that cross the whole screen. */
        SLOW(0.8f, 200f)
    }

    const val FADE_FAST = 90L
    const val FADE = 150L
    const val ENTER = 320L
    const val EXIT = 160L
    /** Delay between two neighbours in a group entrance. Never more than 6 items. */
    const val STAGGER = 34L

    val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
    val DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    val ACCELERATE = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)

    /** False when the system or the user asked for less motion. */
    fun enabled(context: Context): Boolean =
        ValueAnimator.areAnimatorsEnabled() && !context.graph.feel.reduceMotion

    fun spring(
        view: View,
        property: DynamicAnimation.ViewProperty,
        to: Float,
        speed: Spatial = Spatial.DEFAULT,
        onEnd: (() -> Unit)? = null
    ) {
        if (!enabled(view.context)) {
            property.setValue(view, to)
            onEnd?.invoke()
            return
        }
        @Suppress("UNCHECKED_CAST")
        val running = view.getTag(R.id.tag_springs) as? HashMap<Any, SpringAnimation>
            ?: HashMap<Any, SpringAnimation>().also { view.setTag(R.id.tag_springs, it) }
        val animation = running.getOrPut(property) { SpringAnimation(view, property) }
        animation.spring = (animation.spring ?: SpringForce()).apply {
            dampingRatio = speed.damping
            stiffness = speed.stiffness
        }
        if (onEnd != null) {
            animation.addEndListener(object : DynamicAnimation.OnAnimationEndListener {
                override fun onAnimationEnd(a: DynamicAnimation<*>, canceled: Boolean, v: Float, vel: Float) {
                    a.removeEndListener(this)
                    if (!canceled) onEnd()
                }
            })
        }
        animation.animateToFinalPosition(to)
    }

    /** Spring for a plain float. [set] is called on every frame. */
    fun springValue(
        context: Context,
        from: Float,
        speed: Spatial = Spatial.DEFAULT,
        visibleChange: Float = 0.002f,
        set: (Float) -> Unit
    ): SpringValue = SpringValue(context, from, speed, visibleChange, set)

    /** Content entrance: a short rise with a fade. Use once per screen. */
    fun enter(views: List<View>, riseDp: Float = 20f) {
        views.filter { it.visibility == View.VISIBLE }.take(6).forEachIndexed { index, view ->
            if (!enabled(view.context)) {
                view.alpha = 1f
                view.translationY = 0f
                return@forEachIndexed
            }
            view.alpha = 0f
            view.translationY = riseDp * view.resources.displayMetrics.density
            view.animate().alpha(1f).translationY(0f)
                .setStartDelay(index * STAGGER).setDuration(ENTER).setInterpolator(DECELERATE)
                .withLayer().start()
        }
    }

    /** Swaps two states of one view: fade out, [change], fade in. */
    fun swap(view: View, change: () -> Unit) {
        if (!enabled(view.context) || !view.isShown) {
            view.animate().cancel()
            view.alpha = 1f
            change()
            return
        }
        view.animate().cancel()
        view.animate().alpha(0f).setStartDelay(0).setDuration(FADE_FAST).withEndAction {
            change()
            view.animate().alpha(1f).setDuration(FADE).start()
        }.start()
    }

    /** Crossfades visibility without moving layout twice. */
    fun show(view: View, visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (view.visibility == target) return
        if (!visible || !enabled(view.context)) {
            view.animate().cancel()
            view.alpha = 1f
            view.visibility = target
            return
        }
        view.alpha = 0f
        view.visibility = target
        view.animate().alpha(1f).setStartDelay(0).setDuration(FADE).start()
    }
}

/** A float that chases its target with a spring. */
class SpringValue internal constructor(
    private val context: Context,
    from: Float,
    private val speed: Motion.Spatial,
    private val visibleChange: Float,
    private val set: (Float) -> Unit
) {
    var value = from
        private set

    // Springs are tuned for pixels. Small ranges are scaled up so that the
    // default threshold does not end them early.
    private val property = object : FloatPropertyCompat<SpringValue>("value") {
        override fun getValue(target: SpringValue) = target.value * SCALE
        override fun setValue(target: SpringValue, v: Float) {
            target.value = v / SCALE
            set(target.value)
        }
    }

    private val animation = SpringAnimation(this, property).apply {
        spring = SpringForce().setDampingRatio(speed.damping).setStiffness(speed.stiffness)
        minimumVisibleChange = (visibleChange * SCALE).coerceAtLeast(0.01f)
    }

    fun to(target: Float) {
        if (!Motion.enabled(context)) return snap(target)
        if (!animation.isRunning && value == target) return
        animation.animateToFinalPosition(target * SCALE)
    }

    fun snap(target: Float) {
        animation.cancel()
        value = target
        set(target)
    }

    private companion object {
        const val SCALE = 100f
    }
}

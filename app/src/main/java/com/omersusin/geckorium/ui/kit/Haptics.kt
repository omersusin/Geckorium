package com.omersusin.geckorium.ui.kit

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import com.omersusin.geckorium.graph

/**
 * Haptic vocabulary. Screens say what happened; this file decides how it feels.
 *
 * Only platform constants are used: they respect the system touch-feedback
 * switch, need no permission and are tuned by every phone maker for its motor.
 *
 * Levels (Settings → Feel): 0 off, 1 essential, 2 full.
 */
object Haptics {

    enum class Event(internal val level: Int) {
        /** A choice changed: tab, chip, list item, segment. */
        SELECT(2),

        /** A switch was turned on or off. */
        TOGGLE_ON(1),
        TOGGLE_OFF(1),

        /** An important action was accepted: Start, Restore, Delete. */
        CONFIRM(1),

        /** Something was refused or failed. */
        REJECT(1),

        /** A drag passed the point where letting go would act. */
        THRESHOLD(1),

        /** A category arrived during a transfer. */
        ARRIVE(1),

        /** One gecko footstep. Tiny and rate limited by the caller. */
        STEP(2),

        /** Long press opened something. */
        LONG_PRESS(1)
    }

    fun play(view: View, event: Event) {
        if (view.context.graph.feel.hapticLevel < event.level) return
        runCatching { view.performHapticFeedback(constant(event)) }
    }

    fun toggle(view: View, on: Boolean) = play(view, if (on) Event.TOGGLE_ON else Event.TOGGLE_OFF)

    /**
     * Toe pads sticking one after another: the signature of a finished
     * transfer. Four light ticks, then one clear confirmation.
     */
    fun landing(view: View) {
        if (!Motion.enabled(view.context)) return play(view, Event.CONFIRM)
        for (i in 0 until 4) view.postDelayed({ play(view, Event.STEP) }, i * 55L)
        view.postDelayed({ play(view, Event.CONFIRM) }, 270L)
    }

    private fun constant(event: Event): Int {
        val sdk = Build.VERSION.SDK_INT
        val u = sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val r = sdk >= Build.VERSION_CODES.R
        return when (event) {
            Event.SELECT -> if (u) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            Event.TOGGLE_ON -> if (u) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.VIRTUAL_KEY
            Event.TOGGLE_OFF -> if (u) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.CLOCK_TICK
            Event.CONFIRM -> if (r) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            Event.REJECT -> if (r) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            Event.THRESHOLD ->
                if (u) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CONTEXT_CLICK
            Event.ARRIVE -> if (u) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CONTEXT_CLICK
            Event.STEP ->
                if (u) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.TEXT_HANDLE_MOVE
            Event.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
        }
    }
}

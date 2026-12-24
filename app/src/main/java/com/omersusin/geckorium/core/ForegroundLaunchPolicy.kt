package com.omersusin.geckorium.core

/**
 * Pure foreground-session policy for SupportPromptStore's app_launch_count.
 *
 * A cold foreground start counts once. Quick app switches while moving between
 * browsers do not add a launch. Returning to the foreground after the app spent
 * at least [BACKGROUND_GAP_MS] in the background counts as a later launch.
 */
data class ForegroundLaunchState(
    val hasForeground: Boolean = false,
    val backgroundedAt: Long = 0L
)

object ForegroundLaunchPolicy {
    const val BACKGROUND_GAP_MS = 30L * 60L * 1000L

    fun onStart(state: ForegroundLaunchState, nowMillis: Long): Pair<ForegroundLaunchState, Boolean> {
        val returnedAfterGap = state.backgroundedAt > 0L &&
            nowMillis >= state.backgroundedAt &&
            nowMillis - state.backgroundedAt >= BACKGROUND_GAP_MS
        val shouldCount = !state.hasForeground || returnedAfterGap
        return ForegroundLaunchState(hasForeground = true, backgroundedAt = 0L) to shouldCount
    }

    fun onStop(state: ForegroundLaunchState, nowMillis: Long): ForegroundLaunchState =
        state.copy(backgroundedAt = nowMillis)
}

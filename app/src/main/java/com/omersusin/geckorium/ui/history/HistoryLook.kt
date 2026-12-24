package com.omersusin.geckorium.ui.history

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone

/** The face of a result. Shape and icon differ too, so colour never works alone. */
data class HistoryLook(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val shape: KitShape,
    val tone: Tone
) {
    companion object {
        fun of(status: HistoryStatus): HistoryLook = when (status) {
            HistoryStatus.COMPLETE ->
                HistoryLook(R.string.status_complete, R.drawable.sym_check, KitShape.SUNNY, Tone.MALACHITE)
            HistoryStatus.PARTIAL ->
                HistoryLook(R.string.status_partial, R.drawable.sym_info, KitShape.COOKIE_6, Tone.CITRINE)
            HistoryStatus.FAILED ->
                HistoryLook(R.string.status_failed, R.drawable.sym_close, KitShape.SOFT_BOOM, Tone.DANGER)
            HistoryStatus.CANCELLED ->
                HistoryLook(R.string.status_cancelled, R.drawable.sym_stop, KitShape.SQUARE, Tone.NEUTRAL)
            HistoryStatus.UNKNOWN ->
                HistoryLook(R.string.status_unknown, R.drawable.sym_help, KitShape.CIRCLE, Tone.NEUTRAL)
        }
    }
}

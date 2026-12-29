package com.omersusin.geckorium.ui.run

import android.view.ViewGroup
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryTally
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.GroupLayout
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.formatCount

/**
 * One row per kind of data. The same rows show what will move, how far the
 * engine is and what really arrived. History shows them too.
 */
object Ledger {

    /**
     * [inSource] is what the source had before the start, by category name.
     * Rows are made once and then updated, so their lines can move.
     */
    fun draw(group: GroupLayout, rows: List<HistoryTally>, inSource: Map<String, Long> = emptyMap(), animate: Boolean = false) {
        group.isVisible = rows.isNotEmpty()
        if (group.children.map { it.tag } != rows.map { it.category }) {
            group.removeAllViews()
            for (tally in rows) {
                val row = RowView(group.context)
                row.tag = tally.category
                group.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        group.children.zip(rows).forEach { (row, tally) -> draw(row as RowView, tally, inSource[tally.category] ?: -1, animate) }
    }

    private fun draw(row: RowView, tally: HistoryTally, had: Long, animate: Boolean) {
        val look = CategoryLook.of(tally.category)
        if (look == null) {
            row.isVisible = false
            return
        }
        val context = row.context
        val state = StepState.entries.firstOrNull { it.name == tally.state } ?: StepState.SKIPPED
        val before = row.getTag(R.id.tag_state)
        row.setTag(R.id.tag_state, state)
        row.title = context.getString(look.label)
        row.setIcon(look.icon, if (state == StepState.FAILED) Tone.DANGER else Tone.NEUTRAL)
        val source = if (had >= 0) look.count(context, had) else null
        when (state) {
            StepState.PENDING -> {
                row.text = source ?: context.getString(R.string.step_waiting)
                row.value = null
                row.track.show(0f, animate = animate)
            }
            StepState.ACTIVE -> {
                row.text = source ?: context.getString(R.string.step_active)
                row.value = null
                if (before != StepState.ACTIVE) row.track.showBusy()
            }
            StepState.DONE, StepState.PARTIAL -> {
                val moved = tally.moved
                val left = tally.skipped.coerceAtLeast(0)
                row.value = if (moved >= 0) context.formatCount(moved) else context.getString(R.string.step_done)
                row.text = if (left > 0) context.getString(R.string.step_left, context.formatCount(left))
                else if (tally.there > 0) context.resources.getQuantityString(
                    R.plurals.step_there, tally.there.coerceAtMost(1000).toInt(), context.formatCount(tally.there)
                )
                else source
                row.track.show(if (moved < 0) 1f else share(moved + tally.there.coerceAtLeast(0), left), animate = animate)
            }
            StepState.FAILED -> {
                row.text = context.getString(R.string.step_failed)
                row.value = null
                row.track.show(1f, Tone.DANGER, animate)
            }
            StepState.SKIPPED -> {
                // The engine skips extensions only when the store has to deliver them.
                val fromStore = tally.category == TransferCategory.EXTENSIONS.name
                row.text = context.getString(if (fromStore) R.string.ext_store else R.string.step_skipped)
                row.value = null
                row.track.show(0f, animate = animate)
            }
        }
        val arrived = state == StepState.DONE || state == StepState.PARTIAL
        if (animate && arrived && before == StepState.ACTIVE) Haptics.play(row, Haptics.Event.ARRIVE)
    }

    /** The part that arrived. Nothing to move is an empty line, not a full one. */
    internal fun share(moved: Long, left: Long): Float =
        if (moved <= 0) 0f else (moved.toDouble() / (moved + left)).toFloat()
}

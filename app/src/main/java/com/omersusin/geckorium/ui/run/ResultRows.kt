package com.omersusin.geckorium.ui.run

import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryTally
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.GroupLayout
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.dp
import com.omersusin.geckorium.ui.kit.formatCount

/** The parts of a result that the Run screen and History show in the same way. */
object ResultRows {

    /** One row per category: name, what was left out, and the real number. */
    fun tallies(group: GroupLayout, rows: List<HistoryTally>) {
        val context = group.context
        group.removeAllViews()
        for (tally in rows) {
            val look = CategoryLook.of(tally.category) ?: continue
            val failed = tally.state == StepState.FAILED.name
            val skipped = tally.state == StepState.SKIPPED.name
            // The engine skips extensions only when the store has to deliver them.
            val fromStore = skipped && tally.category == TransferCategory.EXTENSIONS.name
            val row = RowView(context)
            row.title = context.getString(look.label)
            row.setIcon(
                look.icon,
                if (failed) KitShape.SOFT_BOOM else look.shape,
                if (failed) Tone.DANGER else if (skipped && !fromStore) Tone.NEUTRAL else look.tone
            )
            if (tally.moved >= 0 && !failed) {
                row.value = context.formatCount(tally.moved)
                row.text = if (tally.skipped > 0) {
                    context.getString(R.string.step_left, context.formatCount(tally.skipped))
                } else null
            } else if (fromStore) {
                row.text = context.getString(R.string.ext_store)
            } else {
                row.text = RunText.tally(context, tally.state, tally.moved, tally.skipped, context::formatCount)
            }
            add(group, row)
        }
        group.isVisible = group.childCount > 0
    }

    /** Up to [FEW] notes, the rest behind one tap. */
    fun notes(group: GroupLayout, all: List<String>) {
        group.isVisible = all.isNotEmpty()
        draw(group, all, open = all.size <= FEW + 1)
    }

    private fun draw(group: GroupLayout, all: List<String>, open: Boolean) {
        group.removeAllViews()
        for (text in if (open) all else all.take(FEW)) add(group, note(group, text))
        if (all.size <= FEW + 1) return
        val more = RowView(group.context)
        more.minimumHeight = more.dp(56)
        more.title = if (open) group.context.getString(R.string.done_notes_less)
        else group.context.getString(R.string.done_notes_more, all.size - FEW)
        more.setOnClickListener {
            Haptics.play(it, Haptics.Event.SELECT)
            draw(group, all, !open)
        }
        add(group, more)
    }

    private fun note(group: GroupLayout, text: String) = TextView(group.context).apply {
        setTextAppearance(R.style.Text_Body)
        setPaddingRelative(dp(20), dp(14), dp(20), dp(14))
        this.text = text
        setTextIsSelectable(false)
    }

    private fun add(group: GroupLayout, view: android.view.View) =
        group.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private const val FEW = 3
}

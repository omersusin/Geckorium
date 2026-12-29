package com.omersusin.geckorium.ui.run

import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.ui.kit.GroupLayout
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.dp

/** Notes of a result, the same on the Run screen and in History. */
object ResultRows {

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
        setPaddingRelative(dp(16), dp(12), dp(16), dp(12))
        this.text = text
        setTextIsSelectable(false)
    }

    private fun add(group: GroupLayout, view: android.view.View) =
        group.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private const val FEW = 3
}

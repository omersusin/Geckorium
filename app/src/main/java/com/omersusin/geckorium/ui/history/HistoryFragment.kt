package com.omersusin.geckorium.ui.history

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.databinding.FragmentHistoryBinding
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatDay
import com.omersusin.geckorium.ui.formatDuration
import com.omersusin.geckorium.ui.formatTime
import com.omersusin.geckorium.ui.kit.BrowserIcons
import com.omersusin.geckorium.ui.kit.GroupedList
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ListEntry
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.shell.shell

/** Past transfers with search and filters. On a tablet the detail sits next to it. */
class HistoryFragment : ScreenFragment<FragmentHistoryBinding>(FragmentHistoryBinding::inflate) {

    private var selected = 0L
    private var redraw: (() -> Unit)? = null
    private val twoPane get() = resources.getBoolean(R.bool.two_pane)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getLong(STATE_SELECTED) ?: 0L
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_SELECTED, selected)
    }

    override fun onReady(binding: FragmentHistoryBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.historyMain.historyList.insetPadding(bottom = true, sides = false)
        val list = GroupedList(binding.historyMain.historyList)
        val draw = { graph.records.state.value?.let { submit(list, it) } ?: Unit }
        redraw = draw
        binding.historyMain.historySearch.doAfterTextChanged { draw() }
        binding.historyMain.historyFilters.setOnCheckedStateChangeListener { group, _ ->
            Haptics.play(group, Haptics.Event.SELECT)
            draw()
        }
        binding.historyMain.historyEmpty.emptyAction.setText(R.string.hist_empty_do)
        binding.historyMain.historyEmpty.emptyAction.setOnClickListener { shell.openTab(R.id.tab_transfer) }
        collect(graph.records.state) { if (it != null) submit(list, it) }
    }

    override fun onDestroyView() {
        redraw = null
        super.onDestroyView()
    }

    override fun onReselected() = binding.historyMain.historyList.smoothScrollToPosition(0)

    private fun submit(list: GroupedList, all: List<HistoryRecord>) {
        val tools = all.isNotEmpty()
        binding.historyMain.historyFilterRow.isVisible = tools
        // Search is noise until there is something to look through.
        binding.historyMain.historySearch.isVisible = all.size > 5
        val query = binding.historyMain.historySearch.text?.toString()?.trim().orEmpty()
        val shown = all.filter { matches(it, query) && inFilter(it.status) }

        val entries = ArrayList<ListEntry>()
        var day = ""
        for (record in shown) {
            val text = if (record.isLegacy) getString(R.string.hist_legacy) else requireContext().formatDay(record.createdAt)
            if (text != day) entries += ListEntry.Title(text).also { day = text }
            val active = twoPane && record.id == selected
            entries += ListEntry.Row(record.id, record to active) { bind(this, record, active) }
        }
        list.submit(entries)
        drawEmpty(noHistory = all.isEmpty(), noMatch = shown.isEmpty())
        if (twoPane) showPane(shown)
    }

    private fun matches(record: HistoryRecord, query: String) = query.isEmpty() ||
        record.sourceLabel.contains(query, true) || record.targetLabel.contains(query, true)

    private fun inFilter(status: HistoryStatus): Boolean = when (binding.historyMain.historyFilters.checkedChipId) {
        R.id.filterComplete -> status == HistoryStatus.COMPLETE
        R.id.filterPartial -> status == HistoryStatus.PARTIAL
        R.id.filterFailed -> status == HistoryStatus.FAILED || status == HistoryStatus.CANCELLED
        else -> true
    }

    private fun bind(row: RowView, record: HistoryRecord, active: Boolean) {
        val look = HistoryLook.of(record.status)
        row.setPair(
            BrowserIcons.load(row.context, record.sourcePackage), BrowserIcons.load(row.context, record.targetPackage)
        )
        row.title = getString(R.string.route_a_to_b, record.sourceLabel, record.targetLabel)
        val time = row.context.formatTime(record.createdAt)
        val state = getString(look.label)
        val took = if (record.durationMs > 0) row.context.formatDuration(record.durationMs) else null
        row.text = listOfNotNull(state, time, took).joinToString(", ")
        row.setBadge(look.icon, look.shape, look.tone)
        row.isActivated = active
        row.setAction { open(record.id) }
    }

    private fun drawEmpty(noHistory: Boolean, noMatch: Boolean) {
        val empty = binding.historyMain.historyEmpty
        empty.root.isVisible = noMatch
        if (!noMatch) return
        empty.emptyIcon.set(
            if (noHistory) R.drawable.sym_history else R.drawable.sym_search,
            if (noHistory) KitShape.COOKIE_12 else KitShape.CIRCLE,
            if (noHistory) Tone.MALACHITE else Tone.NEUTRAL,
            animate = true
        )
        empty.emptyTitle.setText(if (noHistory) R.string.hist_empty else R.string.hist_nomatch)
        empty.emptyText.setText(if (noHistory) R.string.hist_empty_text else R.string.hist_nomatch_text)
        empty.emptyAction.isVisible = noHistory
    }

    private fun open(id: Long) {
        if (!twoPane) return shell.push(HistoryDetailFragment.of(id))
        showDetail(id)
        redraw?.invoke()
    }

    private fun showPane(shown: List<HistoryRecord>) {
        val id = shown.firstOrNull { it.id == selected }?.id ?: shown.firstOrNull()?.id ?: 0L
        binding.root.findViewById<View>(R.id.historyDetail)?.isVisible = id != 0L
        if (id != 0L) showDetail(id)
    }

    private fun showDetail(id: Long) {
        selected = id
        if (childFragmentManager.isStateSaved) return
        val current = childFragmentManager.findFragmentById(R.id.historyDetail) as? HistoryDetailFragment
        if (current?.recordId == id) return
        childFragmentManager.beginTransaction().setReorderingAllowed(true)
            .replace(R.id.historyDetail, HistoryDetailFragment.of(id)).commit()
    }

    private companion object {
        const val STATE_SELECTED = "selected"
    }
}

package com.omersusin.geckorium.ui.run

import android.view.ViewGroup
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.FragmentLogBinding
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.copyText
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

/**
 * The redacted technical log: live while work runs, or from one History entry.
 * Only a tap on Copy ever takes it out of the app.
 */
class LogFragment : ScreenFragment<FragmentLogBinding>(FragmentLogBinding::inflate) {

    private var lines: List<String> = emptyList()

    override fun onReady(binding: FragmentLogBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.logList.insetPadding(bottom = true, sides = false)
        binding.logHeader.onBack { shell.pop() }
        binding.logHeader.action(R.drawable.sym_content_copy, R.string.action_copy) {
            Haptics.play(it, Haptics.Event.CONFIRM)
            requireContext().copyText(getString(R.string.run_log), lines.joinToString("\n"))
            shell.message(getString(R.string.run_log_copied))
        }
        val adapter = LineAdapter()
        val manager = LinearLayoutManager(requireContext())
        binding.logList.layoutManager = manager
        binding.logList.adapter = adapter
        binding.logList.itemAnimator = null

        val id = arguments?.getLong(ARG_RECORD, 0L) ?: 0L
        if (id > 0) {
            collect(graph.records.state.map { list -> list?.firstOrNull { it.id == id }?.safeLog }) { text ->
                if (text != null) show(adapter, text.lines().filter { it.isNotBlank() })
            }
            return
        }
        val log = graph.transfers.log
        // A busy engine writes many lines per second; four updates are enough.
        collect(log.version) {
            val atEnd = !binding.logList.canScrollVertically(1)
            show(adapter, log.snapshot())
            if (atEnd && lines.isNotEmpty()) binding.logList.scrollToPosition(lines.lastIndex)
            delay(250)
        }
    }

    private fun show(adapter: LineAdapter, next: List<String>) {
        lines = next
        adapter.submit(next)
        binding.logHeader.binding.headerAction.isVisible = next.isNotEmpty()
        binding.logEmpty.root.isVisible = next.isEmpty()
        binding.logEmpty.emptyIcon.set(R.drawable.sym_description, KitShape.SQUARE, Tone.NEUTRAL)
        binding.logEmpty.emptyTitle.setText(R.string.run_log_empty)
        binding.logEmpty.emptyText.isVisible = false
    }

    private class LineHolder(val text: TextView) : RecyclerView.ViewHolder(text)

    private class LineAdapter : RecyclerView.Adapter<LineHolder>() {
        private var items: List<String> = emptyList()

        fun submit(next: List<String>) {
            items = next
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = LineHolder(
            TextView(parent.context).apply {
                setTextAppearance(R.style.Text_Mono)
                val gap = (4 * resources.displayMetrics.density).toInt()
                setPadding(gap, gap / 2, gap, gap / 2)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        )

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            holder.text.text = items[position]
        }
    }

    companion object {
        private const val ARG_RECORD = "record"

        /** The log that was saved with a past transfer. */
        fun ofRecord(id: Long) = LogFragment().apply { arguments = bundleOf(ARG_RECORD to id) }
    }
}

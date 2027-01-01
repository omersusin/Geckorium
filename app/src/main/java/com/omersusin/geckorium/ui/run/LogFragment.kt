package com.omersusin.geckorium.ui.run

import android.content.Intent
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.FragmentLogBinding
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.copyText
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

/**
 * The redacted technical log: live while work runs, or from one History entry.
 * Only a tap on Copy or Send ever takes it out of the app.
 */
class LogFragment : ScreenFragment<FragmentLogBinding>(FragmentLogBinding::inflate) {

    private var lines: List<String> = emptyList()

    override fun onReady(binding: FragmentLogBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.logList.insetPadding(bottom = true, sides = false)
        binding.logHeader.onBack { shell.pop() }
        binding.logHeader.second(R.drawable.sym_share, R.string.log_share) { share() }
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
            val full = graph.reports.lines(id)
            if (full != null) return show(adapter, full)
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

    private fun share() {
        val done = graph.transfers.state.value as? WorkState.Transferred
        val id = arguments?.getLong(ARG_RECORD, 0L)?.takeIf { it > 0 } ?: done?.historyId ?: 0L
        val uri = graph.reports.toShare(id, lines)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.log_share)))
    }

    private fun show(adapter: LineAdapter, next: List<String>) {
        lines = next
        adapter.submit(next)
        binding.logHeader.binding.headerAction.isVisible = next.isNotEmpty()
        binding.logHeader.binding.headerSecond.isVisible = next.isNotEmpty()
        binding.logEmpty.root.isVisible = next.isEmpty()
        binding.logEmpty.emptyIcon.set(R.drawable.sym_description, Tone.NEUTRAL)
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

package com.omersusin.geckorium.ui.transfer

import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.ExtensionMigrator
import com.omersusin.geckorium.core.ExtensionMigrator.ExtensionAction
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.databinding.FragmentListBinding
import com.omersusin.geckorium.model.BrowserType
import com.omersusin.geckorium.transfer.Preflight
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.kit.GroupedList
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.ListEntry
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.openLink
import com.omersusin.geckorium.ui.shareText
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.flow.combine

/** Which extensions move, and what exactly happens to each of them. */
class ExtensionsFragment : ScreenFragment<FragmentListBinding>(FragmentListBinding::inflate) {

    override fun onReady(binding: FragmentListBinding, first: Boolean) {
        binding.root.insetPadding(top = true)
        binding.list.insetPadding(bottom = true, sides = false)
        binding.listHeader.title = getString(R.string.cat_extensions)
        binding.listHeader.onBack { shell.pop() }
        val list = GroupedList(binding.list)
        collect(combine(graph.preflight.state, graph.selection.state) { preflight, _ -> preflight }) {
            draw(list, it)
        }
        // After process death there is no pair yet; Transfer loads it.
        collect(graph.browsers.state) { graph.preflight.ensure(it.route, graph.access.state.value.ready) }
    }

    private fun draw(list: GroupedList, preflight: Preflight) {
        val report = preflight.extensions
        val decisions = report?.decisions.orEmpty().sortedBy { it.extension.name.lowercase() }
        binding.listLoading.isVisible = !preflight.extensionsLoaded && preflight.loading
        binding.listEmpty.root.isVisible = preflight.extensionsLoaded && decisions.isEmpty()
        if (preflight.extensionsLoaded && decisions.isEmpty()) {
            val source = graph.browsers.state.value.route.source?.label.orEmpty()
            binding.listEmpty.emptyIcon.set(R.drawable.sym_extension, KitShape.PUFFY, Tone.NEUTRAL)
            binding.listEmpty.emptyTitle.setText(if (report == null) R.string.ext_fail else R.string.ext_empty)
            binding.listEmpty.emptyText.text = if (report == null) null else getString(R.string.ext_empty_text, source)
        }

        val all = preflight.extensionIds
        val chosen = graph.selection.chosenExtensions(preflight.key, all)
        val selectable = decisions.any { it.action.moves }
        binding.listBar.isVisible = selectable
        binding.listCount.text = getString(R.string.ext_selected, chosen.size.toString(), all.size.toString())
        val everything = chosen.size == all.size
        binding.listAll.setText(if (everything) R.string.ext_clear else R.string.ext_all)
        binding.listAll.setOnClickListener {
            Haptics.play(it, Haptics.Event.SELECT)
            graph.selection.setExtensions(preflight.key, all, if (everything) emptySet() else all)
        }
        if (report != null && decisions.isNotEmpty()) {
            binding.listHeader.action(R.drawable.sym_share, R.string.ext_share) { share(report) }
        }
        val there = report?.matched.orEmpty().mapTo(HashSet()) { it.first.id }
        list.submit(decisions.map { decision ->
            val id = decision.extension.id
            ListEntry.Row(id, Triple(id in chosen, id in there, decision.action)) {
                bind(this, decision, id in chosen, id in there) { on ->
                    graph.selection.setExtensions(preflight.key, all, if (on) chosen + id else chosen - id)
                }
            }
        })
    }

    private fun bind(
        row: RowView,
        decision: ExtensionMigrator.ExtensionDecision,
        on: Boolean,
        there: Boolean,
        change: (Boolean) -> Unit
    ) {
        val extension = decision.extension
        val target = graph.browsers.state.value.route.target
        row.clearLeading()
        row.title = extension.name
        row.isEnabled = decision.eligible
        val fate = getString(
            when (decision.action) {
                ExtensionAction.COPY -> R.string.ext_copy
                ExtensionAction.COPY_LIMITED -> R.string.ext_limited
                ExtensionAction.BRIDGE -> R.string.ext_bridge
                ExtensionAction.STORE_LINKS_ONLY -> R.string.ext_store
                ExtensionAction.UNAVAILABLE -> R.string.ext_no
            }
        )
        val present = if (there && target != null) getString(R.string.ext_there, target.label) else null
        row.text = listOfNotNull(fate, present).joinToString("\n")
        if (decision.action.moves) return row.setToggle(on, change)
        if (decision.action != ExtensionAction.STORE_LINKS_ONLY) {
            row.trailing = RowView.Trailing.NONE
            row.setOnClickListener(null)
            row.isClickable = false
            return
        }
        row.trailing = RowView.Trailing.EXTERNAL
        val engine = target?.let { TransferCapabilities.toBrowserType(it.engine) } ?: BrowserType.UNKNOWN
        row.setAction { openLink(ExtensionMigrator.storeLink(extension.name, engine)) }
    }

    /** True when a switch makes sense: something of this extension is copied. */
    private val ExtensionAction.moves: Boolean
        get() = this == ExtensionAction.COPY || this == ExtensionAction.COPY_LIMITED || this == ExtensionAction.BRIDGE

    private fun share(report: ExtensionMigrator.Report) {
        val lines = report.source.joinToString("\n") { "${it.name} ${it.version}".trim() }
        shareText(lines, getString(R.string.ext_share))
    }
}

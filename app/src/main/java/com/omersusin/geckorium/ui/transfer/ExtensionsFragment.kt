package com.omersusin.geckorium.ui.transfer

import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.extensions.ExtensionAction
import com.omersusin.geckorium.core.extensions.ExtensionDecision
import com.omersusin.geckorium.core.extensions.ExtensionPlan
import com.omersusin.geckorium.databinding.FragmentListBinding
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

/** Before a transfer: which extensions move, and what exactly happens to each of them. */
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
        val plan = preflight.extensions
        val decisions = plan?.decisions.orEmpty()
        binding.listLoading.isVisible = !preflight.extensionsLoaded && preflight.loading
        binding.listEmpty.root.isVisible = preflight.extensionsLoaded && decisions.isEmpty()
        if (preflight.extensionsLoaded && decisions.isEmpty()) {
            val source = graph.browsers.state.value.route.source?.label.orEmpty()
            binding.listEmpty.emptyIcon.set(R.drawable.sym_extension, KitShape.PUFFY, Tone.NEUTRAL)
            binding.listEmpty.emptyTitle.setText(if (plan == null) R.string.ext_fail else R.string.ext_empty)
            binding.listEmpty.emptyText.text = if (plan == null) null else getString(R.string.ext_empty_text, source)
        }

        val all = preflight.extensionIds
        val chosen = graph.selection.chosenExtensions(preflight.key, all)
        binding.listBar.isVisible = decisions.any { it.action.moves }
        binding.listCount.text = getString(R.string.ext_selected, chosen.size.toString(), all.size.toString())
        val everything = chosen.size == all.size
        binding.listAll.setText(if (everything) R.string.ext_clear else R.string.ext_all)
        binding.listAll.setOnClickListener {
            Haptics.play(it, Haptics.Event.SELECT)
            graph.selection.setExtensions(preflight.key, all, if (everything) emptySet() else all)
        }
        if (plan != null && decisions.isNotEmpty()) {
            binding.listHeader.action(R.drawable.sym_share, R.string.ext_share) { share(plan) }
        }
        list.submit(decisions.map { decision ->
            val id = decision.extension.id
            ListEntry.Row(id, Triple(id in chosen, decision.inTarget, decision.action)) {
                bind(this, decision, id in chosen) { on ->
                    graph.selection.setExtensions(preflight.key, all, if (on) chosen + id else chosen - id)
                }
            }
        })
    }

    private fun bind(row: RowView, decision: ExtensionDecision, on: Boolean, change: (Boolean) -> Unit) {
        val extension = decision.extension
        val target = graph.browsers.state.value.route.target
        row.clearLeading()
        row.title = extension.name
        row.isEnabled = decision.action != ExtensionAction.UNAVAILABLE
        val fate = getString(
            when (decision.action) {
                ExtensionAction.COPY -> R.string.ext_copy
                ExtensionAction.BRIDGE -> R.string.ext_bridge
                ExtensionAction.STORE_LINKS_ONLY -> R.string.ext_store
                ExtensionAction.UNAVAILABLE -> R.string.ext_no
            }
        )
        val there = target?.takeIf { decision.inTarget != null }?.let { getString(R.string.ext_there, it.label) }
        row.text = when {
            there == null -> fate
            // It is installed, so there is nothing left to do in the store.
            decision.action == ExtensionAction.STORE_LINKS_ONLY -> there
            else -> fate + "\n" + there
        }
        if (decision.action.moves) return row.setToggle(on, change)
        if (target == null || decision.action != ExtensionAction.STORE_LINKS_ONLY) {
            row.trailing = RowView.Trailing.NONE
            row.setOnClickListener(null)
            row.isClickable = false
            return
        }
        row.trailing = RowView.Trailing.EXTERNAL
        row.setAction { openLink(graph.twins.storeUrl(extension.id, extension.name, target.engine), target.packageName) }
    }

    private fun share(plan: ExtensionPlan) {
        val lines = plan.decisions.joinToString("\n") { "${it.extension.name} ${it.extension.version}".trim() }
        shareText(lines, getString(R.string.ext_share))
    }
}

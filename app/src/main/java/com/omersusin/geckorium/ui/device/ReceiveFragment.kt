package com.omersusin.geckorium.ui.device

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.extensions.ExtensionAction
import com.omersusin.geckorium.core.parcel.ParcelException
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentReceiveBinding
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.transfer.ReceiveState
import com.omersusin.geckorium.transfer.ReceiveStep
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.transfer.Route
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.transfer.toRef
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.InputSheet
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.picker.BrowserPickerSheet
import com.omersusin.geckorium.ui.shell.AccessSheet
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.flow.combine

/**
 * Waits for a computer or another phone, or opens a file. When the data is
 * here, the user chooses a browser and the normal transfer writes it.
 */
class ReceiveFragment : ScreenFragment<FragmentReceiveBinding>(FragmentReceiveBinding::inflate) {

    private class Model(val got: ReceiveState, val route: Route, val access: AccessState)

    private var model: Model? = null
    private var step: ReceiveStep? = null

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) graph.receive.choose(uri)
    }

    override fun onReady(binding: FragmentReceiveBinding, first: Boolean) {
        step = null
        binding.root.insetPadding(top = true)
        binding.receiveScroll.insetPadding(bottom = true, sides = false)
        binding.receiveHeader.onBack { shell.pop() }
        binding.receiveName.title = graph.deviceName
        binding.receiveName.text = getString(R.string.receive_name_text)
        binding.receiveFile.setAction {
            runCatching { openFile.launch(arrayOf("*/*")) }.onFailure { shell.message(getString(R.string.link_file)) }
        }
        binding.receiveTarget.setAction { BrowserPickerSheet.open(this, Role.TARGET) }
        binding.receiveAction.setOnClickListener { start() }
        binding.receiveCode.codeYes.setText(R.string.receive_accept)
        binding.receiveCode.codeYes.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            graph.receive.accept(true)
        }
        binding.receiveCode.codeNo.setText(R.string.receive_refuse)
        binding.receiveCode.codeNo.setOnClickListener { graph.receive.accept(false) }
        onSheet(KEY_PASSWORD) {
            val password = it.getString("text")
            if (password == null) graph.receive.forgetFile()
            else graph.receive.openFile(requireContext().applicationContext.contentResolver, password)
        }
        collect(combine(graph.receive.state, graph.browsers.state, graph.access.state) { got, browsers, access ->
            Model(got, browsers.route, access)
        }) {
            model = it
            draw(it)
        }
    }

    override fun onStart() {
        super.onStart()
        graph.receive.open()
    }

    override fun onStop() {
        super.onStop()
        graph.receive.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        // The Run screen covers this one while the data is being written.
        if (isRemoving && !graph.transfers.isBusy) graph.receive.close()
    }

    private fun draw(m: Model) {
        val got = m.got
        val here = got.step == ReceiveStep.HERE
        val waiting = got.step == ReceiveStep.WAITING
        if (got.step != step) {
            if (step != null) binding.receiveScroll.scrollTo(0, 0)
            if (step != null && here) Haptics.play(binding.root, Haptics.Event.ARRIVE)
            step = got.step
        }
        binding.receiveHeadline.isVisible = here
        if (here) binding.receiveHeadline.text = getString(R.string.receive_here, got.source?.label.orEmpty(), got.peer)
        binding.receiveHelp.isVisible = here || waiting
        binding.receiveHelp.text = getString(if (here) R.string.receive_here_help else R.string.receive_help)
        val problem = got.problem?.let(DeviceText::problem) ?: got.fileProblem?.let(DeviceText::file)
        binding.receiveProblem.isVisible = problem != null
        if (problem != null) binding.receiveProblem.setText(problem)
        drawCode(got)

        binding.receiveSelf.isVisible = waiting
        binding.receiveAddress.isVisible = got.addresses.isNotEmpty()
        binding.receiveAddress.title = got.addresses.joinToString("\n")
        binding.receiveAddress.text = getString(if (got.canBeFound) R.string.receive_address_text else R.string.receive_address_needed)
        if (got.lockedFile != null && !got.opening) askPassword(got.fileProblem)

        binding.receiveTo.isVisible = here
        binding.receiveItems.isVisible = here
        binding.receiveAction.isVisible = here
        if (here) drawHere(m)
    }

    private fun drawCode(got: ReceiveState) {
        val panel = binding.receiveCode
        val talks = got.step == ReceiveStep.OFFER || got.step == ReceiveStep.RECEIVING || got.opening ||
            (got.step == ReceiveStep.WAITING && got.code.isNotEmpty())
        panel.root.isVisible = talks
        if (!talks) return
        val offer = got.offer
        val receiving = got.step == ReceiveStep.RECEIVING || got.opening
        panel.show(
            title = when {
                got.opening -> getString(R.string.receive_opening)
                receiving -> getString(R.string.receive_receiving, got.peer)
                else -> getString(R.string.code_title, got.peer)
            },
            code = got.code,
            text = when {
                got.opening -> ""
                receiving -> DeviceText.size(requireContext(), got.bytes)
                offer == null -> getString(R.string.code_why)
                else -> getString(R.string.receive_offer, got.peer, offer.browser) + "\n" + offer.counts.entries.filter { it.value > 0 }.joinToString("\n") { (category, count) ->
                    getString(CategoryLook.of(category).label) + ": " + CategoryLook.of(category).count(requireContext(), count.toLong())
                }
            },
            moving = receiving
        )
        panel.codeYes.isVisible = got.step == ReceiveStep.OFFER
        panel.codeNo.isVisible = !got.opening
    }

    private fun drawHere(m: Model) {
        val target = m.route.target
        binding.receiveTarget.title = target?.label ?: getString(R.string.home_choose)
        binding.receiveTarget.text = getString(R.string.home_to)
        if (target != null) binding.receiveTarget.setBrowser(target.icon) else binding.receiveTarget.setIcon(R.drawable.sym_add)
        val group = binding.receiveItems
        val shown = m.got.counts.keys.toList()
        if (group.children.map { it.tag } != shown) {
            group.removeAllViews()
            for (category in shown) {
                val row = RowView(requireContext())
                row.tag = category
                group.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        for (view in group.children) {
            val row = view as RowView
            val category = row.tag as TransferCategory
            val look = CategoryLook.of(category)
            val count = m.got.counts[category] ?: 0
            row.setIcon(look)
            row.title = getString(look.label)
            row.text = look.count(requireContext(), count.toLong())
            row.isEnabled = count > 0
            row.setToggle(count > 0 && category !in m.got.off) { on -> graph.receive.switch(category, on) }
        }
        binding.receiveAction.setText(if (m.access.ready) R.string.receive_start else R.string.home_allow)
        binding.receiveAction.isEnabled = !m.access.ready || (target != null && chosen(m).isNotEmpty())
    }

    private fun chosen(m: Model): Set<TransferCategory> = m.got.counts.filter { it.value > 0 }.keys - m.got.off

    // ---------------------------------------------------------------- actions

    private fun askPassword(problem: ParcelException.Reason?) = InputSheet.open(
        this, KEY_PASSWORD,
        InputSheet.Spec(
            title = getString(R.string.receive_file_password), text = getString(R.string.receive_file_password_text),
            hint = getString(R.string.receive_file_hint), yes = getString(R.string.receive_file_open),
            error = problem?.let { getString(DeviceText.file(it)) }, password = true
        )
    )

    private fun start() {
        val m = model ?: return
        if (!m.access.ready) return AccessSheet().open(childFragmentManager)
        val source = m.got.source ?: return
        val target = m.route.target ?: return
        val chosen = chosen(m)
        Haptics.play(binding.receiveAction, Haptics.Event.CONFIRM)
        val store = ExtensionAction.STORE_LINKS_ONLY.name
        shell.start(
            TransferRequest(
                source = source,
                target = target.toRef(),
                options = MigrationOptions(chosen, fullBackupHash = graph.settings.get(SettingsSchema.BACKUP_CHECK)),
                extensionDecisions = if (TransferCategory.EXTENSIONS !in chosen) emptyList()
                else graph.receive.extensions.map { HistoryExtensionDecision(it.id, it.name, store) },
                counts = m.got.counts.filterKeys { it in chosen }.mapValues { it.value.toLong() }
            )
        )
    }

    private companion object {
        const val KEY_PASSWORD = "file_password"
    }
}

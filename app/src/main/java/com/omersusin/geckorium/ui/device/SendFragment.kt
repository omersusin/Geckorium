package com.omersusin.geckorium.ui.device

import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.link.LinkPeer
import com.omersusin.geckorium.core.storage.HistoryTally
import com.omersusin.geckorium.databinding.FragmentSendBinding
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.transfer.SendState
import com.omersusin.geckorium.transfer.SendStep
import com.omersusin.geckorium.transfer.toRef
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.InputSheet
import com.omersusin.geckorium.ui.kit.OwnerCheck
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.picker.BrowserPickerSheet
import com.omersusin.geckorium.ui.run.Ledger
import com.omersusin.geckorium.ui.shell.AccessSheet
import com.omersusin.geckorium.ui.shell.shell
import com.omersusin.geckorium.transfer.Route
import kotlinx.coroutines.flow.combine

/**
 * Sends a browser of this phone to a computer or to another phone. One screen
 * with one thing to do at a time: choose, read, find the device, compare, done.
 */
class SendFragment : ScreenFragment<FragmentSendBinding>(FragmentSendBinding::inflate) {

    private class Model(val send: SendState, val route: Route, val access: AccessState, val busy: Boolean)

    private var model: Model? = null
    private var step: SendStep? = null

    private val owner = OwnerCheck(this) { yes ->
        if (yes) graph.send.switch(TransferCategory.PASSWORDS, true) else redraw()
    }

    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) graph.send.saveTo(requireContext().applicationContext.contentResolver, uri)
    }

    override fun onReady(binding: FragmentSendBinding, first: Boolean) {
        step = null
        binding.root.insetPadding(top = true)
        binding.sendScroll.insetPadding(bottom = true, sides = false)
        binding.sendHeader.onBack { shell.pop() }
        binding.sendBrowser.setAction { BrowserPickerSheet.open(this, Role.SOURCE) }
        binding.sendAddress.setAction { askAddress() }
        binding.sendFile.setAction { saveFile.launch("browser.geckorium") }
        binding.sendAction.setOnClickListener { act() }
        binding.sendCode.codeYes.setText(R.string.code_same)
        binding.sendCode.codeYes.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            graph.send.sameCode(true)
        }
        binding.sendCode.codeNo.setOnClickListener { graph.send.sameCode(false) }
        onSheets()
        collect(combine(graph.send.state, graph.browsers.state, graph.access.state, graph.transfers.state) { send, browsers, access, _ ->
            Model(send, browsers.route, access, graph.transfers.isBusy)
        }) {
            model = it
            draw(it)
        }
    }

    private fun onSheets() {
        onSheet(KEY_ADDRESS) { it.getString("text")?.let(graph.send::sendTo) }
        onSheet(KEY_PASSWORDS) { if (it.getBoolean("yes")) owner.ask() else redraw() }
    }

    override fun onStart() {
        super.onStart()
        if (graph.send.state.value.step == SendStep.READY) graph.send.search(true)
    }

    override fun onStop() {
        super.onStop()
        graph.send.search(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isRemoving) graph.send.reset()
    }

    private fun redraw() = model?.let(::draw)

    private fun draw(m: Model) {
        val send = m.send
        val now = send.step
        if (now != step) {
            // The first time in this step.
            if (step != null) binding.sendScroll.scrollTo(0, 0)
            if (step != null && now == SendStep.SENT) Haptics.play(binding.root, Haptics.Event.ARRIVE)
            step = now
            graph.send.search(now == SendStep.READY)
        }
        val talking = now == SendStep.CODE || now == SendStep.SENDING || send.saving
        val headline = when (now) {
            SendStep.READING -> getString(R.string.send_reading, send.label)
            SendStep.READY -> if (send.saving) null else getString(R.string.send_choose_device)
            SendStep.SENT -> getString(R.string.send_done, send.peer)
            SendStep.SAVED -> getString(R.string.send_saved)
            else -> null
        }
        binding.sendHeadline.text = headline
        binding.sendHeadline.isVisible = headline != null
        binding.sendHelp.isVisible = !talking
        binding.sendHelp.text = when (now) {
            SendStep.CHOOSE -> getString(R.string.send_help)
            SendStep.READING -> getString(R.string.send_reading_help)
            SendStep.READY -> getString(R.string.send_device_help)
            SendStep.SENT -> getString(R.string.send_done_help, send.peer)
            SendStep.SAVED -> getString(R.string.send_saved_help)
            else -> null
        }
        val problem = send.problem?.let { getString(DeviceText.problem(it)) } ?: send.message.takeIf { it.isNotBlank() }
        binding.sendProblem.text = problem
        binding.sendProblem.isVisible = problem != null

        drawCode(send, talking)
        binding.sendDevices.isVisible = now == SendStep.READY && !send.saving
        if (now == SendStep.READY) drawDevices(send.peers)
        binding.sendFrom.isVisible = now == SendStep.CHOOSE
        binding.sendItems.isVisible = !talking && now != SendStep.SAVED
        if (now == SendStep.CHOOSE) drawChoice(m)
        else if (!talking) Ledger.draw(binding.sendItems, send.tallies.map {
            HistoryTally(it.category.name, it.state.name, it.moved, it.skipped, it.there)
        }.takeIf { now != SendStep.SAVED }.orEmpty(), animate = now == SendStep.READING)
        drawAction(m)
    }

    private fun drawCode(send: SendState, talking: Boolean) {
        val panel = binding.sendCode
        panel.root.isVisible = talking || send.step == SendStep.SAVED
        if (send.step == SendStep.SAVED) {
            panel.show(getString(R.string.send_file_password), "", "", moving = false)
            panel.codeTrack.isVisible = false
            panel.codeDigits.isVisible = true
            panel.codeDigits.setTextAppearance(R.style.Text_Mono)
            panel.codeDigits.textSize = 18f
            panel.codeDigits.setTextIsSelectable(true)
            panel.codeDigits.maxLines = 3
            panel.codeDigits.text = send.filePassword
            panel.codeDigits.contentDescription = null
            panel.codeYes.isVisible = false
            panel.codeNo.isVisible = false
            return
        }
        if (!talking) return
        panel.codeNo.isVisible = !send.saving
        if (send.saving) {
            panel.show(getString(R.string.send_saving), "", getString(R.string.send_saving_text), moving = true)
            panel.codeYes.isVisible = false
            return
        }
        val sending = send.step == SendStep.SENDING
        panel.show(
            title = when {
                sending && send.bytes > 0 -> getString(R.string.send_sending, send.peer)
                sending -> getString(R.string.send_waiting, send.peer)
                send.code.isEmpty() -> getString(R.string.send_connecting, send.peer)
                else -> getString(R.string.code_title, send.peer)
            },
            code = send.code,
            text = when {
                sending && send.bytes > 0 -> DeviceText.size(requireContext(), send.bytes)
                sending -> getString(R.string.send_waiting_text)
                send.code.isEmpty() -> ""
                else -> getString(R.string.code_why)
            },
            moving = sending,
            showCode = send.bytes == 0L
        )
        val asks = !sending && send.code.isNotEmpty()
        panel.codeYes.isVisible = asks
        panel.codeNo.setText(if (asks) R.string.code_different else R.string.action_cancel)
    }

    /** Devices that answered stand above the fixed rows. */
    private fun drawDevices(peers: List<LinkPeer>) {
        val group = binding.sendDevices
        val old = group.children.filter { it.tag is LinkPeer }
        if (old.map { it.tag } != peers) {
            old.forEach(group::removeView)
            peers.forEachIndexed { index, peer ->
                val row = RowView(requireContext())
                row.tag = peer
                row.setIcon(if (peer.system == "Android") R.drawable.sym_smartphone else R.drawable.sym_devices)
                row.title = peer.name
                row.text = peer.system
                row.trailing = RowView.Trailing.CHEVRON
                row.setAction { graph.send.sendTo(peer) }
                group.addView(row, index, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        binding.sendLooking.isVisible = peers.isEmpty()
        if (peers.isEmpty()) binding.sendLooking.track.showBusy()
    }

    private fun drawChoice(m: Model) {
        val browser = m.route.source
        binding.sendBrowser.title = browser?.label ?: getString(R.string.home_choose)
        binding.sendBrowser.text = getString(R.string.home_from)
        if (browser != null) binding.sendBrowser.setBrowser(browser.icon) else binding.sendBrowser.setIcon(R.drawable.sym_add)
        val possible = if (browser?.engine == EngineKind.WEBVIEW) WEBVIEW else ALL
        val group = binding.sendItems
        group.isVisible = browser != null
        if (group.children.map { it.tag } != possible) {
            group.removeAllViews()
            for (category in possible) {
                val row = RowView(requireContext())
                row.tag = category
                group.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        for (view in group.children) {
            val row = view as RowView
            val category = row.tag as TransferCategory
            val look = CategoryLook.of(category)
            row.setIcon(look)
            row.title = getString(look.label)
            row.text = getString(if (category == TransferCategory.EXTENSIONS) R.string.send_extensions else look.hint)
            row.setToggle(category !in m.send.off) { on -> switch(category, on) }
        }
    }

    private fun drawAction(m: Model) {
        val button = binding.sendAction
        val now = m.send.step
        button.isVisible = now != SendStep.CODE && now != SendStep.SENDING && now != SendStep.READY
        button.setText(
            when {
                now == SendStep.READING -> R.string.action_cancel
                now == SendStep.SENT || now == SendStep.SAVED -> R.string.action_done
                !m.access.ready -> R.string.home_allow
                else -> R.string.send_read
            }
        )
        val source = m.route.source
        button.isEnabled = when (now) {
            SendStep.CHOOSE -> !m.busy && (!m.access.ready || (source != null && chosen(m).isNotEmpty()))
            SendStep.READING -> !m.send.stopping
            else -> true
        }
    }

    private fun chosen(m: Model): Set<TransferCategory> =
        (if (m.route.source?.engine == EngineKind.WEBVIEW) WEBVIEW else ALL).toSet() - m.send.off

    // ---------------------------------------------------------------- actions

    private fun act() {
        val m = model ?: return
        Haptics.play(binding.sendAction, Haptics.Event.SELECT)
        when (m.send.step) {
            SendStep.READING -> graph.send.stopReading()
            SendStep.CHOOSE ->
                if (!m.access.ready) AccessSheet().open(childFragmentManager)
                else m.route.source?.let { graph.send.read(it.toRef(), chosen(m)) }
            else -> shell.pop()
        }
    }

    private fun switch(category: TransferCategory, on: Boolean) {
        if (category != TransferCategory.PASSWORDS || !on) return graph.send.switch(category, on)
        ConfirmSheet.open(
            this, KEY_PASSWORDS,
            ConfirmSheet.Spec(
                title = getString(R.string.pw_title), text = getString(R.string.send_pw_text),
                yes = getString(R.string.pw_yes), no = getString(R.string.pw_no), icon = R.drawable.sym_key, tone = Tone.NEUTRAL
            )
        )
    }

    private fun askAddress() = InputSheet.open(
        this, KEY_ADDRESS,
        InputSheet.Spec(
            title = getString(R.string.send_address), text = getString(R.string.send_address_help),
            hint = getString(R.string.receive_address), yes = getString(R.string.send_connect)
        )
    )

    private companion object {
        const val KEY_ADDRESS = "address"
        const val KEY_PASSWORDS = "send_passwords"
        val ALL = TransferCategory.entries - setOf(TransferCategory.SETTINGS, TransferCategory.FIREFOX_ACCOUNT)
        val WEBVIEW = listOf(TransferCategory.HISTORY, TransferCategory.BOOKMARKS, TransferCategory.OPEN_TABS, TransferCategory.COOKIES)
    }
}

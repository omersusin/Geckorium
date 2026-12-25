package com.omersusin.geckorium.ui.transfer

import android.app.Activity
import android.app.KeyguardManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.capability.CategoryCapability
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.databinding.FragmentTransferBinding
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.transfer.BrowserRef
import com.omersusin.geckorium.transfer.PasswordFiles
import com.omersusin.geckorium.transfer.Preflight
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.transfer.Route
import com.omersusin.geckorium.transfer.Selection
import com.omersusin.geckorium.transfer.SetupItem
import com.omersusin.geckorium.transfer.StartBlock
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.transfer.TransferSetup
import com.omersusin.geckorium.transfer.WorkState
import com.omersusin.geckorium.transfer.toRef
import com.omersusin.geckorium.ui.ScreenFragment
import com.omersusin.geckorium.ui.formatSize
import com.omersusin.geckorium.ui.kit.CategoryLook
import com.omersusin.geckorium.ui.kit.ConfirmSheet
import com.omersusin.geckorium.ui.kit.GroupLayout
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Motion
import com.omersusin.geckorium.ui.kit.RowView
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.children
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.kit.insetPadding
import com.omersusin.geckorium.ui.kit.onSheet
import com.omersusin.geckorium.ui.openApp
import com.omersusin.geckorium.ui.picker.BrowserPickerSheet
import com.omersusin.geckorium.ui.shell.AccessSheet
import com.omersusin.geckorium.ui.shell.shell
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Chooses what moves and shows everything that matters before the start. All
 * rules live in [TransferSetup]; this class only draws them.
 */
class TransferFragment : ScreenFragment<FragmentTransferBinding>(FragmentTransferBinding::inflate) {

    private class Model(
        val access: AccessState,
        val route: Route,
        val selection: Selection,
        val preflight: Preflight,
        val setup: TransferSetup
    )

    private var model: Model? = null

    /** The phone's own lock screen confirms who is asking for the passwords. */
    private val ownerCheck = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) allowPasswords() else redraw()
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // The view may be gone when Android closed the app behind the picker.
        if (uri != null) binding.root.post { if (isBound) askAboutFile(uri) }
    }

    override fun onReady(binding: FragmentTransferBinding, first: Boolean) {
        binding.root.insetPadding(top = true, bottom = true)
        binding.transferSource.setAction { BrowserPickerSheet.open(this, Role.SOURCE) }
        binding.transferTarget.setAction { BrowserPickerSheet.open(this, Role.TARGET) }
        binding.transferSwap.setOnClickListener { swap() }
        binding.transferStart.setOnClickListener { start() }
        binding.transferSlide.onStart = { start() }
        binding.transferFileRow.setAction { openPasswordFile() }
        onSheet(KEY_PASSWORDS) { if (it.getBoolean("yes")) confirmOwner() else redraw() }
        onSheet(KEY_FILE) { if (it.getBoolean("yes")) addFromFile() else graph.passwordFiles.forget() }

        val state = combine(
            graph.access.state, graph.browsers.state, graph.selection.state,
            graph.preflight.state, graph.transfers.state
        ) { access, browsers, selection, preflight, work ->
            val route = browsers.route
            Model(
                access, route, selection, preflight,
                TransferSetup.of(
                    route.source?.toRef(), route.target?.toRef(), selection, preflight,
                    accessReady = access.ready, busy = work is WorkState.Active
                )
            )
        }
        collect(state) {
            model = it
            graph.preflight.ensure(it.route, it.access.ready)
            draw(it)
        }
    }

    override fun onReselected() = binding.transferScroll.smoothScrollTo(0, 0)

    override fun onStart() {
        super.onStart()
        syncStartControl()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        // Settings can change the start control while this tab is hidden.
        if (!hidden && isBound) syncStartControl()
    }

    private fun syncStartControl() {
        val slide = graph.settings.get(SettingsSchema.START_CONTROL) == "slide"
        binding.transferSlide.isVisible = slide
        binding.transferStart.isVisible = !slide
        binding.transferSlide.reset()
    }

    private fun redraw() {
        if (isBound) model?.let(::draw)
    }

    // ---------------------------------------------------------------- drawing

    private fun draw(m: Model) {
        browser(binding.transferSource, m.route.source, R.string.home_from, R.string.home_from_cd)
        browser(binding.transferTarget, m.route.target, R.string.home_to, R.string.home_to_cd)
        binding.transferSwap.isEnabled = graph.browsers.canSwap()
        binding.transferWhat.isVisible = m.setup.items.isNotEmpty()
        val changedPair = binding.transferItems.tag != null && binding.transferItems.tag != m.setup.pair
        binding.transferItems.tag = m.setup.pair
        binding.transferFile.isVisible = m.route.target?.canBeTarget == true
        drawItems(m)
        drawImpossible(m)
        drawChecks(m)
        drawStart(m.setup)
        if (changedPair) Motion.enter(listOf(binding.transferItems, binding.transferChecks), riseDp = 12f)
    }

    private fun browser(row: RowView, browser: InstalledBrowser?, label: Int, description: Int) {
        row.title = browser?.label ?: getString(R.string.home_choose)
        row.text = getString(label)
        row.contentDescription = getString(description, row.title)
        if (browser != null) row.setBrowser(browser.icon)
        else row.setIcon(R.drawable.sym_add, KitShape.COOKIE_4, Tone.NEUTRAL)
    }

    private fun drawItems(m: Model) {
        val shown = m.setup.items.associateBy { it.category }
        for (category in TransferCategory.entries) {
            val item = shown[category]
            val row = rowFor(binding.transferItems, category, create = item != null) ?: continue
            row.isVisible = item != null
            if (item != null) drawItem(row, item, m)
        }
    }

    private fun drawItem(row: RowView, item: SetupItem, m: Model) {
        val look = CategoryLook.of(item.category)
        val source = m.route.source?.label.orEmpty()
        row.title = getString(look.label)
        row.isEnabled = item.available
        val main = when {
            item.category == TransferCategory.FIREFOX_ACCOUNT -> when {
                m.preflight.account == null -> getString(look.hint)
                !item.available -> getString(R.string.account_none)
                else -> m.preflight.account.email?.takeIf { it.isNotBlank() } ?: getString(R.string.account_somebody)
            }
            item.category == TransferCategory.PASSWORDS && m.preflight.passwordsAtGoogle -> getString(R.string.pwfile_google)
            item.count == 0L -> getString(R.string.cat_none, source)
            item.count > 0 -> look.count(requireContext(), item.count)
            else -> getString(look.hint)
        }
        val limit = if (item.available) ReasonText.limit(requireContext(), item.capability) else null
        // A limit is more useful than the general hint, but never replaces a count.
        val generic = main == getString(look.hint)
        row.text = if (limit == null) main else if (generic) limit else main + "\n" + limit
        // An item that stays behind loses its colour.
        if (item.moves) row.setIcon(look) else row.setIcon(look.icon, look.shape, Tone.NEUTRAL)

        if (item.category == TransferCategory.EXTENSIONS) return drawExtensions(row, item)
        row.setToggle(item.moves) { on -> switch(item.category, on) }
    }

    private fun drawExtensions(row: RowView, item: SetupItem) {
        row.trailing = RowView.Trailing.CHEVRON
        row.value = when {
            item.count <= 0 -> null
            !item.on -> getString(R.string.haptic_off)
            else -> getString(R.string.value_of, item.selected.toString(), item.count.toString())
        }
        row.setAction { shell.push(ExtensionsFragment()) }
    }

    private fun drawImpossible(m: Model) {
        val shown = m.setup.impossible.associateBy(CategoryCapability::category)
        binding.transferOutTitle.isVisible = shown.isNotEmpty()
        binding.transferOut.isVisible = shown.isNotEmpty()
        for (category in TransferCategory.entries) {
            val capability = shown[category]
            val row = rowFor(binding.transferOut, category, create = capability != null) ?: continue
            row.isVisible = capability != null
            if (capability == null) continue
            val look = CategoryLook.of(category)
            row.setIcon(look.icon, KitShape.CIRCLE, Tone.NEUTRAL)
            row.title = getString(look.label)
            row.text = ReasonText.impossible(
                requireContext(), capability, m.route.source?.label.orEmpty(), m.route.target?.label.orEmpty()
            )
        }
    }

    private fun drawChecks(m: Model) {
        val source = m.route.source
        val target = m.route.target
        val ready = m.setup.pair.isNotEmpty()
        binding.transferChecksTitle.isVisible = ready
        binding.transferChecks.isVisible = ready
        if (!ready || source == null || target == null) return
        check(
            binding.checkAccess, ok = if (m.access.checking) null else m.access.ready,
            icon = if (m.access.ready) R.drawable.sym_verified_user else R.drawable.sym_gpp_maybe,
            text = getString(
                when {
                    m.access.checking -> R.string.check_waiting
                    m.access.ready -> R.string.check_access_ok
                    else -> R.string.check_access_no
                }
            )
        )
        binding.checkAccess.trailing = if (m.access.ready) RowView.Trailing.NONE else RowView.Trailing.CHEVRON
        binding.checkAccess.setAction { AccessSheet().open(childFragmentManager) }
        drawProfiles(m, source, target)
        drawBackup(m, target)
        check(
            binding.checkClose, ok = true, icon = R.drawable.sym_block,
            text = getString(R.string.check_close_text), quiet = true
        )
    }

    private fun drawProfiles(m: Model, source: InstalledBrowser, target: InstalledBrowser) {
        val known = m.preflight.takeIf { it.key == m.setup.pair }
        val from = known?.sourceReady
        val to = known?.targetReady
        val both = from == true && to == true
        // One quiet line when all is well, one line per problem when not.
        binding.checkProfiles.isVisible = m.access.ready && (both || from == null || to == null)
        binding.checkProfiles.title =
            getString(if (both) R.string.check_profiles else R.string.transfer_checking)
        check(
            binding.checkProfiles, ok = if (both) true else null, icon = R.drawable.sym_person,
            text = if (both) getString(R.string.check_profiles_text, source.label, target.label) else null
        )
        profileProblem(binding.checkSource, source, missing = from == false, R.string.check_profile_empty)
        profileProblem(binding.checkTarget, target, missing = to == false, R.string.check_profile_missing)
    }

    private fun profileProblem(row: RowView, browser: InstalledBrowser, missing: Boolean, text: Int) {
        row.isVisible = missing
        if (!missing) return
        row.setBrowser(browser.icon)
        row.title = browser.label
        row.text = getString(text)
        row.trailing = RowView.Trailing.EXTERNAL
        row.setAction { if (!openApp(browser.packageName)) shell.message(getString(R.string.picker_missing)) }
    }

    private fun drawBackup(m: Model, target: InstalledBrowser) {
        val p = m.preflight.takeIf { it.key == m.setup.pair }
        val needed = p?.backupBytes ?: -1
        val free = p?.freeBytes ?: -1
        val low = p?.spaceTooLow == true
        val context = requireContext()
        check(
            binding.checkBackup, ok = !low, icon = R.drawable.sym_archive,
            text = when {
                low -> getString(
                    R.string.check_backup_low, context.formatSize(p?.spaceNeeded ?: 0), context.formatSize(free)
                )
                needed >= 0 && free >= 0 ->
                    getString(R.string.check_backup_text, context.formatSize(needed), context.formatSize(free))
                else -> getString(R.string.check_backup_plain, target.label)
            }
        )
    }

    /** [ok] null = still checking. */
    private fun check(row: RowView, ok: Boolean?, icon: Int, text: String?, quiet: Boolean = false) {
        row.text = text
        when (ok) {
            null -> row.setIcon(R.drawable.sym_pending, KitShape.CIRCLE, Tone.NEUTRAL)
            true -> row.setIcon(icon, KitShape.CIRCLE, if (quiet) Tone.NEUTRAL else Tone.MALACHITE)
            false -> row.setIcon(icon, KitShape.SOFT_BOOM, Tone.CITRINE)
        }
    }

    private fun drawStart(setup: TransferSetup) {
        val block = setup.block
        val source = model?.route?.source?.label.orEmpty()
        val hint = when (block) {
            null -> null
            StartBlock.BUSY -> getString(R.string.transfer_busy)
            StartBlock.PAIR -> getString(R.string.transfer_need_pair)
            StartBlock.ACCESS -> getString(R.string.transfer_need_access)
            StartBlock.CHECKING -> getString(R.string.transfer_checking)
            StartBlock.SOURCE_EMPTY -> getString(R.string.transfer_need_source, source)
            StartBlock.SPACE -> getString(R.string.transfer_need_space)
            StartBlock.ITEMS -> getString(R.string.transfer_need_item)
        }
        binding.transferHint.text = hint
        Motion.show(binding.transferHint, hint != null)
        binding.transferStart.isEnabled = block == null
        binding.transferSlide.isEnabled = block == null
    }

    /** Rows are created once and then only updated, so switches can animate. */
    private fun rowFor(group: GroupLayout, category: TransferCategory, create: Boolean): RowView? {
        group.children.firstOrNull { it.tag == category }?.let { return it as RowView }
        if (!create) return null
        val row = RowView(requireContext())
        row.tag = category
        val index = group.children.count { (it.tag as TransferCategory) < category }
        group.addView(row, index, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    // ---------------------------------------------------------------- actions

    private fun switch(category: TransferCategory, on: Boolean) {
        if (category != TransferCategory.PASSWORDS) return graph.selection.set(category, on)
        if (!on) return graph.selection.forbidPasswords()
        ConfirmSheet.open(
            this, KEY_PASSWORDS,
            ConfirmSheet.Spec(
                title = getString(R.string.pw_title),
                text = getString(R.string.pw_text, model?.route?.target?.label.orEmpty()),
                yes = getString(R.string.pw_yes),
                no = getString(R.string.pw_no),
                icon = R.drawable.sym_key,
                shape = KitShape.GEM,
                tone = Tone.AMETHYST
            )
        )
    }

    private fun confirmOwner() {
        val keyguard = requireContext().getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val ask = keyguard?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(
            getString(R.string.pw_lock_title), getString(R.string.pw_lock_text)
        )
        // A phone without a lock has nothing to ask for.
        if (ask == null) return allowPasswords()
        runCatching { ownerCheck.launch(ask) }.onFailure { allowPasswords() }
    }

    private fun allowPasswords() {
        val pair = model?.setup?.pair.orEmpty()
        if (pair.isNotEmpty()) graph.selection.allowPasswords(pair)
    }

    // ---- Passwords from a file ----------------------------------------------------

    private fun openPasswordFile() {
        val m = model ?: return
        when {
            graph.transfers.isBusy -> shell.message(getString(R.string.transfer_busy))
            !m.access.ready -> AccessSheet().open(childFragmentManager)
            else -> runCatching { pickFile.launch(PASSWORD_FILE_TYPES) }
                .onFailure { shell.message(getString(R.string.pwfile_empty)) }
        }
    }

    private fun askAboutFile(uri: Uri) {
        val target = model?.route?.target ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val found = graph.passwordFiles.load(requireContext().contentResolver, uri)
            if (!isBound) return@launch
            if (found == 0) return@launch shell.message(getString(R.string.pwfile_empty))
            val count = CategoryLook.of(TransferCategory.PASSWORDS).count(requireContext(), found.toLong())
            ConfirmSheet.open(
                this@TransferFragment, KEY_FILE,
                ConfirmSheet.Spec(
                    title = getString(R.string.pwfile_ask, count, target.label),
                    text = getString(R.string.pwfile_ask_text, target.label),
                    yes = getString(R.string.pwfile_yes),
                    no = getString(R.string.action_cancel),
                    icon = R.drawable.sym_key,
                    shape = KitShape.GEM,
                    tone = Tone.AMETHYST
                )
            )
        }
    }

    private fun addFromFile() {
        val target = model?.route?.target ?: return
        shell.start(
            TransferRequest(
                source = BrowserRef(PasswordFiles.SOURCE, getString(R.string.pwfile_name), EngineKind.UNKNOWN),
                target = target.toRef(),
                options = MigrationOptions(
                    setOf(TransferCategory.PASSWORDS), fullBackupHash = graph.settings.get(SettingsSchema.BACKUP_CHECK)
                )
            )
        )
    }

    private fun swap() {
        val ok = graph.browsers.swap()
        Haptics.play(binding.transferSwap, if (ok) Haptics.Event.SELECT else Haptics.Event.REJECT)
        if (ok && Motion.enabled(requireContext())) {
            binding.transferSwap.animate().rotationBy(180f).setDuration(Motion.ENTER)
                .setInterpolator(Motion.EMPHASIZED).start()
        }
    }

    private fun start() {
        val m = model ?: return
        val source = m.route.source ?: return
        val target = m.route.target ?: return
        if (m.setup.block != null) {
            Haptics.play(binding.transferStart, Haptics.Event.REJECT)
            binding.transferSlide.reset()
            return
        }
        if (binding.transferStart.isVisible) Haptics.play(binding.transferStart, Haptics.Event.CONFIRM)
        val checkEveryFile = graph.settings.get(SettingsSchema.BACKUP_CHECK)
        shell.start(TransferSetup.request(source.toRef(), target.toRef(), m.setup, m.selection, m.preflight, checkEveryFile))
        // The Run screen covers this one; make the knob ready for next time.
        binding.transferSlide.postDelayed({ if (isBound) binding.transferSlide.reset() }, 600)
    }

    private companion object {
        const val KEY_PASSWORDS = "passwords"
        const val KEY_FILE = "password_file"

        /** Storage apps disagree about the type of a CSV file. */
        val PASSWORD_FILE_TYPES = arrayOf(
            "text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream"
        )
    }
}

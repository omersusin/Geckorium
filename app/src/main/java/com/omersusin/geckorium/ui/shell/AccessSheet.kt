package com.omersusin.geckorium.ui.shell

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.databinding.SheetAccessBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.root.RootHelper.AccessMode
import com.omersusin.geckorium.transfer.AccessState
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.kit.collect
import com.omersusin.geckorium.ui.openApp

/** Explains why access is needed, shows what was found and asks for it. */
class AccessSheet : KitSheet<SheetAccessBinding>(SheetAccessBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val access = requireContext().graph.access
        title = getString(R.string.access_title)
        text = getString(R.string.access_text)
        frame.sheetIcon.isVisible = true
        binding.accessAsk.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            access.request { if (view.isAttachedToWindow) showDenied() }
        }
        binding.accessOpenShizuku.setOnClickListener { openApp(SHIZUKU) }
        collect(access.state) { render(it) }
    }

    private fun render(state: AccessState) {
        val (text, icon) = when (state.mode) {
            null -> R.string.access_pill_checking to R.drawable.sym_pending
            AccessMode.SU_ROOT -> R.string.access_state_root to R.drawable.sym_verified_user
            AccessMode.SHIZUKU_ROOT -> R.string.access_state_shizuku to R.drawable.sym_verified_user
            AccessMode.SHIZUKU_NO_PERMISSION ->
                R.string.access_state_permission to R.drawable.sym_shield_lock
            AccessMode.SHIZUKU_ADB -> R.string.access_state_adb to R.drawable.sym_gpp_maybe
            AccessMode.NONE -> R.string.access_state_none to R.drawable.sym_gpp_maybe
        }
        frame.sheetIcon.set(
            icon,
            if (state.ready) KitShape.SUNNY else KitShape.COOKIE_4,
            if (state.ready) Tone.MALACHITE else Tone.CITRINE,
            animate = true
        )
        binding.accessState.setText(text)
        binding.accessAsk.isEnabled = !state.checking
        binding.accessAsk.setText(if (state.ready) R.string.access_recheck else R.string.access_ask)
        // Shizuku has to be started as root in its own app; we cannot do that.
        binding.accessOpenShizuku.isVisible = state.shizukuInstalled && !state.ready && !state.checking
    }

    private fun showDenied() {
        Haptics.play(binding.root, Haptics.Event.REJECT)
        binding.accessState.setText(R.string.access_denied)
    }

    private companion object {
        const val SHIZUKU = "moe.shizuku.privileged.api"
    }
}

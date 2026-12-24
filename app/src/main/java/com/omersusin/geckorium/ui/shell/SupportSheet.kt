package com.omersusin.geckorium.ui.shell

import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.core.SupportPromptStore
import com.omersusin.geckorium.databinding.SheetSupportBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.kit.KitShape
import com.omersusin.geckorium.ui.kit.Tone
import com.omersusin.geckorium.ui.openLink
import com.omersusin.geckorium.ui.shareText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A short note after the third successful transfer. Never blocks anything. */
class SupportSheet : KitSheet<SheetSupportBinding>(SheetSupportBinding::inflate) {

    private var never = false

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        frame.sheetIcon.isVisible = true
        frame.sheetIcon.set(R.drawable.sym_favorite, KitShape.HEART, Tone.RHODONITE)
        title = getString(R.string.support_prompt_title)
        text = getString(R.string.support_prompt_body)
        binding.supportHub.setOnClickListener { leave { openLink(SupportLinks.SUPPORT_HUB_GECKORIUM) } }
        binding.supportStar.setAction { leave { openLink(SupportLinks.GITHUB_REPO) } }
        binding.supportShare.setAction {
            leave { shareText(getString(R.string.support_prompt_share_text), getString(R.string.support_prompt_share)) }
        }
        binding.supportContribute.setAction { leave { openLink(SupportLinks.CONTRIBUTING) } }
        binding.supportTelegram.setAction { leave { openLink(SupportLinks.TELEGRAM_GROUP) } }
        binding.supportLater.setOnClickListener { dismiss() }
        binding.supportNever.setOnClickListener {
            never = true
            dismiss()
        }
    }

    private fun leave(action: () -> Unit) {
        action()
        dismiss()
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        // Rotation also dismisses the dialog; that is not an answer.
        if (activity?.isChangingConfigurations != false) return
        val app = requireContext().applicationContext
        val now = System.currentTimeMillis()
        val forever = never
        app.graph.scope.launch(Dispatchers.IO) {
            runCatching {
                if (forever) SupportPromptStore.recordDontShowAgain(app, now)
                else SupportPromptStore.recordSnooze(app, now)
            }
        }
    }
}

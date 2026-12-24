package com.omersusin.geckorium.ui.settings

import android.os.Bundle
import android.view.View
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.SupportLinks
import com.omersusin.geckorium.databinding.SheetDeveloperBinding
import com.omersusin.geckorium.ui.kit.KitSheet
import com.omersusin.geckorium.ui.openLink

/** Public profiles of the developer. The links live in SupportLinks. */
class DeveloperSheet : KitSheet<SheetDeveloperBinding>(SheetDeveloperBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        title = getString(R.string.set_developer)
        binding.developerGithub.setAction { openLink(SupportLinks.DEVELOPER_GITHUB) }
        binding.developerInstagram.setAction { openLink(SupportLinks.DEVELOPER_INSTAGRAM) }
        binding.developerX.setAction { openLink(SupportLinks.DEVELOPER_X) }
        binding.developerTelegram.setAction { openLink(SupportLinks.DEVELOPER_TELEGRAM) }
    }
}

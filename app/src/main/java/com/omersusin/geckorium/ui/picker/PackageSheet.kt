package com.omersusin.geckorium.ui.picker

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.PackageValidator
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.databinding.SheetPackageBinding
import com.omersusin.geckorium.graph
import com.omersusin.geckorium.transfer.PickError
import com.omersusin.geckorium.transfer.Role
import com.omersusin.geckorium.ui.kit.Haptics
import com.omersusin.geckorium.ui.kit.KitSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Adds a browser that Android did not report as one, by its package name. */
class PackageSheet : KitSheet<SheetPackageBinding>(SheetPackageBinding::inflate) {

    private val role get() = Role.entries[requireArguments().getInt("role")]

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        title = getString(R.string.picker_other)
        text = getString(R.string.picker_other_text)
        binding.packageInput.doAfterTextChanged { binding.packageField.error = null }
        binding.packageInput.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) add() }
        }
        binding.packageAdd.setOnClickListener { add() }
        // The sheet sits above the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, ime + v.resources.getDimensionPixelSize(R.dimen.screen_margin))
            insets
        }
        binding.packageInput.requestFocus()
    }

    private fun add() {
        val name = binding.packageInput.text?.toString()?.trim().orEmpty()
        if (!PackageValidator.isValid(name)) return fail(R.string.picker_bad_name)
        val app = requireContext().applicationContext
        val side = role
        binding.packageAdd.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) { BrowserCatalog.isInstalled(app, name) }
            // As a source, an app with a plain WebView is allowed too.
            val found = if (!installed) null else withContext(Dispatchers.IO) {
                BrowserCatalog.findByPackage(app, name, includeGenericWebView = side == Role.SOURCE)
            }
            binding.packageAdd.isEnabled = true
            when {
                !installed -> fail(R.string.picker_missing)
                found == null || found.engine == EngineKind.UNKNOWN -> fail(R.string.picker_not_browser)
                else -> {
                    val error = app.graph.browsers.choose(side, found)
                    if (error != null) fail(message(error))
                    else {
                        Haptics.play(binding.root, Haptics.Event.CONFIRM)
                        dismiss()
                    }
                }
            }
        }
    }

    private fun fail(@StringRes text: Int) {
        Haptics.play(binding.root, Haptics.Event.REJECT)
        binding.packageField.error = getString(text)
    }

    companion object {
        fun open(manager: FragmentManager, role: Role) =
            PackageSheet().apply { arguments = bundleOf("role" to role.ordinal) }.open(manager)

        @StringRes
        fun message(error: PickError): Int = when (error) {
            PickError.SAME_BROWSER -> R.string.picker_same
            PickError.NOT_A_TARGET -> R.string.picker_no_target
            PickError.UNSUPPORTED -> R.string.picker_not_browser
        }
    }
}

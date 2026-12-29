package com.omersusin.geckorium.ui.kit

import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import com.omersusin.geckorium.databinding.SheetInputBinding

/** Asks for one line of text. Answers with `text`, or with nothing when it was closed. */
class InputSheet : KitSheet<SheetInputBinding>(SheetInputBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        title = args.getString("title").orEmpty()
        text = args.getString("text")
        binding.inputField.hint = args.getString("hint")
        binding.inputField.error = args.getString("error")
        binding.inputText.inputType =
            if (args.getBoolean("password")) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        binding.inputDone.text = args.getString("yes")
        binding.inputDone.isEnabled = !binding.inputText.text.isNullOrBlank()
        binding.inputText.doAfterTextChanged {
            binding.inputField.error = null
            binding.inputDone.isEnabled = !it.isNullOrBlank()
        }
        binding.inputText.setOnEditorActionListener { _, action, _ -> (action == EditorInfo.IME_ACTION_DONE).also { if (it) done() } }
        binding.inputDone.setOnClickListener { done() }
        // The window of the sheet already gets smaller for the keyboard. Padding for it would count twice.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        binding.inputText.requestFocus()
    }

    private fun done() {
        val value = binding.inputText.text?.toString()?.trim().orEmpty()
        if (value.isNotEmpty()) answer(requireArguments().getString("key").orEmpty(), "text" to value)
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        parentFragmentManager.setFragmentResult(requireArguments().getString("key").orEmpty(), bundleOf())
    }

    data class Spec(
        val title: String,
        val text: String,
        val hint: String,
        val yes: String,
        val error: String? = null,
        /** The text is shown, but the keyboard does not learn it. */
        val password: Boolean = false
    )

    companion object {
        fun open(owner: Fragment, key: String, spec: Spec) = InputSheet().apply {
            arguments = bundleOf(
                "key" to key, "title" to spec.title, "text" to spec.text, "hint" to spec.hint, "yes" to spec.yes,
                "error" to spec.error, "password" to spec.password
            )
        }.open(owner.childFragmentManager)
    }
}

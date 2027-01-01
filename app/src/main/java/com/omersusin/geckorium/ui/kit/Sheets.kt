package com.omersusin.geckorium.ui.kit

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.viewbinding.ViewBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.omersusin.geckorium.databinding.SheetChoiceBinding
import com.omersusin.geckorium.databinding.SheetConfirmBinding
import com.omersusin.geckorium.databinding.SheetFrameBinding

/**
 * Base of every bottom sheet: handle, title, text and your content below.
 *
 * Sheets are fragments with arguments, so they survive rotation. They never
 * hold a listener; they answer with [answer] and the caller listens with
 * [onSheet].
 */
abstract class KitSheet<B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup?, Boolean) -> B
) : BottomSheetDialogFragment() {

    private var frameBinding: SheetFrameBinding? = null
    private var content: B? = null
    protected val frame: SheetFrameBinding get() = checkNotNull(frameBinding)
    protected val binding: B get() = checkNotNull(content)

    protected var title: CharSequence
        get() = frame.sheetTitle.text
        set(value) {
            frame.sheetTitle.text = value
            frame.sheetTitle.isVisible = value.isNotBlank()
        }

    protected var text: CharSequence?
        get() = frame.sheetText.text
        set(value) {
            frame.sheetText.text = value
            frame.sheetText.isVisible = !value.isNullOrBlank()
        }

    final override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val outer = SheetFrameBinding.inflate(inflater, container, false)
        frameBinding = outer
        content = inflate(inflater, outer.sheetContent, true)
        return outer.root
    }

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        frameBinding = null
        content = null
    }

    /** Sends the result to the owner and closes the sheet. */
    protected fun answer(key: String, vararg values: Pair<String, Any?>) {
        parentFragmentManager.setFragmentResult(key, bundleOf(*values))
        dismiss()
    }

    /** Ignores a second tap that would open the same sheet twice. */
    fun open(manager: FragmentManager) {
        val tag = javaClass.name
        if (manager.isStateSaved || manager.findFragmentByTag(tag) != null) return
        show(manager, tag)
    }
}

/** Listens for the answer of a sheet that was opened with childFragmentManager. */
fun Fragment.onSheet(key: String, block: (Bundle) -> Unit) {
    childFragmentManager.setFragmentResultListener(key, viewLifecycleOwner) { _, bundle -> block(bundle) }
}

/** One of several options. Answers with `index`. */
class ChoiceSheet : KitSheet<SheetChoiceBinding>(SheetChoiceBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        title = args.getString("title").orEmpty()
        val selected = args.getInt("selected")
        args.getStringArray("labels").orEmpty().forEachIndexed { index, label ->
            val row = RowView(requireContext())
            row.title = label
            row.isSelected = index == selected
            row.trailing = if (index == selected) RowView.Trailing.CHECK else RowView.Trailing.NONE
            row.setAction { answer(args.getString("key").orEmpty(), "index" to index) }
            binding.choices.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    companion object {
        fun open(owner: Fragment, key: String, title: String, labels: List<String>, selected: Int) {
            ChoiceSheet().apply {
                arguments = bundleOf(
                    "key" to key, "title" to title, "labels" to labels.toTypedArray(), "selected" to selected
                )
            }.open(owner.childFragmentManager)
        }
    }
}

/**
 * Asks before something that cannot be undone or needs consent. Answers with
 * `yes` = true or false. Closing the sheet counts as "no".
 */
class ConfirmSheet : KitSheet<SheetConfirmBinding>(SheetConfirmBinding::inflate) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        val key = args.getString("key").orEmpty()
        title = args.getString("title").orEmpty()
        text = args.getString("text")
        val danger = args.getBoolean("danger")
        frame.sheetIcon.isVisible = true
        frame.sheetIcon.set(
            args.getInt("icon"),
            if (danger) Tone.DANGER else Tone.of(args.getInt("tone"))
        )
        val yes = if (danger) binding.confirmDanger else binding.confirmYes
        yes.isVisible = true
        yes.text = args.getString("yes")
        yes.setOnClickListener {
            Haptics.play(it, Haptics.Event.CONFIRM)
            answer(key, "yes" to true, "extra" to args.getString("extra"))
        }
        binding.confirmNo.text = args.getString("no")
        binding.confirmNo.setOnClickListener { answer(key, "yes" to false, "extra" to args.getString("extra")) }
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        val args = requireArguments()
        parentFragmentManager.setFragmentResult(
            args.getString("key").orEmpty(), bundleOf("yes" to false, "extra" to args.getString("extra"))
        )
    }

    /** What the sheet shows. [extra] comes back unchanged with the answer. */
    data class Spec(
        val title: String,
        val text: String,
        val yes: String,
        val no: String,
        @DrawableRes val icon: Int,
        val tone: Tone = Tone.NEUTRAL,
        val danger: Boolean = false,
        val extra: String? = null
    )

    companion object {
        fun open(owner: Fragment, key: String, spec: Spec) = open(owner.childFragmentManager, key, spec)

        /** The question does not make sense any more, for example because the work has ended. */
        fun close(owner: Fragment, key: String) {
            val open = owner.childFragmentManager.findFragmentByTag(ConfirmSheet::class.java.name) as? ConfirmSheet ?: return
            if (open.arguments?.getString("key") == key) open.dismissAllowingStateLoss()
        }

        fun open(manager: FragmentManager, key: String, spec: Spec) {
            ConfirmSheet().apply {
                arguments = bundleOf(
                    "key" to key, "title" to spec.title, "text" to spec.text, "yes" to spec.yes,
                    "no" to spec.no, "icon" to spec.icon,
                    "tone" to spec.tone.ordinal, "danger" to spec.danger, "extra" to spec.extra
                )
            }.open(manager)
        }
    }
}

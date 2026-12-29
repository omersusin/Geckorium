package com.omersusin.geckorium.ui.device

import android.content.Context
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.parcel.ParcelException
import com.omersusin.geckorium.databinding.PartCodeBinding
import com.omersusin.geckorium.transfer.LinkProblem
import com.omersusin.geckorium.ui.formatSize
import androidx.core.view.isVisible

/** Words that the screens for sending and receiving share. */
internal object DeviceText {

    fun problem(problem: LinkProblem): Int = when (problem) {
        LinkProblem.NOT_TRUSTED -> R.string.link_not_trusted
        LinkProblem.NEWER_VERSION -> R.string.link_newer
        LinkProblem.REFUSED -> R.string.link_refused
        LinkProblem.TIMEOUT -> R.string.link_timeout
        LinkProblem.LOST -> R.string.link_lost
        LinkProblem.BAD_ADDRESS -> R.string.link_bad_address
        LinkProblem.FILE -> R.string.link_file
    }

    fun file(reason: ParcelException.Reason): Int = when (reason) {
        ParcelException.Reason.NOT_A_PARCEL -> R.string.parcel_not
        ParcelException.Reason.NEWER_VERSION -> R.string.parcel_newer
        ParcelException.Reason.DAMAGED -> R.string.parcel_damaged
        ParcelException.Reason.WRONG_PASSWORD -> R.string.parcel_password
        ParcelException.Reason.TOO_BIG -> R.string.parcel_big
    }

    /** Two groups of three are easier to compare. */
    fun digits(code: String): String = code.chunked(3).joinToString(" ")

    fun size(context: Context, bytes: Long): String = context.formatSize(bytes)
}

/**
 * The panel with the code. Without a code the devices still talk, with [moving]
 * something is on its way. The code stays while the other person may still compare it.
 */
internal fun PartCodeBinding.show(title: String, code: String, text: String, moving: Boolean, showCode: Boolean = !moving) {
    root.isVisible = true
    codeTitle.text = title
    codeDigits.isVisible = code.isNotEmpty() && showCode
    val digits = DeviceText.digits(code)
    if (codeDigits.text.toString() != digits) {
        codeDigits.text = digits
        // TalkBack reads single digits, not a number of thousands.
        codeDigits.contentDescription = code.toList().joinToString(" ")
    }
    codeText.text = text
    codeText.isVisible = text.isNotEmpty()
    val busy = moving || code.isEmpty()
    if (busy && !codeTrack.isVisible) codeTrack.showBusy()
    codeTrack.isVisible = busy
}

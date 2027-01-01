package com.omersusin.geckorium.ui.kit

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.omersusin.geckorium.R

/**
 * Asks with the phone's own lock screen who wants the passwords. Create it as a
 * field of the fragment, Android has to know it before the screen starts.
 */
class OwnerCheck(private val fragment: Fragment, private val onAnswer: (Boolean) -> Unit) {

    private val launcher = fragment.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onAnswer(it.resultCode == Activity.RESULT_OK)
    }

    fun ask() {
        val keyguard = fragment.requireContext().getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val ask = keyguard?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(
            fragment.getString(R.string.pw_lock_title), fragment.getString(R.string.pw_lock_text)
        )
        // A phone without a lock has nothing to ask for.
        if (ask == null) return onAnswer(true)
        runCatching { launcher.launch(ask) }.onFailure { onAnswer(true) }
    }
}

package com.omersusin.geckorium.ui.shell

import androidx.fragment.app.Fragment
import com.omersusin.geckorium.transfer.TransferRequest
import com.omersusin.geckorium.updater.UpdaterController

/** What a screen may ask from the Activity. Screens never touch it directly. */
interface Shell {
    /** Switches to a top-level tab, for example R.id.tab_transfer. */
    fun openTab(tabId: Int)

    /** Opens a full screen above the tabs and adds it to the back stack. */
    fun push(screen: Fragment)

    /** Closes the top screen. */
    fun pop()

    /** Short message at the bottom. Never for something the user must decide. */
    fun message(text: CharSequence)

    /** Asks for the notification permission once, then starts and shows progress. */
    fun start(request: TransferRequest)

    /** Restores a backup and shows progress. */
    fun restore(backupPath: String, targetPackage: String)

    /** Opens the Run screen for work that is running or just finished. */
    fun openRun()

    /** The user left the result. May show the support note, never more. */
    fun resultClosed(complete: Boolean)

    val updater: UpdaterController?
}

val Fragment.shell: Shell get() = requireActivity() as Shell

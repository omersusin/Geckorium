package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.GeckoriumApp
import com.omersusin.geckorium.root.RootHelper
import com.omersusin.geckorium.root.RootHelper.shellQuote

/** Opens another app for a moment and brings the user back to Geckorium. */
internal class ScreenPilot(private val context: Context) {

    private val visibility = (context.applicationContext as? GeckoriumApp)?.graph?.visibility
    private var wasHere = false

    suspend fun open(packageName: String) {
        wasHere = visibility?.isVisible == true
        val pkg = shellQuote(packageName)
        RootHelper.exec(
            "a=\$(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $pkg 2>/dev/null | tail -1); " +
                "case \"\$a\" in */*) am start -n \"\$a\" >/dev/null 2>&1 ;; " +
                "*) monkey -p $pkg -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 ;; esac"
        )
    }

    /** Shows a page in one browser. Returns false when the browser did not take it. */
    suspend fun openPages(packageName: String, urls: List<String>, first: Boolean): Int {
        if (first) wasHere = visibility?.isVisible == true
        val pkg = shellQuote(packageName)
        val commands = urls.mapIndexed { i, url ->
            // The first page starts the browser, and pages that come before it
            // is ready get lost. So only the first call waits.
            val wait = if (first && i == 0) "-W " else ""
            "am start $wait-a android.intent.action.VIEW -c android.intent.category.BROWSABLE " +
                "--user current -d ${shellQuote(url)} -p $pkg 2>&1 | grep -q '^Error' || echo OPENED; sleep 0.4"
        }
        return RootHelper.execMultiple(commands).stdout.lineSequence().count { it.trim() == "OPENED" }
    }

    /** The same start that a tap on our icon makes. It finds the open screen again. */
    suspend fun comeBack() {
        if (!wasHere) return
        val own = context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: return
        RootHelper.exec(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 " +
                "-n ${shellQuote(own.flattenToString())} >/dev/null 2>&1"
        )
    }
}

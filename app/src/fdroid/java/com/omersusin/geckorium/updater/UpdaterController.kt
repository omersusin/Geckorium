package com.omersusin.geckorium.updater

import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity

/**
 * F-Droid flavor updater facade: no network, installer, receiver, service,
 * updater UI resources or install permissions are compiled into this variant.
 */
class UpdaterController(@Suppress("UNUSED_PARAMETER") activity: AppCompatActivity) {
    fun attachSettings(container: ViewGroup) {
        container.removeAllViews()
    }

    fun detachSettings() = Unit

    fun onResume() = Unit

    fun onDestroy() = Unit
}

package com.omersusin.geckorium.core.extensions

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumExtensions
import com.omersusin.geckorium.core.portable.GeckoAddons
import com.omersusin.geckorium.core.portable.RootFiles

/** Lists the extensions of a browser. One small file per browser, so the Transfer screen can ask, too. */
class ExtensionReader(private val files: RootFiles) {

    suspend fun read(place: BrowserPlace): List<BrowserExtension> = when (place) {
        is BrowserPlace.Gecko -> gecko(place.profile)
        is BrowserPlace.Chromium -> chromium(place.profile)
    }

    suspend fun chromium(profile: ChromiumProfile): List<BrowserExtension> =
        ChromiumExtensions.list(files.pullText(profile.preferences)).map {
            BrowserExtension(it.id, BrowserExtension.cleanName(it.name, it.id), it.version, it.enabled)
        }

    suspend fun gecko(profile: GeckoProfile): List<BrowserExtension> =
        GeckoAddons.list(geckoRoot(profile)?.second).map {
            BrowserExtension(it.id, BrowserExtension.cleanName(it.name, it.id), it.version, it.active)
        }

    /**
     * The folder that really holds the add-ons, together with its extensions.json.
     * That is the profile. Early versions of this app put them one level higher in
     * some browsers, so that folder counts when the profile has none.
     */
    suspend fun geckoRoot(profile: GeckoProfile): Pair<String, String>? {
        for (folder in listOfNotNull(profile.profileDir, profile.filesDir).distinct()) {
            val json = files.pullText("$folder/${GeckoAddons.FILE}") ?: continue
            if (GeckoAddons.list(json).isNotEmpty()) return folder to json
        }
        return null
    }
}

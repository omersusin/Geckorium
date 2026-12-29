package com.omersusin.geckorium.core.portable

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRulesTest {

    @Test
    fun choicesOfAPersonMoveInFenix() {
        listOf(
            "pref_key_dark_theme", "pref_key_https_only_settings", "pref_key_toolbar_bottom",
            "pref_key_open_links_in_external_app", "pref_key_tracking_protection_custom_cookies",
            "pref_key_privacy_enable_global_privacy_control", "pref_key_accessibility_force_enable_zoom",
            "pref_key_enable_domain_autocomplete"
        ).forEach { assertTrue(it, FenixSettings.isChoice(it)) }
    }

    @Test
    fun idsCountersAndExperimentsStay() {
        listOf(
            "pref_key_telemetry", "pref_key_nimbus_experiments", "pref_key_times_app_opened", "pref_key_install_date",
            "pref_key_last_review_prompt_shown_time", "pref_key_fxa_signed_in", "pref_key_enable_compose_top_sites",
            "pref_key_some_new_feature", "pref_key_top_sites_provider_contile", "distribution_id"
        ).forEach { assertFalse(it, FenixSettings.isChoice(it)) }
    }

    @Test
    fun aValueThatNamesTheOldBrowserStays() {
        val xml = "<map>\n<string name=\"pref_key_x\">/data/data/org.old/files</string>\n" +
            "<string name=\"pref_key_y\">b</string>\n</map>"
        assertEquals(setOf("pref_key_y"), FenixSettings.choices(xml, "org.old").keys)
    }

    private val source = """{
        "intl":{"selected_languages":"tr,en"},
        "enable_do_not_track":true,
        "media":{"device_id_salt":"SECRET"},
        "google":{"services":{"signin_scoped_device_id":"SECRET"}},
        "profile":{
            "default_content_setting_values":{"notifications":2,"made_up":1},
            "content_settings":{"exceptions":{
                "notifications":{"https://a.example:443,*":{"setting":1},"https://b.example:443,*":{"setting":2}},
                "site_engagement":{"https://a.example:443,*":{"setting":{"rawScore":9}}}
            }}
        }
    }"""

    @Test
    fun chromiumTakesOverChoicesAndNothingElse() {
        val target = """{"profile":{"content_settings":{"exceptions":{"notifications":{
            "https://a.example:443,*":{"setting":2}}}}},"keep":1}"""
        val merge = ChromiumSettings.merge(target, source)
        val result = JSONObject(merge.text)
        assertEquals("tr,en", result.getJSONObject("intl").getString("selected_languages"))
        assertTrue(result.getBoolean("enable_do_not_track"))
        assertEquals(1, result.getInt("keep"))
        assertFalse(merge.text.contains("SECRET"))
        val profile = result.getJSONObject("profile")
        assertEquals(setOf("notifications"), profile.getJSONObject("default_content_setting_values").keySet())
        val kinds = profile.getJSONObject("content_settings").getJSONObject("exceptions")
        assertFalse(kinds.has("site_engagement"))
        val sites = kinds.getJSONObject("notifications")
        assertEquals("what the target knows stays", 2, sites.getJSONObject("https://a.example:443,*").getInt("setting"))
        assertEquals(2, sites.length())
        assertEquals("languages, do not track, one default, one site", 4, merge.changed)
    }

    @Test
    fun theSameSettingsTwiceChangeNothing() {
        val once = ChromiumSettings.merge("{}", source).text
        assertEquals(0, ChromiumSettings.merge(once, source).changed)
        assertEquals("{\"a\":1}", ChromiumSettings.merge("{\"a\":1}", null).text)
    }

    @Test
    fun flagsOfChromeNeverMove() {
        val xml = "<map>\n<boolean name=\"Chrome.Flags.CachedFlag.X\" value=\"true\" />\n" +
            "<int name=\"ui_theme_setting\" value=\"2\" />\n</map>"
        assertEquals(setOf("ui_theme_setting"), ChromiumSettings.androidChoices(xml).keys)
    }
}

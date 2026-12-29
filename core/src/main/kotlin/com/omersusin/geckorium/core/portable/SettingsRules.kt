package com.omersusin.geckorium.core.portable

import org.json.JSONException
import org.json.JSONObject

/**
 * Which settings are a person's choice and may move, and which describe one
 * installation and must stay: ids, counters, dates, experiments, sign-in state.
 * A copied id makes two browsers look like one to a server. A copied "already
 * shown" flag hides a screen that the user never saw.
 */
object FenixSettings {

    /** Contain a blocked word, but are real settings. */
    private val ALLOWED = listOf(
        "enable_domain_autocomplete", "enable_homepage_as_new_tab", "enable_search_shortcut_suggestions",
        "force_enable_zoom", "privacy_enable_global_privacy_control"
    )

    /** Checked against all 516 keys of Fenix 162 (preference_keys.xml). */
    private val BLOCKED = listOf(
        "enable_", "telemetry", "glean", "nimbus", "experiment", "rollout", "contile", "distribution", "utm_",
        "adjust_", "attributed", "referral", "growth", "first_week", "usage_ping", "crash", "rtamo", "marketing",
        "leakcanary", "survey", "_labs", "learn_", "count", "_time", "times_", "timestamp", "last_", "_sent", "opened",
        "shown", "displayed", "dismissed", "_date", "_version", "migrat", "complete", "onboarding", "banner", "cfr",
        "_size", "postponed", "prompt", "is_", "has_", "notice", "setup_", "_index", "accepted", "terms_",
        "should_show", "pending", "widget_ids", "widget_installed", "default_browser", "_location", "folder",
        "wallpaper", "override_", "debug", "settings_server", "gecko_logs", "profiler", "_process", "use_", "install",
        "feature_enabled", "_now", "manage_", "fxa", "account", "sync", "addons_", "wrexham", "pinned",
        "top_site_added", "restored", "power_sav", "project_id", "context_id", "review", "persistent", "ip_protection",
        "gpi", "vpn", "deleted_legacy", "deleted_report", "permissions_needed"
    )

    fun isChoice(key: String): Boolean = key.startsWith("pref_key_") &&
        (ALLOWED.any { it in key } || (!key.endsWith("_feature") && BLOCKED.none { it in key }))

    /** Entries of fenix_preferences.xml that may move. The values are whole elements, see [PrefsXml.entries]. */
    fun choices(xml: String?, sourcePackage: String): Map<String, String> =
        PrefsXml.entries(xml).filter { (key, element) -> isChoice(key) && sourcePackage !in element }

    /** What the sync engine of the Mozilla account should do. Moves only together with the account. */
    fun syncChoices(xml: String?): Map<String, String> = PrefsXml.entries(xml).filterKeys {
        it.startsWith("pref_key_sync_") && "debug" !in it && "device_name" !in it && "last" !in it
    }

    /** The search engine that the user picked, and the ones that they hid. */
    fun searchChoices(xml: String?): Map<String, String> =
        PrefsXml.entries(xml).filterKeys { it in SEARCH_CHOICES }

    private val SEARCH_CHOICES = setOf(
        "user_selected_search_engine_id", "user_selected_search_engine_name", "hidden_search_engines",
        "additional_search_engines", "disabled_search_engine_ids"
    )
}

object ChromiumSettings {

    /** Paths in the JSON file Preferences. Names from chrome/common/pref_names.h and the components. */
    private val CHOICES = listOf(
        "intl.selected_languages", "intl.accept_languages",
        "webkit.webprefs.font_scale_factor", "webkit.webprefs.force_enable_zoom", "webkit.webprefs.default_font_size",
        "webkit.webprefs.minimum_font_size", "webkit.webprefs.password_echo_enabled_physical",
        "webkit.webprefs.password_echo_enabled_touch",
        "credentials_enable_service", "credentials_enable_autosignin",
        "autofill.profile_enabled", "autofill.credit_card_enabled",
        "translate.enabled", "translate_blocked_languages", "translate_site_blocklist_with_time", "translate_whitelists",
        "translate_allowlists", "search.suggest_enabled", "net.network_prediction_options", "enable_do_not_track",
        "safebrowsing.enabled", "safebrowsing.enhanced", "https_only_mode_enabled", "https_first_balanced_mode_enabled",
        "homepage", "homepage_is_newtabpage", "browser.show_home_button",
        "profile.cookie_controls_mode", "profile.block_third_party_cookies"
    )
    private const val DEFAULT_PERMISSIONS = "profile.default_content_setting_values"
    private const val SITE_PERMISSIONS = "profile.content_settings.exceptions"

    /** Kinds of site settings that a person sets. The rest is bookkeeping of the browser. */
    private val PERMISSIONS = setOf(
        "ar", "auto_dark_content", "automatic_downloads", "background_sync", "bluetooth_guard", "bluetooth_scanning",
        "clipboard", "cookies", "geolocation", "hid_guard", "idle_detection", "images", "javascript",
        "javascript_jit", "media_stream_camera", "media_stream_mic", "midi", "midi_sysex", "mixed_script", "nfc",
        "notifications", "payment_handler", "popups", "protected_media_identifier", "request_desktop_site", "sensors",
        "serial_guard", "sound", "usb_guard", "vr"
    )

    /**
     * Preferences of the target with the choices of the source. Site permissions
     * are only added: what the target already knows about a site stays.
     */
    fun merge(target: String, source: String?): Merge {
        val from = parse(source) ?: return Merge(target, 0)
        val result = JSONObject(target)
        var changed = 0
        for (path in CHOICES) {
            val value = from.at(path) ?: continue
            if (result.at(path)?.toString() == value.toString()) continue
            result.putAt(path, value)
            changed++
        }
        (from.at(DEFAULT_PERMISSIONS) as? JSONObject)?.let { values ->
            for (kind in values.keys()) {
                val path = "$DEFAULT_PERMISSIONS.$kind"
                if (kind !in PERMISSIONS || result.at(path)?.toString() == values.get(kind).toString()) continue
                result.putAt(path, values.get(kind))
                changed++
            }
        }
        (from.at(SITE_PERMISSIONS) as? JSONObject)?.let { kinds ->
            for (kind in kinds.keys()) {
                val sites = kinds.optJSONObject(kind)?.takeIf { kind in PERMISSIONS } ?: continue
                val known = result.at("$SITE_PERMISSIONS.$kind") as? JSONObject ?: JSONObject()
                val missing = sites.keys().asSequence().filter { !known.has(it) && "extension" !in it }.toList()
                if (missing.isEmpty()) continue
                missing.forEach { known.put(it, sites.get(it)) }
                result.putAt("$SITE_PERMISSIONS.$kind", known)
                changed += missing.size
            }
        }
        return Merge(result.toString(), changed)
    }

    class Merge(val text: String, val changed: Int)

    /** Settings that the Android part of Chromium keeps in "<package>_preferences.xml". */
    private val ANDROID_CHOICES = setOf(
        "Chrome.Homepage.CustomGurl", "Chrome.Homepage.UseNTP", "homepage", "homepage_custom_uri",
        "homepage_partner_enabled", "ui_theme_setting", "Chrome.Toolbar.TopAnchored",
        "Chrome.Language.ApplicationOverrideLanguage"
    )

    fun androidChoices(xml: String?): Map<String, String> = PrefsXml.entries(xml).filterKeys { it in ANDROID_CHOICES }

    /** The value at a path like "a.b.c", or null. */
    private fun JSONObject.at(path: String): Any? {
        var node: Any? = this
        for (part in path.split('.')) node = (node as? JSONObject)?.opt(part)
        return node.takeIf { it != JSONObject.NULL }
    }

    private fun JSONObject.putAt(path: String, value: Any) {
        val parts = path.split('.')
        var node = this
        for (part in parts.dropLast(1)) {
            node = node.optJSONObject(part) ?: JSONObject().also { node.put(part, it) }
        }
        node.put(parts.last(), value)
    }

    private fun parse(json: String?): JSONObject? = try {
        json?.takeIf { it.isNotBlank() }?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }
}

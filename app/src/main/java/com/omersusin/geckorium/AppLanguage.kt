package com.omersusin.geckorium

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** Per-app language. The stored tag is "", "en" or "tr"; "" follows the system. */
object AppLanguage {

    fun frameworkTag(): String? {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return null
        return locales.toLanguageTags().substringBefore(',').substringBefore('-').ifBlank { null }
    }

    fun apply(tag: String?) {
        val wanted = tag?.trim().orEmpty()
        if (wanted == frameworkTag().orEmpty()) return
        AppCompatDelegate.setApplicationLocales(
            if (wanted.isEmpty()) LocaleListCompat.getEmptyLocaleList()
            else LocaleListCompat.forLanguageTags(wanted)
        )
    }
}

package com.omersusin.geckorium.core

/**
 * Pure, log-safe English wording for extension bridge outcomes. The Android
 * layer maps these stable phrases to localized strings; logs and reports keep
 * the English technical text.
 */
object ExtensionOutcomeMessages {

    fun installedWarning(
        imported: Int,
        noData: Boolean,
        failed: Boolean,
        warning: String?,
        existingPreserved: Int = 0
    ): String = when {
        noData -> "already installed in the target; no transferable settings data"

        failed -> "already installed in the target; settings could not be imported" +
            (warning?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")

        existingPreserved > 0 && imported > 0 ->
            "already installed in the target; imported $imported new setting(s); " +
                "preserved $existingPreserved existing target setting(s)"

        existingPreserved > 0 ->
            "already installed in the target; existing settings preserved; " +
                "no new settings imported"

        imported == 0 -> "already installed in the target; no settings values were converted"

        else -> listOfNotNull(
            "already installed in the target; settings imported in place",
            warning
        ).joinToString("; ")
    }

    fun unmatchedWarning(targetLabel: String): String =
        "no exact extension store match for $targetLabel; a store search page will open"

    fun lookupBlockedWarning(targetLabel: String): String =
        "store lookup was blocked for $targetLabel; open manual search to choose the extension"

    fun bridgeSummary(
        targetLabel: String,
        converted: Int,
        installed: Int,
        installedNoData: Int,
        crxCount: Int
    ): String =
        "Extension bridge: $converted extension(s) had settings converted; " +
            "$installed were already installed in $targetLabel " +
            "($installedNoData with no transferable settings); " +
            "$crxCount CRX file(s) were downloaded. Store pages open after the " +
            "tab restore; tap Add to $targetLabel for matching extensions."
}

package com.omersusin.geckorium.core

/**
 * Four selectable launcher icons. The component names are stable manifest
 * activity-alias entries; exactly one is enabled and targets MainActivity.
 */
enum class LauncherIcon(val id: String, val aliasComponent: String) {
    BRIDGE("bridge", "com.omersusin.geckorium.IconAliasBridge"),
    GECKOTAB("geckotab", "com.omersusin.geckorium.IconAliasGeckoTab"),
    DUALTONE("dualtone", "com.omersusin.geckorium.IconAliasDualTone"),
    MONOGRAM("monogram", "com.omersusin.geckorium.IconAliasMonogram");

    companion object {
        val DEFAULT = MONOGRAM

        fun fromId(raw: String?): LauncherIcon? {
            val normalized = raw?.trim()?.lowercase() ?: return null
            return values().firstOrNull { it.id == normalized }
        }

        fun normalize(raw: String?): LauncherIcon = fromId(raw) ?: DEFAULT
    }
}

data class LauncherIconAction(
    val icon: LauncherIcon,
    val enabled: Boolean
)

/**
 * Pure alias-switch planning so the critical ordering and recovery rules can
 * be unit tested without Android PackageManager or SQLite.
 */
object LauncherIconPlanner {

    /**
     * The enable action for the desired icon is always first, followed by
     * disable actions for every other currently enabled alias. A failure to
     * enable the target therefore never leaves the app without a launcher
     * entry and never disables the old icon first.
     */
    fun plan(
        currentEnabled: Map<LauncherIcon, Boolean>,
        desired: LauncherIcon
    ): List<LauncherIconAction> {
        val actions = ArrayList<LauncherIconAction>()
        if (currentEnabled[desired] != true) {
            actions.add(LauncherIconAction(desired, true))
        }
        for (icon in LauncherIcon.values()) {
            if (icon != desired && currentEnabled[icon] == true) {
                actions.add(LauncherIconAction(icon, false))
            }
        }
        return actions
    }

    fun isReconciled(
        currentEnabled: Map<LauncherIcon, Boolean>,
        desired: LauncherIcon
    ): Boolean = currentEnabled[desired] == true &&
        LauncherIcon.values().all { it == desired || currentEnabled[it] != true }
}

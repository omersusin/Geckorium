package com.omersusin.geckorium.core

/**
 * User-selectable parts of a migration.
 *
 * The backend always keeps a target backup; [copyFirefoxAccount] only applies
 * to Gecko -> Gecko transfers. Firefox release/beta keep the account state in
 * the plain-text `fxaAppState.xml` preference file. Nightly/debug builds use a
 * Keystore-bound store which cannot be moved between app UIDs.
 *
 * By default an item error is recorded and the rest of the items continue,
 * ending with a partial result. [failFast] rolls the target back on the first
 * item error instead. [fullBackupHash] stores and verifies per-file SHA-256
 * hashes in backup v2 manifests.
 */
data class MigrationOptions(
    val copyFirefoxAccount: Boolean = true,
    val includeHistory: Boolean = true,
    val includeBookmarks: Boolean = true,
    val includeCookies: Boolean = true,
    val includePasswords: Boolean = true,
    val includeExtensions: Boolean = true,
    val includeOpenTabs: Boolean = true,
    val failFast: Boolean = false,
    val fullBackupHash: Boolean = false,
    /** When false, sideloaded Gecko extensions need user approval in about:addons. */
    val enableGeckoSideloadedExtensions: Boolean = false,
    /** Null selects every eligible extension; non-null limits to these IDs. */
    val selectedExtensionIds: Set<String>? = null,
    /** Extension IDs explicitly removed from the selection. */
    val excludedExtensionIds: Set<String> = emptySet()
) {
    fun isExtensionSelected(extensionId: String): Boolean =
        (selectedExtensionIds == null || extensionId in selectedExtensionIds) &&
            extensionId !in excludedExtensionIds
}

package com.omersusin.geckorium.core

import com.omersusin.geckorium.root.RootHelper

/**
 * Reads only the small, non-secret account metadata needed by the UI.
 *
 * Firefox release/beta stores the Firefox Account state as plain XML in
 * `shared_prefs/fxaAppState.xml` (shared preference name `fxaAppState`, key
 * `fxaState`). Nightly/debug normally uses SecureAbove22Preferences and an
 * AndroidKeyStore key bound to the source UID.
 *
 * The account is still transferable: Release/Beta and some Nightly builds
 * keep the live state in plain-text `fxaAppState.xml`, while a Nightly build
 * may also have an encrypted state that the migration script unlocks under
 * the source UID. `secureOnly` therefore means "the live state exists only in
 * Keystore", not "cannot be copied". `secureFallback` means both a live
 * Keystore state and a plain-text fallback exist; the migration prefers the
 * live Keystore state and only uses the fallback if decryption fails.
 */
data class FirefoxAccountState(
    val found: Boolean = false,
    val email: String? = null,
    val secureOnly: Boolean = false,
    val secureFallback: Boolean = false,
    /** Plain-text shared_prefs XML the target can read, when one exists. */
    val plainFile: String? = null
) {
    val canTransfer: Boolean get() = found
}

object FirefoxAccountInspector {

    suspend fun inspect(packageName: String): FirefoxAccountState {
        val dataDir = findDataDir(packageName) ?: return FirefoxAccountState()
        val prefs = "$dataDir/shared_prefs"
        val secureCandidates = listOf(
            "$prefs/fxaStateAC_kp_post_m.xml",
            "$prefs/fxaStateAC.xml"
        )

        // fxaStatePrefAC only records that the channel uses a secure store;
        // it does not prove an account exists. The encrypted file is evidence
        // only when it actually contains a non-empty fxaState value. A 65-byte
        // file with an empty <string name="fxaState" /> is just a migration
        // marker, not an account.
        var hasSecure = false
        for (candidate in secureCandidates) {
            if (!BrowserPaths.exists(candidate)) continue
            val content = readFile(candidate)
            if (hasNonEmptyState(content)) {
                hasSecure = true
                break
            }
        }
        // Firefox Beta/Release read `fxaAppState.xml`. Nightly normally writes
        // the secure store, but it can leave the live plaintext state in
        // fxaAppState.xml or fxaStateAC_kp_pre_m.xml (with only empty secure
        // markers). Both have the same `fxaState` key, so both are usable.
        val candidates = listOf(
            "$prefs/fxaAppState.xml",
            "$prefs/fxaStateAC_kp_pre_m.xml"
        )
        var plainFile: String? = null
        var raw = ""
        for (candidate in candidates) {
            if (!BrowserPaths.exists(candidate)) continue
            val content = readFile(candidate)
            if (hasNonEmptyState(content)) {
                plainFile = candidate
                raw = content
                break
            }
        }

        if (plainFile == null && !hasSecure) {
            return FirefoxAccountState()
        }

        return FirefoxAccountState(
            found = true,
            email = extractEmail(raw),
            secureOnly = plainFile == null && hasSecure,
            // A plain-text copy is only a fallback when a real secure state
            // also exists. A Nightly build that stores the live state only in
            // fxaAppState.xml must be treated as a plain account, otherwise
            // the post-copy repair skips it and the UI shows a false warning.
            secureFallback = hasSecure && plainFile != null,
            plainFile = plainFile
        )
    }

    private suspend fun findDataDir(packageName: String): String? {
        val result = RootHelper.exec(
            """for p in "/data/data/${packageName}" "/data/user/0/${packageName}"; do
                [ -d "${'$'}p" ] && echo "${'$'}p" && exit 0
            done"""
        )
        return result.outputLines.firstOrNull { it.startsWith("/") }
    }

    private suspend fun readFile(path: String): String = try {
        RootHelper.exec("cat ${BrowserPaths.q(path)}").stdout
    } catch (_: Exception) {
        ""
    }

    /**
     * Require real content. An empty `<string name="fxaState" />` is what a
     * Nightly build leaves behind after moving the account into Keystore.
     */
    private fun hasNonEmptyState(content: String): Boolean =
        content.contains("name=\"fxaState\"") &&
            Regex("""name="fxaState"[^>]*>\s*[^<\s]""").containsMatchIn(content)

    private fun extractEmail(raw: String): String? {
        // Quotes may be XML-escaped depending on the platform's XmlSerializer.
        val normalized = raw
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&amp;", "&")
        val patterns = listOf(
            Regex("\"email\"\\s*:\\s*\"([^\"]+)\""),
            Regex("email=([^,\\s]+)")
        )
        return patterns.firstNotNullOfOrNull { regex ->
            regex.find(normalized)?.groupValues?.getOrNull(1)
                ?.takeIf { it.contains('@') }
        }
    }
}

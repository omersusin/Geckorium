package com.omersusin.geckorium.core

/**
 * Redaction for files that leave the app's private storage.
 *
 * Redaction for any user-approved log or report share. Geckorium itself keeps
 * logs, backups and reports in root-private storage; a copy only leaves the
 * app after an explicit user action. URLs must lose their query/fragment and
 * credentials before they are shown or shared.
 */
object Privacy {

    private val URL_RE = Regex("""(?i)\bhttps?://[^\s"'<>]+""")

    /** Email addresses are personal data even without a URL or key=value. */
    private val EMAIL_RE = Regex(
        """(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b"""
    )

    /** Shared-storage paths can contain user folder or file names. */
    private val STORAGE_PATH_RE = Regex(
        """(?i)(?:/storage/emulated/\d+|/sdcard)/[^\s"'<>]+"""
    )

    /** Headers or query keys that commonly carry session/auth material. */
    private val SENSITIVE_KEY_RE = Regex(
        "(?i)\\b(sxsrf|sca_esv|ei|ved|usg|gclid|fbclid|token|access_token|" +
            "refresh_token|id_token|auth|authorization|key|api_key|apikey|secret|" +
            "password|passwd|session|sessionid|sid|sig|signature|code|email)=" +
            "([^&\\s\"'<>]+)"
    )

    fun redact(text: String): String {
        var out = URL_RE.replace(text) { match ->
            reduceUrl(match.value)
        }
        out = SENSITIVE_KEY_RE.replace(out) { match ->
            "${match.groupValues[1]}=[redacted]"
        }
        out = EMAIL_RE.replace(out, "[email]")
        out = STORAGE_PATH_RE.replace(out, "[path]")
        return out
    }

    /**
     * Keep only the scheme and host. Paths on mobile sites often contain
     * account indexes or signed tokens (for example Gmail's /mail/u/...).
     */
    internal fun reduceUrl(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return "[url]"
        val scheme = url.substring(0, schemeEnd)
        val rest = url.substring(schemeEnd + 3)
        val authority = rest.substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        if (authority.isBlank()) return "$scheme://[redacted]"
        return "$scheme://$authority/[redacted]"
    }
}

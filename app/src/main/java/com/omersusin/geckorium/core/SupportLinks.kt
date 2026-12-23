package com.omersusin.geckorium.core

/**
 * Verified public destinations for Geckorium support, community and developer
 * links. Keep these centralized so Settings, the support prompt and tests all
 * point at the same owner-locked URLs.
 */
object SupportLinks {
    const val SUPPORT_HUB = "https://omersusin.github.io/support/"
    const val SUPPORT_HUB_GECKORIUM = "https://omersusin.github.io/support/?from=geckorium"
    const val GITHUB_REPO = "https://github.com/omersusin/Geckorium"
    const val GITHUB_ISSUES = "https://github.com/omersusin/Geckorium/issues"
    const val GITHUB_NEW_ISSUE = "https://github.com/omersusin/Geckorium/issues/new"
    const val CONTRIBUTING = "https://github.com/omersusin/Geckorium/blob/main/CONTRIBUTING.md"

    const val TELEGRAM_CHANNEL = "https://t.me/Geckorium"
    const val TELEGRAM_GROUP = "https://t.me/GeckoriumChat"

    const val DEVELOPER_GITHUB = "https://github.com/omersusin"
    const val DEVELOPER_INSTAGRAM = "https://www.instagram.com/omersusin/"
    const val DEVELOPER_X = "https://x.com/Omersusin"
    const val DEVELOPER_TELEGRAM = "https://t.me/OM3RSUSIN"

    const val SPONSORS = "https://github.com/sponsors/omersusin"
    const val BUY_ME_A_COFFEE = "https://buymeacoffee.com/omersusin"

    fun featureRequestUrl(): String = "$GITHUB_NEW_ISSUE?template=feature_request.yml"

    fun browserSupportUrl(): String = "$GITHUB_NEW_ISSUE?template=browser_support.yml"
}

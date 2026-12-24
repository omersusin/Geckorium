package com.omersusin.geckorium.ui.transfer

import android.content.Context
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.capability.CapabilityReason
import com.omersusin.geckorium.core.capability.CategoryCapability
import com.omersusin.geckorium.core.capability.CategorySupport

/** Words for the capability matrix. Every reason has exactly one sentence. */
object ReasonText {

    /** Shown under a category that works, but not completely. Null = no limit. */
    fun limit(context: Context, capability: CategoryCapability): String? = when (capability.support) {
        CategorySupport.CATALOG_ONLY -> context.getString(R.string.limit_ext_links)
        CategorySupport.LIMITED -> when (capability.reason) {
            CapabilityReason.PLAINTEXT_ONLY -> context.getString(R.string.limit_cookies)
            CapabilityReason.HMAC_PROTECTED_PREFERENCES -> context.getString(R.string.limit_ext_confirm)
            else -> null
        }
        else -> null
    }

    /** Why a category cannot move at all. */
    fun impossible(context: Context, capability: CategoryCapability, source: String, target: String): String =
        when (capability.reason) {
            CapabilityReason.ENCRYPTED_IN_SOURCE -> context.getString(R.string.why_encrypted)
            CapabilityReason.SAME_ENGINE_ONLY -> context.getString(R.string.why_same_engine)
            CapabilityReason.GECKO_ONLY -> context.getString(R.string.why_gecko_only)
            CapabilityReason.NOT_AVAILABLE_IN_SOURCE -> context.getString(R.string.why_not_in_source, source)
            CapabilityReason.WEBVIEW_SOURCE_LIMIT -> context.getString(R.string.why_app_limit, source)
            CapabilityReason.TARGET_HAS_NO_EXTENSION_UI -> context.getString(R.string.limit_ext_no_ui, target)
            else -> context.getString(R.string.why_other)
        }
}

package com.omersusin.geckorium.core.source

/** Apps that show websites with Android's WebView and have a reader of their own. */
enum class SourceAdapterId(val id: String) {
    MAGLEV("maglev"),
    ONE_DM_PLUS("1dm_plus"),
    GENERIC("generic_webview");

    companion object {
        fun fromId(id: String?): SourceAdapterId? =
            entries.firstOrNull { it.id == id }
    }
}

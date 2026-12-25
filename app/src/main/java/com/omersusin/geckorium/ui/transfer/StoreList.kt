package com.omersusin.geckorium.ui.transfer

import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionAction
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryStatus

/** Which extensions of a past transfer still have to come from the store. */
internal object StoreList {

    private val NAMES = ExtensionAction.entries.filter { it.needsStore }.map { it.name }

    fun of(record: HistoryRecord): List<BrowserExtension> = record.extensionDecisions
        .filter { it.decision in NAMES }
        .map { BrowserExtension(it.extensionId, it.name.ifBlank { it.extensionId }) }

    /** A failed or stopped transfer left nothing behind that would need an extension. */
    fun isUseful(record: HistoryRecord): Boolean =
        (record.status == HistoryStatus.COMPLETE || record.status == HistoryStatus.PARTIAL) && of(record).isNotEmpty()
}

package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.TransferCategory

/** What the user chose for one transfer. There is no default: nothing moves that nobody asked for. */
data class MigrationOptions(
    val categories: Set<TransferCategory>,
    /** Extensions that the user switched off. */
    val excludedExtensionIds: Set<String> = emptySet(),
    /** Compares every file of the backup, not only the databases. Slower. */
    val fullBackupHash: Boolean = false
) {
    /** `if (COOKIES in options)` */
    operator fun contains(category: TransferCategory): Boolean = category in categories

    fun isExtensionSelected(extensionId: String): Boolean = extensionId !in excludedExtensionIds
}

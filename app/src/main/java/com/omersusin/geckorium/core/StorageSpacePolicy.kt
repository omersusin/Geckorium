package com.omersusin.geckorium.core

/**
 * Pure threshold math for the cross-engine /data free-space preflight.
 * The preflight is fail-open when the device cannot report sizes, matching the
 * existing shell helper, but refuses clearly insufficient space before backup.
 */
internal object StorageSpacePolicy {
    const val HEADROOM_KB = 64L * 1024L

    fun requiredKb(estimatedDataKb: Long): Long =
        (estimatedDataKb.coerceAtLeast(0L) * 2L) + HEADROOM_KB

    fun fits(availableKb: Long, requiredKb: Long): Boolean =
        availableKb >= requiredKb

    fun parseKeyValue(output: String, key: String): Long? {
        val pattern = Regex("(?:^|\\s)${Regex.escape(key)}=(\\d+)")
        return pattern.find(output)?.groupValues?.get(1)?.toLongOrNull()
    }

    fun megabytes(kb: Long): Long = (kb.coerceAtLeast(0L) + 1023L) / 1024L

    fun failureMessage(availableKb: Long, requiredKb: Long): String =
        "Not enough free space in /data: need about ${megabytes(requiredKb)} MB, " +
            "but only ${megabytes(availableKb)} MB is available. " +
            "Free up space and retry."
}

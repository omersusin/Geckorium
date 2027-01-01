package com.omersusin.geckorium.core.portable

/**
 * One address that a browser fills into forms. Both engines know these fields,
 * only under other names.
 */
data class SavedAddress(
    val name: String = "",
    val company: String = "",
    /** Can have several lines. */
    val street: String = "",
    val district: String = "",
    val city: String = "",
    val region: String = "",
    val postalCode: String = "",
    /** Two letters, for example TR. */
    val country: String = "",
    val phone: String = "",
    val email: String = "",
    val timesUsed: Long = 0,
    val lastUsedMillis: Long = 0
) {
    private val fields get() = listOf(name, company, street, district, city, region, postalCode, country, email).map(::plain) +
        phone.filter { it.isDigit() }.takeLast(COMPARED_DIGITS)

    val isEmpty: Boolean get() = fields.all { it.isEmpty() }

    /**
     * True when [other] says at least the same. An address without a phone
     * number adds nothing to the same address with one.
     */
    fun isPartOf(other: SavedAddress): Boolean =
        fields.zip(other.fields).all { (mine, theirs) -> mine.isEmpty() || mine == theirs }

    private fun plain(text: String) = text.trim().replace(SPACES, " ").lowercase()

    companion object {
        private val SPACES = Regex("\\s+")

        /** "+90 555 123 45 67" and "0555 123 45 67" are one number. */
        private const val COMPARED_DIGITS = 9

        /** Addresses of [source] that say something new. */
        fun missing(source: List<SavedAddress>, target: List<SavedAddress>): List<SavedAddress> {
            val known = target.toMutableList()
            return source.filter { address ->
                (!address.isEmpty && known.none { address.isPartOf(it) }).also { if (it) known.add(address) }
            }
        }
    }
}

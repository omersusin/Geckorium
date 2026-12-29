package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** autofill-profiles.json of desktop Firefox: addresses as plain text. Cards in the same file are never touched. */
object FirefoxAddressStore {

    const val FILE = "autofill-profiles.json"

    /** Null when the file exists but cannot be read. */
    fun read(json: String?): List<SavedAddress>? {
        val root = parse(json) ?: return if (json.isNullOrBlank()) emptyList() else null
        return root.optJSONArray("addresses").orEmpty().objects().filter { !it.optBoolean("deleted") }.map { row ->
            SavedAddress(
                name = row.optString("name").ifBlank {
                    listOf("given-name", "additional-name", "family-name").map(row::optString).filter { it.isNotBlank() }.joinToString(" ")
                },
                company = row.optString("organization"),
                street = row.optString("street-address"),
                district = row.optString("address-level3"),
                city = row.optString("address-level2"),
                region = row.optString("address-level1"),
                postalCode = row.optString("postal-code"),
                country = row.optString("country"),
                phone = row.optString("tel"),
                email = row.optString("email"),
                timesUsed = row.optLong("timesUsed"),
                lastUsedMillis = row.optLong("timeLastUsed")
            )
        }.filter { !it.isEmpty }
    }

    class Merged(val json: String, val added: Int)

    fun merge(json: String?, addresses: List<SavedAddress>, nowMillis: Long): Merged? {
        val old = read(json) ?: return null
        val root = parse(json) ?: JSONObject().put("version", 1).put("creditCards", JSONArray())
        val list = root.optJSONArray("addresses") ?: JSONArray().also { root.put("addresses", it) }
        val new = SavedAddress.missing(addresses, old)
        for (address in new) list.put(row(address, nowMillis))
        return Merged(root.toString(), new.size)
    }

    private fun row(a: SavedAddress, nowMillis: Long): JSONObject {
        val row = JSONObject()
            .put("guid", PlacesFormat.newGuid())
            .put("version", 1)
            .put("timeCreated", nowMillis)
            .put("timeLastModified", nowMillis)
            .put("timeLastUsed", a.lastUsedMillis)
            .put("timesUsed", a.timesUsed)
            .put("_sync", JSONObject().put("changeCounter", 1))
        for ((name, value) in listOf(
            "name" to a.name, "organization" to a.company, "street-address" to a.street, "address-level3" to a.district,
            "address-level2" to a.city, "address-level1" to a.region, "postal-code" to a.postalCode,
            "country" to a.country, "tel" to a.phone, "email" to a.email
        )) if (value.isNotBlank()) row.put(name, value)
        return row
    }

    private fun parse(json: String?): JSONObject? = try {
        json?.takeIf { it.isNotBlank() }?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }
}

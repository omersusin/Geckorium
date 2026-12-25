package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.SecureRandom
import java.util.UUID

/** Addresses of Gecko browsers for Android: databases/autofill.sqlite. */
object GeckoAddressStore {

    const val FILE = "autofill.sqlite"
    private const val TABLE = "addresses_data"

    fun read(file: File): List<SavedAddress> = open(file, SQLiteDatabase.OPEN_READONLY).use(::read)

    private fun read(db: SQLiteDatabase): List<SavedAddress> = db.rawQuery("SELECT * FROM $TABLE", null).use { c ->
        val found = ArrayList<SavedAddress>()
        while (c.moveToNext()) {
            found.add(
                SavedAddress(
                    // Until 2023 the name was in three columns.
                    name = c.text("name")
                        ?: listOfNotNull(c.text("given_name"), c.text("additional_name"), c.text("family_name"))
                            .filter { it.isNotBlank() }.joinToString(" "),
                    company = c.text("organization").orEmpty(),
                    street = c.text("street_address").orEmpty(),
                    district = c.text("address_level3").orEmpty(),
                    city = c.text("address_level2").orEmpty(),
                    region = c.text("address_level1").orEmpty(),
                    postalCode = c.text("postal_code").orEmpty(),
                    country = c.text("country").orEmpty(),
                    phone = c.text("tel").orEmpty(),
                    email = c.text("email").orEmpty(),
                    timesUsed = c.long("times_used"),
                    lastUsedMillis = c.long("time_last_used")
                )
            )
        }
        found
    }

    /** Adds what is new and returns how many there were. */
    fun merge(file: File, addresses: List<SavedAddress>, now: Long): Int =
        open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val table = Table(db, TABLE)
            val new = SavedAddress.missing(addresses, read(db))
            db.write {
                for (address in new) {
                    val (given, family) = address.name.trim().let { it.substringBeforeLast(' ', it) to it.substringAfterLast(' ', "") }
                    table.insert(ContentValues().apply {
                        put("guid", guid())
                        put("name", address.name)
                        put("given_name", given)
                        put("family_name", family)
                        put("organization", address.company)
                        put("street_address", address.street)
                        put("address_level3", address.district)
                        put("address_level2", address.city)
                        put("address_level1", address.region)
                        put("postal_code", address.postalCode)
                        put("country", address.country)
                        put("tel", address.phone)
                        put("email", address.email)
                        put("time_created", now)
                        put("time_last_used", address.lastUsedMillis)
                        put("time_last_modified", now)
                        put("times_used", address.timesUsed)
                        // Tells Firefox Sync that the account does not have this one yet.
                        put("sync_change_counter", 1)
                    })
                }
            }
            new.size
        }

    /** Sync wants twelve characters that are safe in an address. */
    private fun guid(): String = SecureRandom().let { random -> String(CharArray(12) { SAFE[random.nextInt(SAFE.length)] }) }

    private const val SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
}

/**
 * Addresses of Chromium browsers: the file "Web Data" in the profile. Chromium
 * has rebuilt these tables twice, and all three forms are still in use.
 */
object ChromiumAddressStore {

    const val FILE = "Web Data"

    /** One table for the address, one with a row for every field. Since 2023, the older names were in use for some months. */
    private class Rows(val main: String, val fields: String)

    private val ROWS = listOf(
        Rows("addresses", "address_type_tokens"),
        Rows("local_addresses", "local_addresses_type_tokens"),
        Rows("contact_info", "contact_info_type_tokens")
    )
    private const val OLD = "autofill_profiles"

    /** Numbers of the fields, from components/autofill/core/browser/field_types.h. */
    private const val NAME = 7
    private const val EMAIL = 9
    private const val PHONE = 14
    private const val CITY = 33
    private const val REGION = 34
    private const val POSTAL_CODE = 35
    private const val COUNTRY = 36
    private const val COMPANY = 60
    private const val STREET = 77
    private const val DISTRICT = 81

    /** "The user has typed this": Chromium trusts it, but may still correct it. */
    private const val OBSERVED = 3

    fun read(file: File): List<SavedAddress> = open(file, SQLiteDatabase.OPEN_READONLY).use(::read)

    private fun read(db: SQLiteDatabase): List<SavedAddress> =
        ROWS.filter { exists(db, it.main) }.flatMap { readRows(db, it) } + if (exists(db, OLD)) readOld(db) else emptyList()

    private fun exists(db: SQLiteDatabase, table: String) = columns(db, table).isNotEmpty()

    private fun readRows(db: SQLiteDatabase, tables: Rows): List<SavedAddress> {
        val fields = HashMap<String, HashMap<Int, String>>()
        db.rawQuery("SELECT guid, type, value FROM ${tables.fields}", null).use { c ->
            while (c.moveToNext()) {
                fields.getOrPut(c.getString(0) ?: continue) { HashMap() }[c.getInt(1)] = c.getString(2).orEmpty()
            }
        }
        return db.rawQuery("SELECT * FROM ${tables.main}", null).use { c ->
            val found = ArrayList<SavedAddress>()
            while (c.moveToNext()) {
                val values = fields[c.text("guid")] ?: continue
                fun value(type: Int) = values[type].orEmpty()
                found.add(
                    SavedAddress(
                        value(NAME), value(COMPANY), value(STREET), value(DISTRICT), value(CITY), value(REGION),
                        value(POSTAL_CODE), value(COUNTRY), value(PHONE), value(EMAIL),
                        c.long("use_count"), c.long("use_date") * 1000
                    )
                )
            }
            found
        }
    }

    private fun readOld(db: SQLiteDatabase): List<SavedAddress> {
        fun one(sql: String, guid: String) =
            db.rawQuery(sql, arrayOf(guid)).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
        return db.rawQuery("SELECT * FROM $OLD", null).use { c ->
            val found = ArrayList<SavedAddress>()
            while (c.moveToNext()) {
                val guid = c.text("guid") ?: continue
                found.add(
                    SavedAddress(
                        name = one("SELECT full_name FROM autofill_profile_names WHERE guid = ?", guid),
                        company = c.text("company_name").orEmpty(),
                        street = c.text("street_address").orEmpty(),
                        district = c.text("dependent_locality").orEmpty(),
                        city = c.text("city").orEmpty(),
                        region = c.text("state").orEmpty(),
                        postalCode = c.text("zipcode").orEmpty(),
                        country = c.text("country_code").orEmpty(),
                        phone = one("SELECT number FROM autofill_profile_phones WHERE guid = ?", guid),
                        email = one("SELECT email FROM autofill_profile_emails WHERE guid = ?", guid),
                        timesUsed = c.long("use_count"),
                        lastUsedMillis = c.long("use_date") * 1000
                    )
                )
            }
            found
        }
    }

    /** Adds what is new and returns how many there were. Null when this version keeps addresses in a way nobody knows yet. */
    fun merge(file: File, addresses: List<SavedAddress>, now: Long): Int? =
        open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            // The last pair of ROWS belongs to a Google account, nothing local may go there.
            val rows = ROWS.dropLast(1).firstOrNull { exists(db, it.main) }
            if (rows == null && !exists(db, OLD)) return null
            val new = SavedAddress.missing(addresses, read(db))
            db.write {
                for (address in new) {
                    val guid = UUID.randomUUID().toString()
                    if (rows != null) addRows(db, rows, address, guid, now) else addOld(db, address, guid, now)
                }
            }
            new.size
        }

    private fun head(address: SavedAddress, guid: String, now: Long) = ContentValues().apply {
        put("guid", guid)
        put("use_count", address.timesUsed.coerceAtLeast(1))
        put("use_date", (if (address.lastUsedMillis > 0) address.lastUsedMillis else now) / 1000)
        put("date_modified", now / 1000)
        put("language_code", "")
        put("label", "")
    }

    private fun addRows(db: SQLiteDatabase, tables: Rows, address: SavedAddress, guid: String, now: Long) {
        // Record type 0: stays on this phone.
        Table(db, tables.main).insert(head(address, guid, now).apply { put("record_type", 0) })
        val fields = Table(db, tables.fields)
        val values = mapOf(
            NAME to address.name, COMPANY to address.company, STREET to address.street, DISTRICT to address.district,
            CITY to address.city, REGION to address.region, POSTAL_CODE to address.postalCode,
            COUNTRY to address.country.uppercase(), PHONE to address.phone, EMAIL to address.email
        )
        for ((type, value) in values) {
            if (value.isBlank()) continue
            fields.insert(ContentValues().apply {
                put("guid", guid)
                put("type", type)
                put("value", value)
                put("verification_status", OBSERVED)
            })
        }
    }

    private fun addOld(db: SQLiteDatabase, address: SavedAddress, guid: String, now: Long) {
        Table(db, OLD).insert(head(address, guid, now).apply {
            put("company_name", address.company)
            put("street_address", address.street)
            put("dependent_locality", address.district)
            put("city", address.city)
            put("state", address.region)
            put("zipcode", address.postalCode)
            put("country_code", address.country.uppercase())
        })
        fun part(table: String, fill: ContentValues.() -> Unit) {
            val rows = Table(db, table)
            if (rows.exists) rows.insert(ContentValues().apply { put("guid", guid); fill() })
        }
        part("autofill_profile_names") { put("full_name", address.name); put("full_name_status", OBSERVED) }
        if (address.email.isNotBlank()) part("autofill_profile_emails") { put("email", address.email) }
        if (address.phone.isNotBlank()) part("autofill_profile_phones") { put("number", address.phone) }
        part("autofill_profile_addresses") {
            put("street_address", address.street)
            put("dependent_locality", address.district)
            put("city", address.city)
            put("state", address.region)
            put("zip_code", address.postalCode)
            put("country_code", address.country.uppercase())
            for (name in listOf("street_address", "dependent_locality", "city", "state", "zip_code", "country_code")) {
                put("${name}_status", OBSERVED)
            }
        }
    }
}

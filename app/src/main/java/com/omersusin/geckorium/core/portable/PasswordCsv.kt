package com.omersusin.geckorium.core.portable

/**
 * Password files in the CSV form that browsers and password managers exchange.
 *
 * Chrome keeps passwords inside Google Password Manager on many phones, where
 * no other app can write. Chrome can import this file, though, and it can
 * export one that Geckorium reads.
 */
object PasswordCsv {

    /** The columns that Google Password Manager, Chrome and Edge expect. */
    fun write(logins: List<SavedLogin>): String = buildString {
        append("name,url,username,password,note\r\n")
        for (login in logins) {
            val url = login.pageUrl.ifEmpty { login.origin + "/" }
            val name = login.origin.substringAfter("://")
            append(listOf(name, url, login.username, login.password, "").joinToString(",") { quote(it) })
            append("\r\n")
        }
    }

    /**
     * Reads exports of Chrome, Edge, Firefox, Bitwarden, 1Password, KeePassXC
     * and others. The header row says what each column holds.
     */
    fun read(text: String): LoginReadResult {
        val rows = parse(text.removePrefix("\uFEFF"))
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return LoginReadResult(emptyList())
        val url = header.firstIndex("url", "login_uri", "website", "web site", "login url", "origin")
        val user = header.firstIndex("username", "login_username", "user name", "login name", "email")
        val password = header.firstIndex("password", "login_password")
        if (url < 0 || password < 0) return LoginReadResult(emptyList(), unreadable = rows.size - 1)
        val realm = header.firstIndex("httprealm")
        val changed = header.firstIndex("timepasswordchanged")
        val created = header.firstIndex("timecreated")
        val logins = ArrayList<SavedLogin>()
        var unreadable = 0
        for (row in rows.drop(1)) {
            if (row.all { it.isEmpty() }) continue
            val address = row.getOrNull(url).orEmpty()
            val origin = webOrigin(address) ?: webOrigin("https://$address").takeIf { '.' in address && ':' !in address }
            val secret = row.getOrNull(password).orEmpty()
            if (origin == null || secret.isEmpty()) {
                unreadable++
                continue
            }
            val httpRealm = row.getOrNull(realm)?.takeIf { it.isNotEmpty() }
            logins.add(
                SavedLogin(
                    origin = origin,
                    username = row.getOrNull(user).orEmpty(),
                    password = secret,
                    formAction = if (httpRealm == null) "" else null,
                    httpRealm = httpRealm,
                    createdMillis = row.getOrNull(created)?.toLongOrNull() ?: 0,
                    changedMillis = row.getOrNull(changed)?.toLongOrNull() ?: 0
                )
            )
        }
        return LoginReadResult(logins, unreadable)
    }

    private fun List<String>.firstIndex(vararg names: String): Int =
        names.firstNotNullOfOrNull { name -> indexOf(name).takeIf { it >= 0 } } ?: -1

    private fun quote(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || value != value.trim()) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    /** RFC 4180: quoted fields may contain commas, quotes and line breaks. */
    private fun parse(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endField() {
            row.add(field.toString())
            field.setLength(0)
        }
        fun endRow() {
            endField()
            rows.add(row)
            row = ArrayList()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    field.append('"')
                    i++
                }
                quoted && c == '"' -> quoted = false
                quoted -> field.append(c)
                c == '"' && field.isEmpty() -> quoted = true
                c == ',' -> endField()
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                c == '\n' || c == '\r' -> endRow()
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}

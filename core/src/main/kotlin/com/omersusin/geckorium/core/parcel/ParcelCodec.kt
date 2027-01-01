package com.omersusin.geckorium.core.parcel

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.portable.BookmarkFolder
import com.omersusin.geckorium.core.portable.BookmarkNode
import com.omersusin.geckorium.core.portable.BookmarkRoot
import com.omersusin.geckorium.core.portable.BookmarkTree
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.SameSite
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedBookmark
import com.omersusin.geckorium.core.portable.SavedCookie
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPage
import com.omersusin.geckorium.core.portable.SavedVisit
import com.omersusin.geckorium.core.portable.VisitKind
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The data is not a parcel, is damaged, or was made by a newer Geckorium. */
class ParcelException(val reason: Reason) : IOException(reason.name) {
    enum class Reason { NOT_A_PARCEL, NEWER_VERSION, DAMAGED, WRONG_PASSWORD, TOO_BIG }
}

/**
 * Writes and reads a [Parcel]. The form is a ZIP with one text file for each
 * category and one JSON value on each line. docs/parcel-format.md describes it.
 *
 * The ZIP holds passwords as plain text. Never write it to a file or a socket
 * directly: always go through [SealedFile] or the link of two devices.
 *
 * Rules for changes: a new field is optional and gets a default when it is
 * missing. Raise [VERSION] only when an old reader would do harm.
 */
object ParcelCodec {

    const val VERSION = 1

    /** A damaged or hostile parcel must not fill the memory. */
    private const val MAX_BYTES = 1L shl 30
    private const val MAX_LINE = 4 * 1024 * 1024
    private const val MAX_DEPTH = 64

    fun write(parcel: Parcel, out: OutputStream) {
        val zip = ZipOutputStream(out)
        zip.lines("manifest.json", sequenceOf(manifest(parcel)))
        parcel.pages?.let { zip.lines("history.jsonl", it.asSequence().map(::page)) }
        parcel.bookmarks?.let { zip.lines("bookmarks.json", sequenceOf(tree(it))) }
        parcel.cookies?.let { zip.lines("cookies.jsonl", it.asSequence().map(::cookie)) }
        parcel.logins?.let { zip.lines("passwords.jsonl", it.asSequence().map(::login)) }
        parcel.addresses?.let { zip.lines("addresses.jsonl", it.asSequence().map(::address)) }
        parcel.tabs?.let { zip.lines("tabs.jsonl", it.asSequence().map(::tab)) }
        parcel.extensions?.let { zip.lines("extensions.jsonl", it.asSequence().map(::extension)) }
        zip.finish()
        zip.flush()
    }

    fun read(input: InputStream): Parcel {
        var source: ParcelSource? = null
        var pages: List<SavedPage>? = null
        var bookmarks: BookmarkTree? = null
        var cookies: List<SavedCookie>? = null
        var logins: List<SavedLogin>? = null
        var addresses: List<SavedAddress>? = null
        var tabs: List<PortableTab>? = null
        var extensions: List<BrowserExtension>? = null
        try {
            val zip = ZipInputStream(input)
            val lines = Limited(zip).bufferedReader()
            while (true) {
                val entry = zip.nextEntry ?: break
                if (source == null) {
                    if (entry.name != "manifest.json") throw ParcelException(ParcelException.Reason.NOT_A_PARCEL)
                    source = lines.rows(::source).firstOrNull()
                    continue
                }
                when (entry.name) {
                    "history.jsonl" -> pages = lines.rows(::page)
                    "bookmarks.json" -> bookmarks = lines.rows(::tree).firstOrNull()
                    "cookies.jsonl" -> cookies = lines.rows(::cookie)
                    "passwords.jsonl" -> logins = lines.rows(::login)
                    "addresses.jsonl" -> addresses = lines.rows(::address)
                    "tabs.jsonl" -> tabs = lines.rows(::tab)
                    "extensions.jsonl" -> extensions = lines.rows(::extension)
                    // A newer version can add files. They are not needed to understand the others.
                    else -> while (lines.readLine() != null) Unit
                }
            }
        } catch (e: ParcelException) {
            throw e
        } catch (_: JSONException) {
            throw ParcelException(ParcelException.Reason.DAMAGED)
        } catch (_: java.util.zip.ZipException) {
            throw ParcelException(ParcelException.Reason.DAMAGED)
        } catch (_: IllegalArgumentException) {
            throw ParcelException(ParcelException.Reason.DAMAGED)
        }
        return Parcel(
            source ?: throw ParcelException(ParcelException.Reason.NOT_A_PARCEL),
            pages, bookmarks, cookies, logins, addresses, tabs, extensions
        )
    }

    // ---- Small helpers ----------------------------------------------------

    private fun ZipOutputStream.lines(name: String, rows: Sequence<Any>) {
        putNextEntry(ZipEntry(name))
        for (row in rows) write((row.toString() + "\n").toByteArray())
        closeEntry()
    }

    private fun <T : Any> BufferedReader.rows(parse: (JSONObject) -> T?): List<T> {
        val list = ArrayList<T>()
        while (true) {
            val line = readLine() ?: break
            if (line.length > MAX_LINE * 8) throw ParcelException(ParcelException.Reason.TOO_BIG)
            if (line.isNotBlank()) parse(JSONObject(line))?.let(list::add)
        }
        return list
    }

    private class Limited(input: InputStream) : FilterInputStream(input) {
        private var total = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { count(it) }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        private fun count(n: Int) {
            if (n > 0) total += n
            if (total > MAX_BYTES) throw ParcelException(ParcelException.Reason.TOO_BIG)
        }
    }

    private inline fun <reified T : Enum<T>> JSONObject.word(name: String, other: T): T =
        enumValues<T>().firstOrNull { it.name == optString(name) } ?: other

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name)

    // ---- One function to write and one to read each kind ----------------------

    private fun manifest(p: Parcel) = JSONObject()
        .put("format", "geckorium-parcel").put("version", VERSION)
        .put("browser", p.source.label).put("engine", p.source.engine.name)
        .put("system", p.source.system).put("created", p.source.createdMillis)
        .put("counts", JSONObject().also { all -> p.counts.forEach { (k, v) -> all.put(k.name, v) } })

    private fun source(j: JSONObject): ParcelSource {
        if (j.optString("format") != "geckorium-parcel") throw ParcelException(ParcelException.Reason.NOT_A_PARCEL)
        if (j.optInt("version") > VERSION) throw ParcelException(ParcelException.Reason.NEWER_VERSION)
        return ParcelSource(
            j.optString("browser").filter { !it.isISOControl() }.take(80),
            j.word("engine", EngineKind.UNKNOWN), j.optString("system").take(20), j.optLong("created")
        )
    }

    private fun page(p: SavedPage) = JSONObject().put("url", p.url).put("title", p.title).put("count", p.visitCount).put(
        "visits", JSONArray().also { all -> p.visits.forEach { all.put(JSONArray().put(it.timeMillis).put(it.kind.name).put(it.raw)) } }
    )

    private fun page(j: JSONObject): SavedPage {
        val rows = j.getJSONArray("visits")
        val visits = List(rows.length()) { i ->
            val v = rows.getJSONArray(i)
            SavedVisit(v.getLong(0), VisitKind.values().firstOrNull { it.name == v.getString(1) } ?: VisitKind.LINK, v.optInt(2))
        }
        return SavedPage(j.getString("url"), j.optString("title"), visits, j.optInt("count", visits.size))
    }

    private fun tree(t: BookmarkTree) =
        JSONObject().also { all -> t.roots.forEach { (root, nodes) -> all.put(root.name, nodes(nodes)) } }

    private fun nodes(list: List<BookmarkNode>): JSONArray = JSONArray().also { all ->
        for (node in list) {
            val j = JSONObject().put("title", node.title).put("added", node.addedMillis)
            when (node) {
                is SavedBookmark -> j.put("url", node.url)
                is BookmarkFolder -> j.put("children", nodes(node.children))
            }
            all.put(j)
        }
    }

    private fun tree(j: JSONObject) = BookmarkTree(
        BookmarkRoot.values().mapNotNull { root -> j.optJSONArray(root.name)?.let { root to nodes(it, 0) } }.toMap()
    )

    private fun nodes(list: JSONArray, depth: Int): List<BookmarkNode> =
        if (depth > MAX_DEPTH) emptyList() else List(list.length()) { i ->
            val j = list.getJSONObject(i)
            val children = j.optJSONArray("children")
            if (children != null) BookmarkFolder(j.optString("title"), nodes(children, depth + 1), j.optLong("added"))
            else SavedBookmark(j.optString("title"), j.getString("url"), j.optLong("added"))
        }

    private fun cookie(c: SavedCookie) = JSONObject()
        .put("host", c.host).put("name", c.name).put("value", c.value).put("path", c.path)
        .put("expires", c.expiresSeconds).put("secure", c.secure).put("httpOnly", c.httpOnly).put("sameSite", c.sameSite.name)
        .put("created", c.createdMillis).put("used", c.lastUsedMillis).put("scheme", c.scheme).put("partition", c.partition)

    private fun cookie(j: JSONObject) = SavedCookie(
        j.getString("host"), j.getString("name"), j.getString("value"), j.getString("path"), j.optLong("expires"),
        j.optBoolean("secure"), j.optBoolean("httpOnly"), j.word("sameSite", SameSite.UNSET),
        j.optLong("created"), j.optLong("used"), j.optInt("scheme"), j.optString("partition")
    )

    private fun login(l: SavedLogin) = JSONObject()
        .put("origin", l.origin).put("username", l.username).put("password", l.password)
        .put("formAction", l.formAction ?: JSONObject.NULL).put("httpRealm", l.httpRealm ?: JSONObject.NULL)
        .put("pageUrl", l.pageUrl).put("usernameField", l.usernameField).put("passwordField", l.passwordField)
        .put("timesUsed", l.timesUsed).put("created", l.createdMillis).put("used", l.lastUsedMillis).put("changed", l.changedMillis)

    private fun login(j: JSONObject) = SavedLogin(
        j.getString("origin"), j.optString("username"), j.getString("password"), j.text("formAction"), j.text("httpRealm"),
        j.optString("pageUrl"), j.optString("usernameField"), j.optString("passwordField"),
        j.optLong("timesUsed"), j.optLong("created"), j.optLong("used"), j.optLong("changed")
    )

    private fun address(a: SavedAddress) = JSONObject()
        .put("name", a.name).put("company", a.company).put("street", a.street).put("district", a.district)
        .put("city", a.city).put("region", a.region).put("postalCode", a.postalCode).put("country", a.country)
        .put("phone", a.phone).put("email", a.email).put("timesUsed", a.timesUsed).put("used", a.lastUsedMillis)

    private fun address(j: JSONObject) = SavedAddress(
        j.optString("name"), j.optString("company"), j.optString("street"), j.optString("district"), j.optString("city"),
        j.optString("region"), j.optString("postalCode"), j.optString("country"), j.optString("phone"), j.optString("email"),
        j.optLong("timesUsed"), j.optLong("used")
    )

    private fun tab(t: PortableTab) = JSONObject().put("url", t.url).put("title", t.title).put("used", t.lastAccessMillis)
    private fun tab(j: JSONObject) = PortableTab(j.getString("url"), j.optString("title"), j.optLong("used"))

    private fun extension(e: BrowserExtension) =
        JSONObject().put("id", e.id).put("name", e.name).put("version", e.version).put("enabled", e.enabled)

    private fun extension(j: JSONObject) = BrowserExtension(
        j.getString("id").take(200), BrowserExtension.cleanName(j.optString("name"), "?"),
        j.optString("version").take(40), j.optBoolean("enabled", true)
    )
}

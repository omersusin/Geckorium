package com.omersusin.geckorium.core.portable

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The tab files of Chromium for Android in app_tabs/0/.
 *
 * - tab_state<window>: the list of tabs, incognito ones first.
 * - flatbufferv1_tab<id> (new) or tab<id> (old): one regular tab.
 * - cryptonito<id>: one incognito tab. Never read and never written.
 *
 * Writing the files keeps the tabs asleep. Opening them with intents loads
 * every page at once, which costs data and puts today's date on old pages.
 * A list entry without its own file is loaded at the next start as well, so
 * every new entry gets a tab<id> file. All Chromium versions still read that
 * older form. Checked with Chrome 113 and Cromite 153.
 */
object ChromiumTabs {

    const val LIST_FILE = "tab_state0"
    private const val LIST_VERSION = 5
    private const val FLATBUFFER_PREFIX = "flatbufferv1_tab"
    private const val LEGACY_PREFIX = "tab"
    private val LEGACY_NAME = Regex("^tab(\\d+)$")
    private val FLATBUFFER_NAME = Regex("^flatbufferv1_tab(\\d+)$")
    private val LIST_NAME = Regex("^tab_state\\d+$")

    data class Entry(val id: Int, val url: String)

    class TabList(
        val incognito: List<Entry>,
        val regular: List<Entry>,
        /** Index into incognito, -1 when none is active. */
        val incognitoActive: Int,
        /** Index into regular, -1 when none is active. */
        val regularActive: Int
    )

    fun isListFile(name: String): Boolean = LIST_NAME.matches(name)

    /** Ids that already belong to a tab, taken from the file names. */
    fun idFromFileName(name: String): Int? =
        (LEGACY_NAME.find(name) ?: FLATBUFFER_NAME.find(name))?.groupValues?.get(1)?.toIntOrNull()

    fun stateFileNames(id: Int): List<String> = listOf("$FLATBUFFER_PREFIX$id", "$LEGACY_PREFIX$id")

    /** Null when the file has a version that this code does not know. */
    fun parseList(bytes: ByteArray): TabList? = try {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val version = input.readInt()
        if (version !in 4..LIST_VERSION) {
            null
        } else {
            val count = input.readInt()
            val incognitoCount = if (version >= 5) input.readInt() else 0
            val incognitoActive = input.readInt()
            val regularActive = input.readInt()
            if (count < 0 || incognitoCount !in 0..count) throw IOException("bad tab counts")
            val all = List(count) { Entry(input.readInt(), input.readUTF()) }
            TabList(
                incognito = all.take(incognitoCount),
                regular = all.drop(incognitoCount),
                incognitoActive = incognitoActive,
                regularActive = if (regularActive >= incognitoCount) regularActive - incognitoCount else -1
            )
        }
    } catch (_: IOException) {
        null
    }

    fun encodeList(list: TabList): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeInt(LIST_VERSION)
            writeInt(list.incognito.size + list.regular.size)
            writeInt(list.incognito.size)
            writeInt(list.incognitoActive)
            writeInt(if (list.regularActive < 0) -1 else list.regularActive + list.incognito.size)
            for (entry in list.incognito + list.regular) {
                writeInt(entry.id)
                // writeUTF cannot hold more than 65535 bytes.
                writeUTF(entry.url.takeIf { it.length < 20_000 }.orEmpty())
            }
        }
        return bytes.toByteArray()
    }

    /** Adds [urls] behind the regular tabs. The active tab stays active. */
    fun append(list: TabList?, entries: List<Entry>): TabList {
        val old = list ?: TabList(emptyList(), emptyList(), -1, -1)
        val regular = old.regular + entries
        val active = if (old.regularActive >= 0) old.regularActive else regular.lastIndex
        return TabList(old.incognito, regular, old.incognitoActive, active)
    }

    // ---- one tab ---------------------------------------------------------

    class TabState(val timestampMillis: Long, val contents: ByteArray, val url: String, val title: String)

    /** Reads flatbufferv1_tab<id> or tab<id>. Null when the file is unusable. */
    fun readState(name: String, bytes: ByteArray): TabState? = try {
        val (time, contents) =
            if (name.startsWith(FLATBUFFER_PREFIX)) readFlatBuffer(bytes) else readLegacy(bytes)
        val page = NavigationState.current(contents)
        TabState(time, contents, page?.first.orEmpty(), page?.second.orEmpty())
    } catch (_: IOException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun readLegacy(bytes: ByteArray): Pair<Long, ByteArray> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val time = input.readLong()
        val size = input.readInt()
        if (size < 0 || size > bytes.size) throw EOFException()
        return time to ByteArray(size).also(input::readFully)
    }

    /** The two fields that matter from chrome/browser/tab/tab_state.fbs. */
    private fun readFlatBuffer(bytes: ByteArray): Pair<Long, ByteArray> {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val table = buffer.getInt(0)
        val vtable = table - buffer.getInt(table)
        val vtableSize = buffer.getShort(vtable).toInt() and 0xffff
        fun field(index: Int): Int {
            val slot = 4 + index * 2
            if (slot >= vtableSize) return 0
            val offset = buffer.getShort(vtable + slot).toInt() and 0xffff
            return if (offset == 0) 0 else table + offset
        }
        val timeAt = field(2)
        val contentsAt = field(3)
        if (contentsAt == 0) throw IOException("tab without contents")
        val vector = contentsAt + buffer.getInt(contentsAt)
        val size = buffer.getInt(vector)
        if (size < 0 || vector + 4 + size > bytes.size) throw EOFException()
        val time = if (timeAt == 0) 0L else buffer.getLong(timeAt)
        return time to bytes.copyOfRange(vector + 4, vector + 4 + size)
    }

    /** The content of a tab<id> file. */
    fun encodeState(id: Int, timestampMillis: Long, contents: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run {
            writeLong(timestampMillis)
            writeInt(contents.size)
            write(contents)
            writeInt(-1) // parent tab
            writeUTF("") // app that opened it
            writeInt(2) // version of the contents
            writeLong(-1) // old sync id
            writeBoolean(false) // should be preserved
            writeInt(0) // theme colour
            writeInt(2) // opened from the browser's own UI
            writeInt(id) // root id: every tab starts its own group
            writeInt(0) // user agent
            writeLong(timestampMillis) // last navigation
        }
        return bytes.toByteArray()
    }
}

/**
 * Chromium's saved navigation list ("WebContentsState"), a base::Pickle: little
 * endian, every field starts at a multiple of four bytes.
 */
object NavigationState {

    private const val TRANSITION_LINK = 0

    /** URL and title of the entry the user was on, or null. */
    fun current(contents: ByteArray): Pair<String, String>? {
        val outer = Reader(contents)
        outer.int() // incognito flag
        val count = outer.int()
        val index = outer.int()
        if (count <= 0 || index !in 0 until count) return null
        repeat(count) { i ->
            val entry = Reader(outer.bytes(outer.int()))
            if (i == index) {
                entry.int()
                return entry.string() to entry.string16()
            }
        }
        return null
    }

    /** A list with a single page. The browser loads it when the user opens the tab. */
    fun single(url: String, title: String, visitedMillis: Long): ByteArray {
        val entry = Writer().apply {
            int(0) // index
            string(url)
            string16(title)
            string("") // page state: scroll position and form data
            int(TRANSITION_LINK)
            int(0) // no POST data
            string("") // referrer
            int(0) // old referrer policy
            string(url) // address before redirects
            int(0) // no desktop user agent
            long(ChromiumTime.fromMillis(visitedMillis))
            string16("") // search terms
            int(200) // HTTP status
            int(0) // referrer policy
            int(0) // no extra data
        }
        return Writer().apply {
            int(0) // not incognito
            int(1)
            int(0)
            val body = entry.finish()
            int(body.size)
            raw(body)
        }.finish()
    }

    private class Reader(bytes: ByteArray) {
        private val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            val size = getInt()
            if (size < 0 || size > remaining()) throw IllegalArgumentException("bad pickle size")
        }

        fun int(): Int = data.getInt()

        fun bytes(size: Int): ByteArray {
            if (size < 0 || size > data.remaining()) throw IllegalArgumentException("bad field size")
            val out = ByteArray(size).also { data.get(it) }
            val padding = (4 - size % 4) % 4
            data.position((data.position() + padding).coerceAtMost(data.limit()))
            return out
        }

        fun string(): String = String(bytes(int()), Charsets.UTF_8)
        fun string16(): String = String(bytes(int() * 2), Charsets.UTF_16LE)
    }

    private class Writer {
        private val body = ByteArrayOutputStream()

        fun int(value: Int) {
            for (shift in 0..24 step 8) body.write(value ushr shift)
        }

        fun long(value: Long) {
            for (shift in 0..56 step 8) body.write((value ushr shift).toInt())
        }

        fun raw(bytes: ByteArray) {
            body.write(bytes, 0, bytes.size)
            repeat((4 - bytes.size % 4) % 4) { body.write(0) }
        }

        fun string(text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            int(bytes.size)
            raw(bytes)
        }

        fun string16(text: String) {
            int(text.length)
            raw(text.toByteArray(Charsets.UTF_16LE))
        }

        fun finish(): ByteArray {
            val size = body.size()
            return byteArrayOf(
                size.toByte(), (size ushr 8).toByte(), (size ushr 16).toByte(), (size ushr 24).toByte()
            ) + body.toByteArray()
        }
    }
}

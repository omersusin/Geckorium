package com.omersusin.geckorium.core

/**
 * One id for each sentence that the engine can say to a person.
 *
 * The engine writes English sentences, because logs, reports and History rows
 * must stay readable without the app. [CoreMessages] finds the id again and the
 * screen shows the translation.
 */
enum class CoreMessageId {
    ROOT_REQUIRED,
    ENGINE_UNKNOWN,
    SCRIPT_FAILED,
    SAME_SOURCE_TARGET,
    SOURCE_PROFILE_MISSING,
    SOURCE_PLACES_MISSING,
    TARGET_HISTORY_MISSING,
    TARGET_HISTORY_MISSING_SHORT,
    TARGET_PROFILE_NOT_READY,
    BACKUP_CREATE_FAILED,
    BACKUP_RESTORED,
    ROLLBACK_INCOMPLETE,
    BACKUP_NOTE,
    PREPARE_EXTENSIONS_FAILED,
    WEBVIEW_SOURCE_UNSUPPORTED_TARGET,
    WEBVIEW_SOURCE_DATA_MISSING,
    WEBVIEW_NO_READABLE_DATA,
    CROSS_COMPLETED,
    WEBVIEW_COMPLETED,
    IMPORTED_GECKO,
    IMPORTED_CHROMIUM,
    BOOKMARKS_MERGED,
    COOKIES_IMPORTED,
    COOKIE_INTEGRITY_WARNING,
    PROFILE_COPIED,
    ITEM_ATTENTION,
    ITEM_ERRORS_RESTORE,
    ITEM_SKIPPED,
    MIGRATION_STOPPED_VALIDATION,
    MIGRATION_FAILED_RESTORED,
    MIGRATION_FAILED_ROLLBACK_INCOMPLETE,
    MIGRATION_CANCELLED_RESTORED,
    MIGRATION_CANCELLED_ROLLBACK_INCOMPLETE,
    PASSWORDS_NOT_CONVERTED,
    EXTENSIONS_NOT_CONVERTED,
    COOKIES_GOOGLE_ACCOUNT,
    TARGET_NO_EXTENSION_UI,
    NO_EXTENSIONS_UI,
    SOURCE_HISTORY_MISSING,
    SOURCE_BOOKMARKS_MISSING,
    SOURCE_HAS_NO_SELECTED_DATA,
    READ_DATA_FAILED,
    TARGET_NO_EXTENSION_UI_BUILD,
    EXTENSIONS_INVENTORIED,
    EXTENSIONS_ALREADY_INSTALLED,
    EXTENSIONS_SELECTED,
    EXTENSIONS_INELIGIBLE,
    EXTENSIONS_NONE_FOUND,
    EXTENSIONS_NONE_INVENTORY,
    EXTENSION_BRIDGE_SUMMARY,
    EXT_INSTALLED_NO_DATA,
    EXT_SETTINGS_IMPORTED,
    EXT_SETTINGS_IMPORT_FAILED,
    EXT_INSTALLED_MERGED,
    EXT_INSTALLED_PRESERVED,
    EXT_MERGE_IMPORTED_PRESERVED,
    EXT_PRESERVED_NO_NEW,
    EXT_NO_STORE_MATCH,
    EXT_STORE_LOOKUP_BLOCKED,
    EXT_CRX_CACHED,
    EXT_NO_STORAGE_DATA,
    EXT_BRIDGE_TIMEOUT,
    EXT_STORAGE_READ_FAILED,
    EXT_REPORT_PATH,
    EXT_BRIDGE_LOG_PATH,
    EXT_RAW_BACKUP_PATH,
    EXT_REPORT_FAILED,
    EXT_INVENTORY_FAILED,
    STORE_PAGES_OPENED,
    STORE_PAGES_FAILED,
    OPEN_TAB_LIST_PATH,
    TABS_FAILED,
    TABS_LAUNCHED_PARTIAL,
    TABS_REDATED,
    TABS_NOT_REDATED,
    TABS_NO_ACCESS_TIMES,
    WEBVIEW_TABS_NO_ACCESS_TIMES,
    TABS_NOT_ACCEPTED,
    TABS_OPENED_COUNT,
    TAB_DATES_DB_MISSING,
    TAB_DATES_WAIT,
    TAB_DATES_COPY_FAILED,
    TAB_DATES_REPAIR_FAILED,
    TAB_DATES_WRITE_FAILED,
    WEBVIEW_NO_HISTORY,
    WEBVIEW_NO_BOOKMARKS,
    WEBVIEW_NO_TABS,
    WEBVIEW_NO_COOKIES,
    WEBVIEW_NO_PASSWORDS,
    WEBVIEW_NO_EXTENSIONS,
    WEBVIEW_NO_TARGET_COOKIES,
    WEBVIEW_COOKIE_COPY_FAILED,
    WEBVIEW_COOKIE_IMPORT_FAILED,
    WEBVIEW_COOKIE_WRITE_FAILED,
    WEBVIEW_GOOGLE_COOKIES,
    WEBVIEW_ENCRYPTED_COOKIES,
    SOURCE_NO_COOKIE_DB,
    SOURCE_NO_COOKIE_DB_MIGRATE,
    SOURCE_COOKIES_UNREADABLE,
    SOURCE_COOKIE_READ_FAILED,
    SOURCE_NO_COOKIES,
    TARGET_COOKIES_WRITE_FAILED,
    GOOGLE_COOKIES,
    ENCRYPTED_COOKIES_SKIPPED,
    COOKIE_TRANSFER_FAILED,
    TARGET_NOT_GECKO_PLACES,
    TARGET_NOT_CHROMIUM_HISTORY,
    TARGET_NOT_GECKO_COOKIES,
    TARGET_NOT_CHROMIUM_COOKIES,
    OPEN_PLACES_FAILED,
    OPEN_HISTORY_FAILED,
    OPEN_COOKIE_DB_FAILED,
    GECKO_INTEGRITY_FAILED,
    CHROMIUM_INTEGRITY_FAILED,
    GECKO_IMPORT_FAILED,
    CHROMIUM_IMPORT_FAILED,
    INVALID_TIMESTAMPS,
    HISTORY_LIMIT,
    TABS_LIMIT,
    WEBVIEW_COOKIES_UNREADABLE,
    WEBVIEW_READONLY_TARGET,
    SCRIPT_EXTRACTION_FAILED,
    ENGINE_SELECTION_FAILED,
    EXT_MISSING_MANIFEST,
    EXT_MISSING_XPI,
    EXT_MISSING_CHROMIUM,
    EXT_CACHE_FAILED,
    EXT_DB_READ_FAILED,
    EXT_DB_OPEN_FAILED,
    EXT_DB_CREATE_PREP_FAILED,
    EXT_DB_CREATE_FAILED,
    EXT_DB_MERGE_FAILED,
    EXT_CONVERSION_EMPTY,
    EXT_LEVELDB_INVALID,
    EXT_DB_INSTALL_FAILED,
    EXT_CONVERSION_FAILED,
    EXT_STORAGE_JS_LEGACY,
    EXT_STORAGE_JS_MIGRATED,
    COULD_NOT_COPY_TARGET_PLACES,
    COULD_NOT_COPY_SOURCE_PLACES,
    COULD_NOT_WRITE_PLACES,
    COULD_NOT_WRITE_HISTORY,
    COULD_NOT_WRITE_BOOKMARKS,
    CROSS_ENGINE_ERROR,
    WEBVIEW_MIGRATION_ERROR,
    LEGACY_HISTORY_UNKNOWN,
    GENERIC_ERROR,

    // ---- Sentences of the current engine, see CoreMessages.SENTENCES ----
    SOURCE_NOT_READY,
    TARGET_NOT_READY,
    BACKUP_FAILED,
    NO_SPACE,
    CANCELLED,
    HISTORY_NONE,
    HISTORY_UNREADABLE,
    HISTORY_NOT_WRITTEN,
    BOOKMARKS_NONE,
    BOOKMARKS_UNREADABLE,
    BOOKMARKS_NOT_WRITTEN,
    BOOKMARKS_KNOWN,
    COOKIES_NONE,
    COOKIES_NO_STORE,
    COOKIES_UNREADABLE,
    COOKIES_NOT_WRITTEN,
    COOKIES_LOCKED,
    COOKIES_LEFT_OUT,
    COOKIES_GOOGLE,
    SITE_DATA_FAILED,
    PASSWORDS_NONE,
    PASSWORDS_AT_GOOGLE,
    PASSWORDS_SOURCE_LOCKED,
    PASSWORDS_TARGET_LOCKED,
    PASSWORDS_NOT_WRITTEN,
    PASSWORDS_IN_FILE,
    PASSWORDS_SOME_LOCKED,
    PASSWORDS_FILE_ROWS,
    PASSWORDS_KEPT,
    ADDRESSES_NONE,
    ADDRESSES_KNOWN,
    ADDRESSES_NO_STORE,
    ADDRESSES_NOT_WRITTEN,
    TABS_NONE,
    TABS_ALREADY_OPEN,
    TABS_NOT_WRITTEN,
    TABS_NOT_OPENED,
    TABS_NEW_DATES,
    EXT_NOT_COPIED,
    EXT_FROM_STORE,
    EXT_NOT_WRITTEN,
    EXT_SETTINGS_READY,
    SETTINGS_NOT_WRITTEN,
    ACCOUNT_NONE,
    ACCOUNT_LOCKED,
    ACCOUNT_NOT_WRITTEN
}

sealed interface CoreSegment {
    data class Text(val text: String) : CoreSegment
    data class Message(
        val id: CoreMessageId,
        val args: List<String>,
        val fallback: String = ""
    ) : CoreSegment
}

/**
 * The sentences of the engine, in both directions: [text] writes one, [parse]
 * recognises it.
 *
 * A new sentence needs four things: an id above, a line in [SENTENCES], a
 * string in both languages and a line in `coreMessageRes`. Write it so that it
 * is right for one item and for a thousand ("Tabs that were already open: 1").
 */
object CoreMessages {

    /** {0} stands for the first value, {1} for the second. */
    internal val SENTENCES: Map<CoreMessageId, String> = linkedMapOf(
        CoreMessageId.SOURCE_NOT_READY to
            "No browser data was found in {0}. Open {0} once, then try again.",
        CoreMessageId.TARGET_NOT_READY to
            "{0} has no profile yet. Open {0} once, finish its first steps, then try again.",
        CoreMessageId.BACKUP_FAILED to "The backup of {0} failed, so nothing was changed.",
        CoreMessageId.NO_SPACE to "The phone has too little free space. Needed: {0} MB, free: {1} MB.",
        CoreMessageId.CANCELLED to "The transfer was cancelled.",

        CoreMessageId.HISTORY_NONE to "{0} has no browsing history.",
        CoreMessageId.HISTORY_UNREADABLE to "The history of {0} could not be read.",
        CoreMessageId.HISTORY_NOT_WRITTEN to
            "The history could not be written. {0} keeps its old history.",
        CoreMessageId.BOOKMARKS_NONE to "{0} has no bookmarks.",
        CoreMessageId.BOOKMARKS_UNREADABLE to "The bookmarks of {0} could not be read.",
        CoreMessageId.BOOKMARKS_NOT_WRITTEN to
            "The bookmarks could not be written. {0} keeps its old bookmarks.",
        CoreMessageId.BOOKMARKS_KNOWN to "Bookmarks that were already in {1}: {0}.",

        CoreMessageId.COOKIES_NONE to "{0} has no website cookies.",
        CoreMessageId.COOKIES_NO_STORE to
            "{0} has not stored a cookie yet. Open a website in it, then transfer the cookies again.",
        CoreMessageId.COOKIES_UNREADABLE to
            "The cookies of {0} could not be read. Websites may ask you to sign in again.",
        CoreMessageId.COOKIES_NOT_WRITTEN to
            "The cookies could not be written. {0} keeps its old cookies.",
        CoreMessageId.COOKIES_LOCKED to
            "Locked cookies of {1}: {0}. Those websites will ask you to sign in again.",
        CoreMessageId.COOKIES_LEFT_OUT to
            "Cookies that stayed behind: {0} expired, {1} not valid, {2} bound to another website. Newer in the target: {3}.",
        CoreMessageId.COOKIES_GOOGLE to
            "Google sign-in cookies: {0}. Google may still ask you to sign in again.",
        CoreMessageId.SITE_DATA_FAILED to
            "The storage of websites could not be copied. Some websites may ask you to sign in again.",

        CoreMessageId.PASSWORDS_NONE to "{0} has no saved passwords.",
        CoreMessageId.PASSWORDS_AT_GOOGLE to
            "{0} keeps its passwords in Google Password Manager. Export them there to a file, then import the file in Geckorium.",
        CoreMessageId.PASSWORDS_SOURCE_LOCKED to "The passwords of {0} could not be unlocked.",
        CoreMessageId.PASSWORDS_TARGET_LOCKED to
            "The passwords of {0} could not be unlocked, so nothing was added. Open {0} once and try again.",
        CoreMessageId.PASSWORDS_NOT_WRITTEN to
            "The passwords could not be written. {0} keeps its old passwords.",
        CoreMessageId.PASSWORDS_IN_FILE to
            "{0} takes passwords only from a file. Passwords waiting: {1}.",
        CoreMessageId.PASSWORDS_SOME_LOCKED to
            "Passwords of {1} that could not be unlocked: {0}. They stayed behind.",
        CoreMessageId.PASSWORDS_FILE_ROWS to
            "Lines of the file without a website or a password: {0}. They stayed behind.",
        CoreMessageId.PASSWORDS_KEPT to
            "Passwords that were newer in {1}: {0}. They stayed as they are.",

        CoreMessageId.ADDRESSES_NONE to "{0} has no saved addresses.",
        CoreMessageId.ADDRESSES_KNOWN to "Addresses that were already in {1}: {0}.",
        CoreMessageId.ADDRESSES_NO_STORE to
            "{0} has no place for addresses yet. Open {0} once, then transfer the addresses again.",
        CoreMessageId.ADDRESSES_NOT_WRITTEN to
            "The addresses could not be written. {0} keeps its old addresses.",

        CoreMessageId.TABS_NONE to "{0} has no open tabs.",
        CoreMessageId.TABS_ALREADY_OPEN to "Tabs that were already open in {1}: {0}.",
        CoreMessageId.TABS_NOT_WRITTEN to
            "The open tabs could not be written. {0} keeps its old tabs.",
        CoreMessageId.TABS_NOT_OPENED to "Tabs that {1} did not open: {0}.",
        CoreMessageId.TABS_NEW_DATES to "{0} shows the moved tabs in its history with today's date.",

        CoreMessageId.EXT_NOT_COPIED to "Extensions that could not be copied: {0}.",
        CoreMessageId.EXT_FROM_STORE to "Extensions to install in {1}: {0}.",
        CoreMessageId.EXT_NOT_WRITTEN to
            "The extensions could not be copied. {0} keeps its old extensions.",
        CoreMessageId.EXT_SETTINGS_READY to
            "Extensions whose settings are already in {1}: {0}. They count as soon as the extension is installed.",

        CoreMessageId.SETTINGS_NOT_WRITTEN to
            "Some settings could not be written. {0} keeps its old ones there.",
        CoreMessageId.ACCOUNT_NONE to "{0} is not signed in to a Mozilla account.",
        CoreMessageId.ACCOUNT_LOCKED to
            "The account of {0} could not be unlocked. Sign in again in {1}.",
        CoreMessageId.ACCOUNT_NOT_WRITTEN to
            "The account could not be written. {0} keeps its old account.",

        CoreMessageId.ROOT_REQUIRED to "Root access is required.",
        CoreMessageId.ENGINE_UNKNOWN to "Could not determine the browser engine.",
        CoreMessageId.SAME_SOURCE_TARGET to "Source and target cannot be the same.",
        CoreMessageId.WEBVIEW_READONLY_TARGET to
            "WebView apps are read-only sources and cannot be a migration target.",
        CoreMessageId.SCRIPT_EXTRACTION_FAILED to "Script extraction failed.",
        CoreMessageId.ITEM_ATTENTION to "The main data was copied, but some items need attention.",
        CoreMessageId.GENERIC_ERROR to "Error: {0}"
    )

    private class Rule(val id: CoreMessageId, sentence: String) {
        /** Position in the text to number of the value. */
        private val order = PLACEHOLDER.findAll(sentence).map { it.groupValues[1].toInt() }.toList()
        private val parts = PLACEHOLDER.split(sentence)
        private val regex: Regex = run {
            val seen = HashMap<Int, Int>()
            Regex(buildString {
                parts.forEachIndexed { i, part ->
                    append(Regex.escape(part))
                    val value = order.getOrNull(i) ?: return@forEachIndexed
                    val first = seen[value]
                    // The same value twice must be the same text twice.
                    if (first != null) append("\\").append(first)
                    else {
                        seen[value] = seen.size + 1
                        append("(.+?)")
                    }
                }
            })
        }
        private val groups = order.distinct().let { distinct -> List(distinct.size) { distinct.indexOf(it) + 1 } }
        private val longest = parts.maxByOrNull { it.length }.orEmpty()

        fun match(line: String): CoreSegment.Message? {
            if (longest !in line) return null
            val hit = regex.matchEntire(line) ?: return null
            return CoreSegment.Message(id, groups.map { hit.groupValues[it] }, line)
        }
    }

    private val PLACEHOLDER = Regex("\\{(\\d)\\}")
    private val rules by lazy { SENTENCES.map { (id, sentence) -> Rule(id, sentence) } }

    fun text(id: CoreMessageId, vararg args: Any): String {
        val sentence = requireNotNull(SENTENCES[id]) { "No sentence for $id" }
        return PLACEHOLDER.replace(sentence) { oneLine(args[it.groupValues[1].toInt()].toString()) }
    }

    /** A line break in a browser's name would split the sentence in two. */
    private fun oneLine(value: String) = value.replace(BREAKS, " ").trim()

    private val BREAKS = Regex("\\s+")

    /** Splits text into known sentences and the rest. Text that nobody knows is returned unchanged. */
    fun parse(text: String): List<CoreSegment> {
        if (text.isEmpty()) return emptyList()
        synchronized(recent) { recent[text] }?.let { return it }
        val out = ArrayList<CoreSegment>()
        text.split('\n').forEachIndexed { i, line ->
            if (i > 0) out.add(CoreSegment.Text("\n"))
            if (line.isEmpty()) return@forEachIndexed
            val known = line.trim().let { trimmed -> rules.firstNotNullOfOrNull { it.match(trimmed) } }
            if (known != null) out.add(known) else out.addAll(LegacyMessages.parse(line))
        }
        synchronized(recent) { recent[text] = out }
        return out
    }

    /** A list asks for the same notes again with every frame of a scroll. */
    private val recent = object : LinkedHashMap<String, List<CoreSegment>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<CoreSegment>>) = size > 64
    }

    /** Stable IDs found in [text], in order. Useful for tests and diagnostics. */
    fun idsIn(text: String): List<CoreMessageId> =
        parse(text).filterIsInstance<CoreSegment.Message>().map { it.id }
}

package com.omersusin.geckorium.core

/**
 * Stable message IDs for user-visible core warnings, summaries and errors.
 * Core code keeps English technical text for logs and reports; the Android UI
 * parses that text into these IDs and renders localized EN/TR strings.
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
    GENERIC_ERROR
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
 * Deterministic English-text -> stable ID parser. It never logs or rewrites
 * sensitive data; unknown text is returned unchanged.
 */
object CoreMessages {

    private data class Rule(
        val regex: Regex,
        val build: (MatchResult) -> CoreSegment.Message
    )

    private fun r(
        pattern: String,
        id: CoreMessageId,
        vararg groups: Int
    ): Rule = Rule(Regex(pattern)) { match ->
        CoreSegment.Message(id, groups.map { match.groupValues[it].trim() }, match.value)
    }

    private val rules: List<Rule> = listOf(
        r("Root access is required[^\\n]*", CoreMessageId.ROOT_REQUIRED),
        r("Could not determine the browser engine[^\\n]*", CoreMessageId.ENGINE_UNKNOWN),
        r("Failed \\(exit=\\d+\\)\\.?", CoreMessageId.SCRIPT_FAILED),
        r("Source and target cannot be the same!?", CoreMessageId.SAME_SOURCE_TARGET),
        r("(.*?) profile not found for ([^ .\\n]+)\\. Open the source browser once, then retry\\.", CoreMessageId.SOURCE_PROFILE_MISSING, 1, 2),
        r("(.*?) places\\.sqlite not found for ([^ .\\n]+)\\. Open the source browser once, then retry\\.", CoreMessageId.SOURCE_PLACES_MISSING, 1, 2),
        r("[^.\\n]*History not found for ([^ .\\n]+)\\. Open the target browser once, finish its first-run/setup screen, browse a page, close it, then retry\\.", CoreMessageId.TARGET_HISTORY_MISSING, 1),
        r("([^.\\n]*?) History not found\\. Open the target browser once, then retry\\.", CoreMessageId.TARGET_HISTORY_MISSING_SHORT, 1),
        r("Target profile is not ready for ([^ .\\n]+)\\. Open the target browser once, complete any first-run/setup screen, close it, then retry\\..*", CoreMessageId.TARGET_PROFILE_NOT_READY, 1),
        r("Could not create a target backup\\. Migration stopped before changing ([^ .\\n]+)\\.", CoreMessageId.BACKUP_CREATE_FAILED, 1),
        r("The target was restored from (?:its )?backup: ([^\\n]+)", CoreMessageId.BACKUP_RESTORED, 1),
        r("Rollback incomplete; target backup: ([^\\n]+)", CoreMessageId.ROLLBACK_INCOMPLETE, 1),
        r("Backup: ([^\\n]+)", CoreMessageId.BACKUP_NOTE, 1),
        r("Could not prepare the selected extensions for transfer\\.", CoreMessageId.PREPARE_EXTENSIONS_FAILED),
        r("WebView sources can only migrate to Gecko or Chromium\\.", CoreMessageId.WEBVIEW_SOURCE_UNSUPPORTED_TARGET),
        r("Could not locate readable WebView source data for ([^ .\\n]+)\\. Open the source app once where supported, then retry\\.", CoreMessageId.WEBVIEW_SOURCE_DATA_MISSING, 1),
        r("No readable WebView data was found for the selected categories in ([^ .\\n]+)\\. Open the source app once where supported, then retry\\.", CoreMessageId.WEBVIEW_NO_READABLE_DATA, 1),
        r("Cross-engine migration completed\\.", CoreMessageId.CROSS_COMPLETED),
        r("WebView source transfer completed\\.", CoreMessageId.WEBVIEW_COMPLETED),
        r("Imported (\\d+) bookmark\\(s\\) and (\\d+) history visits \\((\\d+) URLs\\)\\.", CoreMessageId.IMPORTED_GECKO, 1, 2, 3),
        r("Imported (\\d+) history visits \\((\\d+) URLs\\)\\.", CoreMessageId.IMPORTED_CHROMIUM, 1, 2),
        r("(\\d+) new bookmark\\(s\\) were merged into ([^.(\\n]+?) \\((\\d+) duplicate or already-present bookmark\\(s\\) skipped\\)\\.", CoreMessageId.BOOKMARKS_MERGED, 1, 2, 3),
        r("Imported (\\d+) cookie\\(s\\) into ([^(\\n]+?)(?: \\((\\d+) skipped: (\\d+) blank fields, (\\d+) invalid host or path, (\\d+) expired, (\\d+) write errors; (\\d+) existing updated\\))?\\.?(?= Warning: cookie database integrity check failed\\.|$)", CoreMessageId.COOKIES_IMPORTED, 1, 2, 3, 4, 5, 6, 7, 8),
        r("Warning: cookie database integrity check failed\\.", CoreMessageId.COOKIE_INTEGRITY_WARNING),
        r("Profile data (?:was )?copied to (?:the )?target\\.?", CoreMessageId.PROFILE_COPIED),
        r("The main data was copied, but some items need attention\\.", CoreMessageId.ITEM_ATTENTION),
        r("The transfer finished with item errors\\. The target backup can be restored\\.", CoreMessageId.ITEM_ERRORS_RESTORE),
        r("One or more items were skipped; see the migration log\\.", CoreMessageId.ITEM_SKIPPED),
        r("Migration stopped before changing the target \\(exit=20\\)\\.", CoreMessageId.MIGRATION_STOPPED_VALIDATION),
        r("Migration failed; the target was restored from its backup \\(exit=21\\)\\.", CoreMessageId.MIGRATION_FAILED_RESTORED),
        r("Migration failed and the rollback is incomplete \\(exit=22\\)\\..*", CoreMessageId.MIGRATION_FAILED_ROLLBACK_INCOMPLETE, 0),
        r("Migration cancelled; the target was restored from its backup \\(exit=30\\)\\.", CoreMessageId.MIGRATION_CANCELLED_RESTORED),
        r("Migration cancelled and the rollback is incomplete \\(exit=31\\)\\..*", CoreMessageId.MIGRATION_CANCELLED_ROLLBACK_INCOMPLETE),
        r("Passwords are not converted cross-engine;.*", CoreMessageId.PASSWORDS_NOT_CONVERTED),
        r("Extension binaries are not converted cross-engine;.*", CoreMessageId.EXTENSIONS_NOT_CONVERTED),
        r("Website cookies are merged into the target so existing sessions stay signed in; (.*?)'s own Google account is managed by Android and is never copied\\.", CoreMessageId.COOKIES_GOOGLE_ACCOUNT, 1),
        r("Extensions: (.*?) \\(([^)]+)\\) does not load desktop extensions\\..*", CoreMessageId.TARGET_NO_EXTENSION_UI, 1, 2),
        r("Extensions: (.*?) does not expose an extension UI, so extension files were not copied\\. Use an extension-capable browser build\\.", CoreMessageId.NO_EXTENSIONS_UI, 1),
        r("(.*?) History not found; bookmarks will be imported if selected\\.", CoreMessageId.SOURCE_HISTORY_MISSING, 1),
        r("(.*?) Bookmarks file not found; history will be imported if selected\\.", CoreMessageId.SOURCE_BOOKMARKS_MISSING, 1),
        r("(.*?) has no (bookmarks or history|history|bookmarks) to import\\. Open .*?, browse a page or add a bookmark, then retry\\.", CoreMessageId.SOURCE_HAS_NO_SELECTED_DATA, 1, 2),
        r("Could not read (.*?) data: ([^\\n]+)", CoreMessageId.READ_DATA_FAILED, 1, 2),
        r("(.*?) may block extension installs depending on its build\\. An extension-capable Chromium build supports extension store packages, CRX files, and unpacked extensions\\.", CoreMessageId.TARGET_NO_EXTENSION_UI_BUILD, 1),
        r("No source extensions were found\\.", CoreMessageId.EXTENSIONS_NONE_FOUND),
        r("(\\d+) source extension\\(s\\) were inventoried\\. Store links and source data paths are in the extension report; Firefox -> Chromium also runs the storage bridge\\.", CoreMessageId.EXTENSIONS_INVENTORIED, 1),
        r("(\\d+) extension\\(s\\) are already installed in the target; their store links are hidden; matching settings are merged only for missing keys and existing target settings are preserved\\.", CoreMessageId.EXTENSIONS_ALREADY_INSTALLED, 1),
        r("(\\d+) of (\\d+) extension\\(s\\) are selected for transfer\\.", CoreMessageId.EXTENSIONS_SELECTED, 1, 2),
        r("(\\d+) extension\\(s\\) are not eligible on this pair; read the reason in the extension report\\.", CoreMessageId.EXTENSIONS_INELIGIBLE, 1),
        r("No source extensions were found to inventory\\.", CoreMessageId.EXTENSIONS_NONE_INVENTORY),
        r("Extension bridge: (\\d+) extension\\(s\\) had settings converted; (\\d+) were already installed in (.*?) \\((\\d+) with no transferable settings\\); (\\d+) CRX file\\(s\\) were downloaded\\. Store pages open after the tab restore; tap Add to .*? for matching extensions\\.", CoreMessageId.EXTENSION_BRIDGE_SUMMARY, 1, 2, 3, 4, 5),
        r("(.*?): already installed in the target; no transferable settings data", CoreMessageId.EXT_INSTALLED_NO_DATA, 1),
        r("(.*?): already installed in the target; settings imported in place.*", CoreMessageId.EXT_SETTINGS_IMPORTED, 1),
        r("(.*?): already installed in the target; settings could not be imported.*", CoreMessageId.EXT_SETTINGS_IMPORT_FAILED, 1),
        r("(.*?): already installed in the target; imported (\\d+) new setting\\(s\\); preserved (\\d+) existing target setting\\(s\\)", CoreMessageId.EXT_INSTALLED_MERGED, 1, 2, 3),
        r("(.*?): already installed in the target; existing settings preserved; no new settings imported", CoreMessageId.EXT_INSTALLED_PRESERVED, 1),
        r("(.*?): imported (\\d+) new setting\\(s\\); preserved (\\d+) existing target setting\\(s\\)", CoreMessageId.EXT_MERGE_IMPORTED_PRESERVED, 1, 2, 3),
        r("(.*?): existing target settings preserved; no new keys to import", CoreMessageId.EXT_PRESERVED_NO_NEW, 1),
        r("(.*?): no exact extension store match for (.*?); a store search page will open", CoreMessageId.EXT_NO_STORE_MATCH, 1, 2),
        r("(.*?): store lookup was blocked for (.*?); open manual search to choose the extension", CoreMessageId.EXT_STORE_LOOKUP_BLOCKED, 1, 2),
        r("(.*?): CRX downloaded to app-private cache; no shared-storage copy was made", CoreMessageId.EXT_CRX_CACHED, 1),
        r("(.*?): no storage\\.local data was found in the source browser", CoreMessageId.EXT_NO_STORAGE_DATA, 1),
        r("(.*?): extension bridge timed out\\.", CoreMessageId.EXT_BRIDGE_TIMEOUT, 1),
        r("(.*?): extension storage read failed: ([^\\n]+)", CoreMessageId.EXT_STORAGE_READ_FAILED, 1, 2),
        r("Extension report: ([^\\n]+)", CoreMessageId.EXT_REPORT_PATH, 1),
        r("Extension bridge log: ([^\\n]+)", CoreMessageId.EXT_BRIDGE_LOG_PATH, 1),
        r("Raw extension data backup: ([^\\n]+)", CoreMessageId.EXT_RAW_BACKUP_PATH, 1),
        r("Could not write the extension report to [^\\n]+\\.", CoreMessageId.EXT_REPORT_FAILED),
        r("Extension inventory failed: ([^\\n]+)", CoreMessageId.EXT_INVENTORY_FAILED, 1),
        r("Opened (\\d+) extension store/search page\\(s\\) in the target\\. Tap Add to (.*?) for each matching extension\\.", CoreMessageId.STORE_PAGES_OPENED, 1, 2),
        r("Could not open the extension store pages automatically\\. Use the links in the extension report\\.", CoreMessageId.STORE_PAGES_FAILED),
        r("Open-tab URL list: ([^\\n]+)", CoreMessageId.OPEN_TAB_LIST_PATH, 1),
        r("Open tabs could not be transferred: ([^\\n]+)", CoreMessageId.TABS_FAILED, 1),
        r("Open tabs were launched as new tabs in the target browser\\. Tab groups, pinned state, and per-tab back/forward history are not preserved\\.", CoreMessageId.TABS_LAUNCHED_PARTIAL),
        r("Restored (\\d+) open-tab history visit\\(s\\) to their original browsing dates instead of the migration time\\.", CoreMessageId.TABS_REDATED, 1),
        r("Open tabs could not be re-dated; they appear in the target history at migration time\\. Imported history still keeps its original dates\\.", CoreMessageId.TABS_NOT_REDATED),
        r("The source browser did not record access times for its open tabs, so they appear in the target history at migration time\\.", CoreMessageId.TABS_NO_ACCESS_TIMES),
        r("The WebView source did not record access times for its open tabs, so they appear in the target history at migration time\\.", CoreMessageId.WEBVIEW_TABS_NO_ACCESS_TIMES),
        r("The target browser did not accept any open-tab intents\\.", CoreMessageId.TABS_NOT_ACCEPTED),
        r("Opened (\\d+) of (\\d+) source tab\\(s\\) in the target browser\\.", CoreMessageId.TABS_OPENED_COUNT, 1, 2),
        r("Open-tab dates: target history database was not found\\.", CoreMessageId.TAB_DATES_DB_MISSING),
        r("Open-tab dates: target recorded (\\d+) of (\\d+) new tab visit\\(s\\) within (\\d+)s\\.", CoreMessageId.TAB_DATES_WAIT, 1, 2, 3),
        r("Open-tab dates: target history could not be copied for repair\\.", CoreMessageId.TAB_DATES_COPY_FAILED),
        r("Open-tab dates: repair failed \\(([^\\n]+)\\)\\.", CoreMessageId.TAB_DATES_REPAIR_FAILED, 1),
        r("Open-tab dates: repaired history could not be written back\\.", CoreMessageId.TAB_DATES_WRITE_FAILED),
        r("History is not available from this WebView source\\.", CoreMessageId.WEBVIEW_NO_HISTORY),
        r("Bookmarks are not available from this WebView source\\.", CoreMessageId.WEBVIEW_NO_BOOKMARKS),
        r("Open tabs are not available from this WebView source\\.", CoreMessageId.WEBVIEW_NO_TABS),
        r("Cookies are not available from this WebView source\\.", CoreMessageId.WEBVIEW_NO_COOKIES),
        r("Passwords are not available from WebView sources\\.", CoreMessageId.WEBVIEW_NO_PASSWORDS),
        r("Extensions are not available from WebView sources\\.", CoreMessageId.WEBVIEW_NO_EXTENSIONS),
        r("Target has no cookie database yet; WebView cookies were not imported\\. Open the target browser once and retry for cookies\\.", CoreMessageId.WEBVIEW_NO_TARGET_COOKIES),
        r("Could not copy the target cookie database; cookies were not imported\\.", CoreMessageId.WEBVIEW_COOKIE_COPY_FAILED),
        r("WebView cookie import failed: ([^\\n]+)", CoreMessageId.WEBVIEW_COOKIE_IMPORT_FAILED, 1),
        r("Could not write target cookies; WebView cookies were not imported\\.", CoreMessageId.WEBVIEW_COOKIE_WRITE_FAILED),
        r("Google sign-in cookies: (\\d+) were included in the WebView import\\. Open google\\.com in .*? and verify the session\\.", CoreMessageId.WEBVIEW_GOOGLE_COOKIES, 1),
        r("(\\d+) encrypted WebView cookie\\(s\\) were skipped( for [^;]+)?; those sites may ask you to sign in again\\.", CoreMessageId.WEBVIEW_ENCRYPTED_COOKIES, 1, 2),
        r("(.*?) has no cookie database yet; website sessions could not be imported\\.", CoreMessageId.SOURCE_NO_COOKIE_DB, 1),
        r("(.*?) has no cookie database; website sessions could not be imported\\.", CoreMessageId.SOURCE_NO_COOKIE_DB, 1),
        r("(.*?) has no cookie database yet; open it once, then migrate again for website sessions\\.", CoreMessageId.SOURCE_NO_COOKIE_DB_MIGRATE, 1),
        r("Could not read (.*?) cookies; website sessions were not imported\\.", CoreMessageId.SOURCE_COOKIES_UNREADABLE, 1),
        r("(.*?) cookie read failed: ([^\\n]+)", CoreMessageId.SOURCE_COOKIE_READ_FAILED, 1, 2),
        r("(.*?) returned no readable cookies; website sessions were not imported\\.", CoreMessageId.SOURCE_NO_COOKIES, 1),
        r("(.*?) returned no cookies; website sessions were not imported\\.", CoreMessageId.SOURCE_NO_COOKIES, 1),
        r("Could not write (.*?) cookies; website sessions were not imported\\.", CoreMessageId.TARGET_COOKIES_WRITE_FAILED, 1),
        r("Google sign-in cookies: (\\d+) were included in the import\\. Open google\\.com in (.*?) and verify the session\\..*", CoreMessageId.GOOGLE_COOKIES, 1, 2),
        r("(\\d+) encrypted (.*?) cookie\\(s\\) were skipped( for [^;]+)?; those sites may ask you to sign in again\\.", CoreMessageId.ENCRYPTED_COOKIES_SKIPPED, 1, 2, 3),
        r("Cookie transfer failed: ([^\\n]+)", CoreMessageId.COOKIE_TRANSFER_FAILED, 1),
        r("Target is not a Gecko places database\\. Open the target browser once, then retry\\.", CoreMessageId.TARGET_NOT_GECKO_PLACES),
        r("Target is not a Chromium History database\\. Open the target browser once, then retry\\.", CoreMessageId.TARGET_NOT_CHROMIUM_HISTORY),
        r("Target is not a Firefox cookie database\\.", CoreMessageId.TARGET_NOT_GECKO_COOKIES),
        r("Target is not a Chromium cookie database\\.", CoreMessageId.TARGET_NOT_CHROMIUM_COOKIES),
        r("Could not open target places\\.sqlite: ([^\\n]+)", CoreMessageId.OPEN_PLACES_FAILED, 1),
        r("Could not open target History: ([^\\n]+)", CoreMessageId.OPEN_HISTORY_FAILED, 1),
        r("Could not open the (?:Firefox|Chrome|target) cookie database: ([^\\n]+)", CoreMessageId.OPEN_COOKIE_DB_FAILED, 1),
        r("Imported data failed the Firefox places integrity check\\. Restore the target backup and retry\\.", CoreMessageId.GECKO_INTEGRITY_FAILED),
        r("Imported data failed the Chromium History integrity check\\. Restore the target backup and retry\\.", CoreMessageId.CHROMIUM_INTEGRITY_FAILED),
        r("Gecko import failed: ([^\\n]+)", CoreMessageId.GECKO_IMPORT_FAILED, 1),
        r("Chromium import failed: ([^\\n]+)", CoreMessageId.CHROMIUM_IMPORT_FAILED, 1),
        r("(\\d+) history row\\(s\\) without a valid timestamp were skipped\\.", CoreMessageId.INVALID_TIMESTAMPS, 1),
        r("History exceeded (\\d+) rows; extra rows were skipped\\.", CoreMessageId.HISTORY_LIMIT, 1),
        r("Open tabs exceeded (\\d+) rows; extra rows were skipped\\.", CoreMessageId.TABS_LIMIT, 1),
        r("WebView cookies could not be read\\.", CoreMessageId.WEBVIEW_COOKIES_UNREADABLE),
        r("WebView apps are read-only sources and cannot be a migration target\\.", CoreMessageId.WEBVIEW_READONLY_TARGET),
        r("Script extraction failed!?", CoreMessageId.SCRIPT_EXTRACTION_FAILED),
        r("Engine selection failed", CoreMessageId.ENGINE_SELECTION_FAILED),
        r("Extensions: (\\d+) of (\\d+) are missing from the target manifest \\(([^\\n]*)\\)\\. Open the target browser once and check its extensions screen\\.", CoreMessageId.EXT_MISSING_MANIFEST, 1, 2, 3),
        r("Extensions: (\\d+) target entr\\(y/ies\\) point to missing XPI files \\(([^\\n]*)\\)\\. The target profile is probably not the profile the browser opens\\.", CoreMessageId.EXT_MISSING_XPI, 1, 2),
        r("Extensions: (\\d+) of (\\d+) are missing from the target \\(([^\\n]*)\\)\\. Open the target browser once and check its extensions screen\\.", CoreMessageId.EXT_MISSING_CHROMIUM, 1, 2, 3),
        r("Could not prepare the extension cache; target preserved\\.", CoreMessageId.EXT_CACHE_FAILED),
        r("Could not read the existing extension database; target preserved\\.", CoreMessageId.EXT_DB_READ_FAILED),
        r("Existing extension database could not be opened; target preserved \\(([^\\n]+)\\)\\.", CoreMessageId.EXT_DB_OPEN_FAILED, 1),
        r("Could not prepare a new extension database; target preserved\\.", CoreMessageId.EXT_DB_CREATE_PREP_FAILED),
        r("Could not create an extension database; target preserved \\(([^\\n]+)\\)\\.", CoreMessageId.EXT_DB_CREATE_FAILED, 1),
        r("Could not merge the existing extension database: ([^\\n]+)", CoreMessageId.EXT_DB_MERGE_FAILED, 1),
        r("Extension data conversion produced no values\\.", CoreMessageId.EXT_CONVERSION_EMPTY),
        r("Chromium did not create a readable LevelDB; target preserved\\.", CoreMessageId.EXT_LEVELDB_INVALID),
        r("Could not install the extension database; target preserved\\.", CoreMessageId.EXT_DB_INSTALL_FAILED),
        r("Extension data conversion failed: ([^\\n]+)", CoreMessageId.EXT_CONVERSION_FAILED, 1),
        r("This Firefox build still uses storage\\.js; it may be an older snapshot than the IndexedDB data\\.", CoreMessageId.EXT_STORAGE_JS_LEGACY),
        r("Only the pre-migration storage\\.js\\.migrated file exists; values are an older snapshot\\.", CoreMessageId.EXT_STORAGE_JS_MIGRATED),
        r("Could not copy the target places\\.sqlite", CoreMessageId.COULD_NOT_COPY_TARGET_PLACES),
        r("Could not copy the source places\\.sqlite", CoreMessageId.COULD_NOT_COPY_SOURCE_PLACES),
        r("Could not write the target places\\.sqlite", CoreMessageId.COULD_NOT_WRITE_PLACES),
        r("Could not write the target History database", CoreMessageId.COULD_NOT_WRITE_HISTORY),
        r("Could not write the target Bookmarks file", CoreMessageId.COULD_NOT_WRITE_BOOKMARKS),
        r("Cross-engine error: ([^\\n]+)", CoreMessageId.CROSS_ENGINE_ERROR, 1),
        r("WebView migration error: ([^\\n]+)", CoreMessageId.WEBVIEW_MIGRATION_ERROR, 1),
        r("Legacy history entry had an unknown status; preserved as UNKNOWN\\.", CoreMessageId.LEGACY_HISTORY_UNKNOWN),
        r("Unrecognized legacy history line preserved as UNKNOWN\\.", CoreMessageId.LEGACY_HISTORY_UNKNOWN),
        r("Error: ([^\\n]+)", CoreMessageId.GENERIC_ERROR, 1)
    )

    fun parse(text: String): List<CoreSegment> {
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<CoreSegment>()
        var index = 0
        while (index < text.length) {
            var best: MatchResult? = null
            var bestRule: Rule? = null
            for (rule in rules) {
                val match = rule.regex.find(text, index) ?: continue
                val current = best
                if (current == null ||
                    match.range.first < current.range.first ||
                    (match.range.first == current.range.first &&
                        match.range.last > current.range.last)
                ) {
                    best = match
                    bestRule = rule
                }
            }
            val match = best
            val rule = bestRule
            if (match == null || rule == null || match.range.isEmpty()) {
                val rest = text.substring(index)
                if (rest.isNotEmpty()) out.add(CoreSegment.Text(rest))
                break
            }
            if (match.range.first > index) {
                out.add(CoreSegment.Text(text.substring(index, match.range.first)))
            }
            out.add(rule.build(match))
            index = match.range.last + 1
        }
        return out
    }

    /** Stable IDs found in [text], in order. Useful for tests and diagnostics. */
    fun idsIn(text: String): List<CoreMessageId> =
        parse(text).filterIsInstance<CoreSegment.Message>().map { it.id }
}

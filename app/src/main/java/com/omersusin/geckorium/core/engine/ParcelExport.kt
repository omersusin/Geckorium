package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionReader
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelSource
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.CookieReadResult
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.PasswordMover
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.root.RootHelper

/**
 * Reads one browser into a [Parcel] that another device can write into a
 * different browser. The same readers as in [TransferEngine], but no target, no
 * backup and no journal, because nothing on this phone changes.
 */
internal class ParcelExport(private val context: Context, private val cancelled: () -> Boolean) {

    /** What the ledger holds decides what is read. */
    suspend fun run(
        packageName: String,
        ledger: TransferLedger,
        diary: Diary,
        onProgress: suspend (MigrationResult.Progress) -> Unit
    ): Pair<MigrationResult, Parcel?> {
        var parcel: Parcel? = null
        val session = TransferSession(Workspace(context), ledger, diary, cancelled, onProgress)
        val result = session.run {
            RootFiles(context.cacheDir, TransferEngine.FOLDER, diary).use { files -> parcel = read(session, files, packageName) }
        }
        return result to parcel.takeIf { result !is MigrationResult.Failure }
    }

    private suspend fun read(session: TransferSession, files: RootFiles, packageName: String): Parcel {
        if (!RootHelper.checkRoot()) session.stop(CoreMessageId.ROOT_REQUIRED)
        session.diary.add(DiaryCode.SYSTEM, *DeviceFacts.of(context))
        session.step("Locate", "Looking at the browser", 5)
        if (!session.workspace.installScripts() || !session.workspace.beginLog("parcel")) session.stop(CoreMessageId.SCRIPT_EXTRACTION_FAILED)
        val source = BrowserPlaces(context, session, files).openSource(packageName, null)
        val place = source.place
        val engine = when (place) {
            is BrowserPlace.Gecko -> EngineKind.GECKO
            is BrowserPlace.Chromium -> EngineKind.CHROMIUM
            null -> EngineKind.WEBVIEW
        }
        session.diary.add(DiaryCode.BROWSER, "role" to "SOURCE", "engine" to engine, *DeviceFacts.browser(context, packageName))
        session.step("Close", "Closing the browser", 10)
        session.script.stop(listOf(packageName))

        val wanted = session.ledger.snapshot().map { it.category }
        var places = SavedPlaces(null, null)
        var cookies: CookieReadResult? = null
        var logins: LoginReadResult? = null
        var addresses: List<SavedAddress>? = null
        var tabs: List<PortableTab>? = null
        var extensions: List<BrowserExtension>? = null

        /** Counts what was read. An error costs only this category. */
        suspend fun part(category: TransferCategory, work: suspend () -> Pair<Int?, Int>) {
            if (category !in wanted) return
            session.step(category.name, category.name, 10 + 85 * wanted.indexOf(category) / wanted.size)
            session.category(listOf(category), CoreMessageId.GENERIC_ERROR, category.name) {
                val (items, unreadable) = work()
                session.diary.add(DiaryCode.READ, "category" to category, "items" to items, "unreadable" to unreadable)
                if (items == null) session.ledger.failed(category, "UNREADABLE")
                else session.ledger.moved(category, items.toLong(), unreadable.toLong())
            }
        }
        part(TransferCategory.HISTORY) {
            places = source.places(true, TransferCategory.BOOKMARKS in wanted)
            places.pages?.size to 0
        }
        part(TransferCategory.BOOKMARKS) {
            if (TransferCategory.HISTORY !in wanted) places = source.places(false, true)
            places.bookmarks?.bookmarkCount to 0
        }
        part(TransferCategory.COOKIES) {
            cookies = source.cookies() ?: CookieReadResult(emptyList())
            cookies?.cookies?.size to (cookies?.unreadable ?: 0)
        }
        part(TransferCategory.PASSWORDS) {
            val sealed = SealedValue(context, session, files)
            logins = place?.let { PasswordMover(files, sealed::open).read(it) } ?: LoginReadResult(emptyList())
            logins?.logins?.size to (logins?.unreadable ?: 0)
        }
        part(TransferCategory.ADDRESSES) {
            addresses = source.addresses().orEmpty()
            addresses?.size to 0
        }
        part(TransferCategory.EXTENSIONS) {
            extensions = place?.let { ExtensionReader(files).read(it) }.orEmpty()
            extensions?.size to 0
        }
        part(TransferCategory.OPEN_TABS) {
            tabs = source.tabs()
            tabs?.size to 0
        }
        return Parcel(
            ParcelSource(source.label, engine, "Android", System.currentTimeMillis()),
            places.pages, places.bookmarks, cookies?.cookies, logins?.logins, addresses, tabs, extensions
        )
    }
}

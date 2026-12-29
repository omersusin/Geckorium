package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.FirefoxAccountFiles
import com.omersusin.geckorium.core.capability.TransferCategory.FIREFOX_ACCOUNT
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.FenixSettings
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles

/** The signed-in Mozilla account, so that Firefox Sync goes on without a new sign-in. */
internal class AccountStep(
    private val session: TransferSession,
    private val files: RootFiles,
    private val sealed: SealedValue,
    private val source: BrowserPlace.Gecko,
    private val target: BrowserPlace.Gecko
) {
    private val owner = target.packageName
    private val from = "${source.profile.dataDir}/shared_prefs"
    private val to = "${target.profile.dataDir}/shared_prefs"

    suspend fun run() {
        val texts = FirefoxAccountFiles.PLAIN + FirefoxAccountFiles.SEALED
        val stored = texts.filter { !PrefsXml.get(files.pullText("$from/$it"), KEY).isNullOrBlank() }
        session.diary.add(
            DiaryCode.READ, "category" to FIREFOX_ACCOUNT, "plain" to stored.count { it in FirefoxAccountFiles.PLAIN },
            "sealed" to stored.count { it in FirefoxAccountFiles.SEALED }
        )
        if (stored.isEmpty()) {
            session.ledger.moved(FIREFOX_ACCOUNT, 0)
            return session.note(CoreMessageId.ACCOUNT_NONE, source.label)
        }
        // A locked state is the one in use. A plain file beside it can be years old.
        val state = stored.filter { it in FirefoxAccountFiles.SEALED }
            .firstNotNullOfOrNull { sealed.open(source.packageName, "$from/$it", KEY) }
            ?: stored.firstOrNull { it in FirefoxAccountFiles.PLAIN }?.let { PrefsXml.get(files.pullText("$from/$it"), KEY) }
        if (state == null) {
            session.ledger.failed(FIREFOX_ACCOUNT, CoreMessageId.ACCOUNT_LOCKED.name)
            return session.note(CoreMessageId.ACCOUNT_LOCKED, source.label, target.label)
        }
        check(files.ensureDir(to, owner)) { "No folder" }
        check(files.pushText(PrefsXml.put(null, KEY, state), "$to/${FirefoxAccountFiles.STATE}", owner)) { "Not written" }
        // Android reads a leftover ".bak" file instead of the file itself.
        for (name in FirefoxAccountFiles.REPLACED.flatMap { listOf(it, "$it.bak") } + "${FirefoxAccountFiles.STATE}.bak") {
            files.delete("$to/$name")
        }
        companions()
        signedIn()
        session.show("Account: moved")
        session.diary.add(DiaryCode.MERGE, "category" to FIREFOX_ACCOUNT, "added" to 1)
        session.ledger.moved(FIREFOX_ACCOUNT, 1)
    }

    private suspend fun companions() {
        val uid = BrowserPaths.uid(owner) ?: return
        val present = BrowserPaths.existsAll(FirefoxAccountFiles.COMPANIONS.map { "$from/$it" })
        session.diary.add(DiaryCode.READ, "category" to FIREFOX_ACCOUNT, "companions" to present.size, "of" to FirefoxAccountFiles.COMPANIONS.size)
        session.script.copy(present.map { CopyItem(it, "$to/${it.substringAfterLast('/')}", "account") }, uid, files)
    }

    /** The settings screen asks this switch first and the account only then. */
    private suspend fun signedIn() {
        val sync = FenixSettings.syncChoices(files.pullText("$from/fenix_preferences.xml"))
        for (name in listOf("fenix_preferences.xml", "${owner}_preferences.xml")) {
            val old = files.pullText("$to/$name") ?: continue
            val changes = sync + (SIGNED_IN to PrefsXml.boolean(SIGNED_IN, true))
            files.pushText(PrefsXml.merge(old, changes), "$to/$name", owner)
        }
    }

    private companion object {
        const val KEY = FirefoxAccountFiles.KEY
        const val SIGNED_IN = "pref_key_fxa_signed_in"
    }
}

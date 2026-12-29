package com.omersusin.geckorium.core.engine

import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.LevelDb
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.WebsiteData
import com.omersusin.geckorium.core.portable.open
import com.omersusin.geckorium.core.portable.write
import com.omersusin.geckorium.root.RootHelper

/**
 * What websites keep on the phone besides cookies: localStorage and IndexedDB.
 * Many websites remember there who is signed in, so cookies alone would not be
 * enough. The formats of the two engines have nothing in common, so this works
 * inside one engine only.
 *
 * Websites that the target already knows stay as they are. [WebsiteData]
 * excludes extension and internal origins from website storage.
 */
internal class SiteDataStep(
    private val session: TransferSession,
    private val files: RootFiles,
    private val source: BrowserPlace,
    private val target: BrowserPlace
) {
    /** False when something could not be written. */
    suspend fun run(): Boolean {
        val from = source
        val to = target
        return when {
            from is BrowserPlace.Gecko && to is BrowserPlace.Gecko ->
                gecko(from.profile.profileDir ?: return true, to.profile.profileDir ?: return true)
            from is BrowserPlace.Chromium && to is BrowserPlace.Chromium -> chromium(from.profile, to.profile)
            else -> true
        }
    }

    private suspend fun gecko(from: String, to: String): Boolean {
        val known = files.names("$to/$GECKO").toSet()
        val new = files.names("$from/$GECKO").filter { WebsiteData.isWebsiteFolder(it) && it !in known }
        val done = copy("$from/$GECKO", "$to/$GECKO", new)
        if (done && new.isNotEmpty()) QuotaCache.forget(files, to, target.packageName)
        return done
    }

    private suspend fun chromium(from: ChromiumProfile, to: ChromiumProfile): Boolean {
        val known = files.names("${to.profileDir}/$DATABASES").toSet()
        val new = files.names("${from.profileDir}/$DATABASES").filter { name ->
            WebsiteData.isWebsiteFolder(name) && name.endsWith(DATABASE) && name !in known
        }
        // Big values of a database are in a second folder with nearly the same name.
        val blobs = files.names("${from.profileDir}/$DATABASES").filter { it.removeSuffix(BLOBS) + DATABASE in new }
        val databases = copy("${from.profileDir}/$DATABASES", "${to.profileDir}/$DATABASES", new + blobs)
        return localStorage("${from.profileDir}/$LOCAL_STORAGE", "${to.profileDir}/$LOCAL_STORAGE") && databases
    }

    /** One LevelDB for all websites, so it is merged and not copied. */
    private suspend fun localStorage(from: String, to: String): Boolean {
        val names = files.names(from)
        if (names.isEmpty() || !fits(listOf(from))) return true
        val old = files.local("site_storage_source")
        val new = files.local("site_storage_target")
        return try {
            files.pullAll(from, names, old.name)
            new.mkdirs()
            files.pullAll(to, files.names(to), new.name)
            val added = try {
                LevelDb.mergeLocalStorage(old, new)
            } catch (e: Exception) {
                session.show("Website storage could not be read: ${e.javaClass.simpleName}")
                session.diary.error("LOCAL_STORAGE", e)
                return false
            }
            session.show("Website storage: $added websites added")
            session.diary.add(DiaryCode.MERGE, "category" to "SITE_DATA", "part" to "LOCAL_STORAGE", "added" to added)
            val uid = BrowserPaths.uid(target.packageName) ?: return false
            added == 0 || session.script.copy(listOf(CopyItem(new.absolutePath, to, "website-storage")), uid, files).ok
        } finally {
            old.deleteRecursively()
            new.deleteRecursively()
        }
    }

    /** Folder names are addresses of websites, so labels are numbers. */
    private suspend fun copy(from: String, to: String, names: List<String>): Boolean {
        if (names.isEmpty()) return true
        if (!fits(names.map { "$from/$it" })) return false
        val uid = BrowserPaths.uid(target.packageName) ?: return false
        session.show("Website storage: copying ${names.size} folders")
        val items = names.mapIndexed { i, name -> CopyItem("$from/$name", "$to/$name", "website-${i + 1}") }
        val result = session.script.copy(items, uid, files)
        session.diary.add(DiaryCode.PUSH, "category" to "SITE_DATA", "folders" to names.size, "ok" to result.ok)
        session.checkCancelled()
        return result.ok
    }

    /** Offline copies of websites can be bigger than the phone's free space. Then they stay behind. */
    private suspend fun fits(paths: List<String>): Boolean {
        var used = 0L
        for (chunk in paths.chunked(200)) {
            RootHelper.exec("du -sk ${chunk.joinToString(" ") { BrowserPaths.q(it) }} 2>/dev/null").outputLines
                .forEach { used += it.trim().substringBefore('\t').trim().toLongOrNull() ?: 0 }
        }
        val free = RootHelper.exec("df -k /data 2>/dev/null | tail -1 | tr -s ' ' | cut -d' ' -f4").stdout.trim().toLongOrNull()
        val fits = free == null || StorageSpacePolicy.requiredKb(used) < free
        session.diary.add(DiaryCode.READ, "category" to "SITE_DATA", "folders" to paths.size, "used_kb" to used, "free_kb" to free, "fits" to fits)
        if (!fits) session.show("Website storage is too big: $used KB")
        return fits
    }

    private companion object {
        const val GECKO = "storage/default"
        const val DATABASES = "IndexedDB"
        const val DATABASE = ".indexeddb.leveldb"
        const val BLOBS = ".indexeddb.blob"
        const val LOCAL_STORAGE = "Local Storage/leveldb"
    }
}

/**
 * Firefox remembers in storage.sqlite which folders storage/default holds.
 * After folders were added it has to look again, or it treats them as damaged.
 */
internal object QuotaCache {
    suspend fun forget(files: RootFiles, profile: String, owner: String) {
        val path = "$profile/storage.sqlite"
        val copy = files.pull(path, "quota.sqlite") ?: return
        open(copy, SQLiteDatabase.OPEN_READWRITE).use { db -> db.write { db.execSQL("UPDATE cache SET valid = 0") } }
        files.push(copy, path, owner)
    }
}

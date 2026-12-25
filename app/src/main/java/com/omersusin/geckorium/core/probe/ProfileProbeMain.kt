package com.omersusin.geckorium.core.probe

import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.capability.TransferCategory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.system.exitProcess

/**
 * Runs as root through `app_process`, outside the app process:
 *
 * `CLASSPATH=base.apk app_process /system/bin …ProfileProbeMain WORKDIR KIND=PATH…`
 *
 * It copies each database to a private folder, counts rows there, prints one
 * COUNT line per category and deletes the copy. The browser's own files are
 * only read; SQLite never opens them in place, because that could create a
 * `-shm` file with the wrong owner.
 *
 * R8: this class is started by name, see proguard-rules.pro.
 */
object ProfileProbeMain {

    /** Bigger databases would make the check slower than it is useful. */
    private const val MAX_BYTES = 600L * 1024 * 1024
    private const val MAX_TEXT = 64L * 1024 * 1024

    @JvmStatic
    fun main(args: Array<String>) {
        val work = args.firstOrNull()?.let(::File)
        if (work == null || !work.isAbsolute) exitProcess(3)
        val folder = File(work, "probe_${android.os.Process.myPid()}")
        try {
            folder.mkdirs()
            folder.setReadable(false, false)
            folder.setReadable(true, true)
            folder.setExecutable(false, false)
            folder.setExecutable(true, true)
            for (arg in args.drop(1)) {
                val kind = ProfileCounts.Kind.entries
                    .firstOrNull { it.name == arg.substringBefore('=') } ?: continue
                val source = File(arg.substringAfter('=', ""))
                if (!source.isFile) {
                    kind.emptyWithoutFile?.let { print(it, 0) }
                    continue
                }
                // One unreadable file must not hide the other numbers.
                runCatching { count(kind, source, folder) }
                    .onFailure { System.err.println("${kind.name}: ${it.javaClass.simpleName}") }
            }
        } finally {
            folder.deleteRecursively()
        }
        // Binder threads of app_process keep the VM alive without this.
        exitProcess(0)
    }

    private fun count(kind: ProfileCounts.Kind, source: File, folder: File) {
        when (kind) {
            ProfileCounts.Kind.CHROMIUM_BOOKMARKS -> print(
                TransferCategory.BOOKMARKS,
                ProfileCounts.chromiumBookmarks(text(source))
            )
            ProfileCounts.Kind.GECKO_TABS -> print(
                TransferCategory.OPEN_TABS,
                ProfileCounts.geckoTabs(text(source))
            )
            ProfileCounts.Kind.CHROMIUM_TABS -> print(
                TransferCategory.OPEN_TABS,
                FileInputStream(source).use { ProfileCounts.chromiumTabs(it.readNBytesCompat(16)) }
            )
            else -> countRows(kind, source, folder)
        }
    }

    private fun countRows(kind: ProfileCounts.Kind, source: File, folder: File) {
        if (source.length() > MAX_BYTES) return
        val copy = File(folder, kind.name)
        for (suffix in listOf("", "-wal")) {
            val from = File(source.path + suffix)
            if (from.isFile) copy(from, File(copy.path + suffix))
        }
        SQLiteDatabase.openDatabase(
            copy.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        ).use { db ->
            for ((category, options) in ProfileCounts.queries(kind)) {
                val value = options.firstNotNullOfOrNull { sql ->
                    runCatching {
                        db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getLong(0) else null }
                    }.getOrNull()
                } ?: continue
                print(category, value)
            }
        }
        folder.listFiles().orEmpty().filter { it.name.startsWith(kind.name) }.forEach { it.delete() }
    }

    private fun print(category: TransferCategory, count: Long) =
        println(ProfileCounts.line(category, count))

    private fun text(file: File): String {
        require(file.length() <= MAX_TEXT)
        return file.readText()
    }

    private fun copy(from: File, to: File) {
        FileInputStream(from).use { input -> FileOutputStream(to).use { input.copyTo(it, 1 shl 20) } }
    }

    private fun FileInputStream.readNBytesCompat(limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var read = 0
        while (read < limit) {
            val n = read(buffer, read, limit - read)
            if (n < 0) break
            read += n
        }
        return buffer.copyOf(read)
    }
}

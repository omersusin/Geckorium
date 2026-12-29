package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserFiles
import com.omersusin.geckorium.core.portable.isSqlite
import com.omersusin.geckorium.core.sql.Sql
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Carries files between a browser and a private work folder.
 *
 * The browser's files are never opened with SQLite, not even for reading,
 * because SQLite could write to them. [push] asks [backup] to keep the old
 * file first. Without a backup nothing can be written.
 */
class PcFiles(machine: Machine, private val diary: Diary, private val backup: PcBackup? = null) : BrowserFiles {

    private val dir: File = machine.newWorkFolder()
    private val described = HashSet<String>()

    override fun local(name: String) = File(dir, name).also { it.parentFile.mkdirs() }

    override suspend fun pull(source: String, name: String): File? {
        val from = File(source)
        val to = local(name)
        val start = System.nanoTime()
        fun failed(why: String): File? {
            diary.add(DiaryCode.PULL_FAILED, "file" to safeName(from), "why" to why)
            return null
        }
        if (!from.isFile) return failed("MISSING")
        if (from.length() == 0L) return failed("EMPTY")
        try {
            for (end in listOf("", "-wal", "-journal", "-shm")) File(to.path + end).delete()
            // Never copy -shm: it is shared memory that SQLite rebuilds.
            for (end in listOf("", "-wal", "-journal")) {
                val part = File(from.path + end)
                if (part.isFile) part.copyTo(File(to.path + end), overwrite = true)
            }
        } catch (_: IOException) {
            return failed("ACCESS")
        }
        val database = isSqlite(to)
        if (database && !foldAndCheck(to)) return failed("DAMAGED")
        diary.add(
            DiaryCode.PULL, "file" to safeName(from), "bytes" to to.length(), "database" to database,
            "ms" to (System.nanoTime() - start) / 1_000_000
        )
        if (database && described.add(source)) diary.schema(safeName(from), to)
        return to
    }

    /** Afterwards the copy is one file that is complete without -wal. */
    private fun foldAndCheck(file: File): Boolean = try {
        Sql.driver.open(file, SqlDb.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA quick_check", null).use { it.moveToFirst() && it.getString(0) == "ok" }
        }
    } catch (_: Exception) {
        false
    }

    override suspend fun pullText(source: String): String? {
        val copy = pull(source, "text-${described.size}-${File(source).name}") ?: return null
        return try { copy.readText() } finally { copy.delete() }
    }

    suspend fun pullBytes(source: String): ByteArray? {
        val copy = pull(source, "bytes-${File(source).name}") ?: return null
        return try { copy.readBytes() } finally { copy.delete() }
    }

    override suspend fun pullAll(sourceDir: String, names: List<String>, into: String): Map<String, File> =
        names.mapNotNull { name -> pull("$sourceDir/$name", "$into/$name")?.let { name to it } }.toMap()

    override suspend fun push(local: File, target: String, packageName: String): Boolean {
        val to = File(target)
        val keeper = backup ?: error("There is no backup")
        val start = System.nanoTime()
        return try {
            // The side files belong to the old content, so the backup needs them too.
            for (end in listOf("", "-wal", "-journal")) keeper.keep(File(to.path + end))
            PcBackup.removeSideFiles(to)
            PcBackup.replace(local, to)
            diary.add(DiaryCode.PUSH, "file" to safeName(to), "bytes" to to.length(), "ms" to (System.nanoTime() - start) / 1_000_000)
            true
        } catch (e: IOException) {
            diary.add(DiaryCode.PUSH_FAILED, "file" to safeName(to), "why" to e.javaClass.simpleName, "free_mb" to to.parentFile.usableSpace / 1_000_000)
            false
        }
    }

    override suspend fun pushText(text: String, target: String, packageName: String): Boolean =
        pushBytes(text.toByteArray(), target)

    suspend fun pushBytes(bytes: ByteArray, target: String): Boolean {
        val file = local("push")
        return try {
            file.writeBytes(bytes)
            push(file, target, "")
        } finally {
            file.delete()
        }
    }

    override suspend fun pushNew(files: List<File>, targetDir: String, packageName: String): Boolean =
        files.all { push(it, "$targetDir/${it.name}", packageName) }

    override suspend fun ensureDir(path: String, packageName: String): Boolean = File(path).let { it.isDirectory || it.mkdirs() }

    override suspend fun delete(path: String) {
        val file = File(path)
        if (!file.exists()) return
        (backup ?: error("There is no backup")).keep(file)
        Files.deleteIfExists(file.toPath())
    }

    override suspend fun names(dir: String): List<String> = File(dir).list().orEmpty().toList()

    override suspend fun existing(paths: List<String>): Set<String> = paths.filterTo(HashSet()) { File(it).exists() }

    /** Fixed names of browser files are fine in a log. Session files have only a time in the name. */
    private fun safeName(file: File) = file.name

    override fun close() {
        dir.deleteRecursively()
    }
}

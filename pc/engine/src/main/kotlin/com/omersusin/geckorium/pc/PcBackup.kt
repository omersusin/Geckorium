package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * The old version of every file that a transfer changes.
 *
 * [keep] saves a file directly before its first change and writes the list to
 * the disk. So the backup is complete at every moment, also when the computer
 * loses power, and it costs only the space of the changed files.
 *
 * Folder: manifest.json, and files/0, files/1, … The files stay encrypted the way
 * the browser had them.
 */
class PcBackup private constructor(
    val folder: File,
    val browserLabel: String,
    val profileFolder: File,
    val browserRoot: File,
    val createdMillis: Long,
    private val entries: LinkedHashMap<String, Entry>
) {
    /** [file] is null when the browser did not have it. Restoring deletes it then. */
    private class Entry(val path: String, val file: String?, val sha256: String?)

    val id: String get() = folder.name
    val fileCount: Int get() = entries.size
    val bytes: Long get() = File(folder, "files").listFiles().orEmpty().sumOf { it.length() }

    fun keep(target: File) {
        val path = target.absolutePath
        if (path in entries) return
        val entry = if (!target.exists()) Entry(path, null, null) else {
            val name = entries.size.toString()
            val copy = File(folder, "files/$name")
            Files.copy(target.toPath(), copy.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
            val sum = sha256(copy)
            check(sum == sha256(target)) { "The backup differs from the file" }
            Entry(path, name, sum)
        }
        entries[path] = entry
        save()
    }

    /** Puts everything back. Checks all copies first, so it never starts with a damaged backup. */
    fun restore(before: (File) -> Unit = {}): Boolean {
        for (entry in entries.values) {
            if (entry.file != null && sha256(File(folder, "files/${entry.file}")) != entry.sha256) return false
        }
        for (entry in entries.values) before(File(entry.path))
        var ok = true
        fun attempt(work: () -> Unit) = try { work() } catch (_: IOException) { ok = false }
        // First everything new goes away. A new -wal next to an old database would damage it.
        // The side files that the old database had are entries of their own and come back below.
        for (entry in entries.values) attempt {
            removeSideFiles(File(entry.path))
            if (entry.file == null) Files.deleteIfExists(Path.of(entry.path))
        }
        for (entry in entries.values) if (entry.file != null) attempt { replace(File(folder, "files/${entry.file}"), File(entry.path)) }
        return ok
    }

    private fun save() {
        val json = JSONObject().put("format", 1).put("browser", browserLabel).put("profile", profileFolder.path)
            .put("root", browserRoot.path).put("created", createdMillis)
            .put("files", JSONArray().also { all ->
                for (e in entries.values) all.put(JSONObject().put("path", e.path).put("copy", e.file ?: JSONObject.NULL).put("sha256", e.sha256 ?: JSONObject.NULL))
            })
        val next = File(folder, "manifest.next")
        next.writeText(json.toString(1))
        Files.move(next.toPath(), File(folder, MANIFEST).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun delete() {
        folder.deleteRecursively()
    }

    companion object {
        private const val MANIFEST = "manifest.json"

        private fun home(machine: Machine) = File(machine.ownFolder, "backups")

        fun begin(machine: Machine, profile: PcProfile, nowMillis: Long): PcBackup {
            val name = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(java.time.ZoneId.systemDefault())
                .format(java.time.Instant.ofEpochMilli(nowMillis))
            var folder = File(home(machine), name)
            var number = 1
            while (folder.exists()) folder = File(home(machine), "$name-${++number}")
            Machine.privateFolder(machine.ownFolder.toPath())
            Machine.privateFolder(home(machine).toPath())
            Machine.privateFolder(folder.toPath())
            Machine.privateFolder(File(folder, "files").toPath())
            return PcBackup(folder, profile.label, profile.folder, profile.browser.root, nowMillis, LinkedHashMap()).also { it.save() }
        }

        /** Newest first. Folders without a readable list are left out. */
        fun list(machine: Machine): List<PcBackup> =
            home(machine).listFiles().orEmpty().filter { it.isDirectory }.mapNotNull(::read).sortedByDescending { it.createdMillis }

        private fun read(folder: File): PcBackup? = try {
            val json = JSONObject(File(folder, MANIFEST).readText())
            val files = json.getJSONArray("files")
            val entries = LinkedHashMap<String, Entry>()
            for (i in 0 until files.length()) {
                val row = files.getJSONObject(i)
                fun text(name: String) = if (row.isNull(name)) null else row.getString(name)
                entries[row.getString("path")] = Entry(row.getString("path"), text("copy"), text("sha256"))
            }
            if (json.getInt("format") != 1) null
            else PcBackup(folder, json.getString("browser"), File(json.getString("profile")), File(json.getString("root")), json.getLong("created"), entries)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }

        /**
         * Puts [backup] back and returns a backup of what was there, so this can be undone as well.
         * Throws [PcStopped] when that is not possible.
         */
        fun undo(machine: Machine, backup: PcBackup, diary: Diary): PcBackup {
            val label = backup.browserLabel
            val profile = BrowserFinder(machine).find().flatMap { it.profiles }.firstOrNull { it.folder.absoluteFile == backup.profileFolder.absoluteFile }
                ?: throw PcStopped(PcStopped.Reason.BACKUP_BROWSER_GONE, label)
            if (RunningCheck.isRunning(profile, machine.os)) throw PcStopped(PcStopped.Reason.TARGET_RUNNING, profile.browser.label)
            val present = begin(machine, profile, System.currentTimeMillis())
            val ok = backup.restore { target -> listOf("", "-wal", "-journal").forEach { present.keep(File(target.path + it)) } }
            diary.add(DiaryCode.RESTORE, "ok" to ok, "files" to backup.fileCount)
            if (!ok) throw PcStopped(PcStopped.Reason.RESTORE_INCOMPLETE, label)
            return present
        }

        internal fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** Changes of the old file that SQLite would add to the new one. */
        internal fun removeSideFiles(target: File) {
            for (end in listOf("-wal", "-shm", "-journal")) Files.deleteIfExists(Path.of(target.path + end))
        }

        /**
         * The new file is written beside the old one, flushed, checked and moved
         * over it. Whatever happens, the browser has either the old or the new file.
         */
        internal fun replace(from: File, target: File) {
            val next = File(target.parentFile, target.name + ".geckorium-new")
            try {
                val rights = try { Files.getPosixFilePermissions(target.toPath()) } catch (_: Exception) { null }
                Files.copy(from.toPath(), next.toPath(), StandardCopyOption.REPLACE_EXISTING)
                java.nio.channels.FileChannel.open(next.toPath(), StandardOpenOption.WRITE).use { it.force(true) }
                if (rights != null) Files.setPosixFilePermissions(next.toPath(), rights)
                if (sha256(next) != sha256(from)) throw IOException("Copy differs")
                Files.move(next.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(next.toPath())
            }
        }
    }
}

package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.SafeDbSwap
import com.omersusin.geckorium.core.SqliteSnapshot
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.diary.safeFileName
import com.omersusin.geckorium.root.CommandResult
import com.omersusin.geckorium.root.RootHelper
import java.io.File

/**
 * Carries files between a browser's private folder and this app.
 *
 * Root copies a file into one private folder below the app cache. The app
 * reads or changes it there and root puts it back. [close] deletes the folder,
 * so decrypted data never outlives a transfer.
 */
class RootFiles(cacheDir: File, name: String, private val diary: Diary? = null) : BrowserFiles {

    val dir = File(cacheDir, name)
    private val uids = HashMap<String, String?>()
    private val described = HashSet<String>()

    /** A path inside the private folder. */
    override fun local(name: String): File {
        dir.mkdirs()
        return File(dir, name)
    }

    /**
     * Copies one file. SQLite side files come along and are folded into the
     * copy. Returns null when the source is missing, empty or damaged.
     */
    override suspend fun pull(source: String, name: String): File? {
        val dest = local(name)
        // Never copy -shm: it is shared memory that SQLite rebuilds.
        val from = BrowserPaths.q(source)
        val to = BrowserPaths.q(dest.absolutePath)
        val uid = android.os.Process.myUid()
        val start = System.nanoTime()
        val copied = root(
            "copy ${safeFileName(source)}",
            "stat -c '%a %u %C' $from 2>/dev/null || echo; " +
                "for s in '' -shm -wal -journal; do rm -f $to\"\$s\"; done; " +
                "for s in '' -wal -journal; do " +
                "if [ -f $from\"\$s\" ]; then cp -f $from\"\$s\" $to\"\$s\" && " +
                "chown $uid:$uid $to\"\$s\" && chmod 600 $to\"\$s\"; fi; done"
        )
        val rights = copied.stdout.lineSequence().firstOrNull()?.trim()?.replace(':', '.')?.ifEmpty { null }
        if (!dest.isFile || dest.length() <= 0) {
            val why = if (rights == null) "MISSING" else if (dest.isFile) "EMPTY" else "ACCESS"
            diary?.add(
                DiaryCode.PULL_FAILED, "file" to safeFileName(source), "why" to why, "rights" to rights, "exit" to copied.exitCode
            )
            return null
        }
        val wal = File(dest.path + "-wal").length()
        val database = isSqlite(dest)
        if (database && !SqliteSnapshot.checkpointAndCheck(dest.absolutePath, fullIntegrity = false).ok) {
            diary?.add(
                DiaryCode.PULL_FAILED, "file" to safeFileName(source), "why" to "DAMAGED", "rights" to rights,
                "bytes" to dest.length(), "wal_bytes" to wal
            )
            return null
        }
        diary?.add(
            DiaryCode.PULL, "file" to safeFileName(source), "bytes" to dest.length(), "wal_bytes" to wal, "database" to database,
            "rights" to rights, "ms" to millisSince(start)
        )
        if (database && described.add(source)) diary?.schema(safeFileName(source), dest)
        return dest
    }

    /** Text of a small file, or null. Not limited by the size of a command's output. */
    override suspend fun pullText(source: String): String? {
        val file = pull(source, "text_${source.hashCode().toUInt()}") ?: return null
        return try {
            file.readText()
        } finally {
            file.delete()
        }
    }

    /**
     * Copies many small files from one folder in as few root calls as possible.
     * Returns the files that arrived, by name.
     */
    override suspend fun pullAll(sourceDir: String, names: List<String>, into: String): Map<String, File> {
        val folder = local(into).apply { mkdirs() }
        val uid = android.os.Process.myUid()
        val to = BrowserPaths.q(folder.absolutePath)
        for (chunk in names.chunked(150)) {
            val list = chunk.joinToString(" ") { BrowserPaths.q(it) }
            root(
                "copy many",
                "cd ${BrowserPaths.q(sourceDir)} 2>/dev/null || exit 0; " +
                    "for f in $list; do [ -f \"\$f\" ] && cp -f \"\$f\" $to/; done; " +
                    "chown -R $uid:$uid $to; chmod -R u+rwX $to"
            )
        }
        val arrived = names.map { File(folder, it) }.filter { it.isFile }.associateBy { it.name }
        diary?.add(DiaryCode.PULL, "folder" to safeFileName(sourceDir), "asked" to names.size, "arrived" to arrived.size)
        return arrived
    }

    /** Swaps a changed file into the browser and verifies it. The old file stays on any error. */
    override suspend fun push(local: File, target: String, packageName: String): Boolean {
        val start = System.nanoTime()
        val uid = uid(packageName)
        val ok = SafeDbSwap.install(local.absolutePath, target, uid)
        val log = diary ?: return ok
        if (ok) {
            log.add(DiaryCode.PUSH, "file" to safeFileName(target), "bytes" to local.length(), "ms" to millisSince(start))
        } else {
            log.add(
                DiaryCode.PUSH_FAILED, "file" to safeFileName(target), "bytes" to local.length(), "owner_known" to (uid != null),
                "rights" to rights(target), "ms" to millisSince(start)
            )
        }
        return ok
    }

    /** Mode, owner and SELinux label of a file: most "cannot read" problems are visible here. Null when it is missing. */
    private suspend fun rights(path: String): String? =
        RootHelper.exec("stat -c '%a %u %C' ${BrowserPaths.q(path)} 2>/dev/null").stdout.trim().replace(':', '.').ifEmpty { null }

    /** One root command. Slow and failed ones are noted by [what] they do, never with the command itself. */
    private suspend fun root(what: String, command: String): CommandResult {
        val start = System.nanoTime()
        val result = RootHelper.exec(command)
        val ms = millisSince(start)
        if (!result.success || ms > SLOW_MS) {
            diary?.add(DiaryCode.SHELL, "what" to what, "exit" to result.exitCode, "ms" to ms, "error" to shellError(result.stderr))
        }
        return result
    }

    private fun millisSince(start: Long) = (System.nanoTime() - start) / 1_000_000

    override suspend fun pushText(text: String, target: String, packageName: String): Boolean {
        val file = local("push_${System.nanoTime()}")
        return try {
            file.writeText(text)
            push(file, target, packageName)
        } finally {
            file.delete()
        }
    }

    /**
     * Adds files that do not exist in the browser yet. All of them arrive or
     * none: they are prepared beside the folder and moved at the end.
     */
    override suspend fun pushNew(files: List<File>, targetDir: String, packageName: String): Boolean {
        if (files.isEmpty()) return true
        val uid = uid(packageName) ?: return false
        val stage = BrowserPaths.q("$targetDir/.geckorium-new")
        val to = BrowserPaths.q(targetDir)
        RootHelper.exec("rm -rf $stage; mkdir -p $stage")
        for (chunk in files.chunked(100)) {
            val list = chunk.joinToString(" ") { BrowserPaths.q(it.absolutePath) }
            if (!RootHelper.exec("cp -f $list $stage/").success) {
                RootHelper.exec("rm -rf $stage")
                return false
            }
        }
        val done = root(
            "place new files",
            "chown -R $uid:$uid $stage && chmod 700 $stage && chmod 600 $stage/* && " +
                "mv -f $stage/* $to/ && rmdir $stage && " +
                "{ ${relabel(to, packageName)}; } && echo __PLACED__"
        )
        if (!done.stdout.contains("__PLACED__")) {
            RootHelper.exec("rm -rf $stage")
            diary?.add(DiaryCode.PUSH_FAILED, "folder" to safeFileName(targetDir), "files" to files.size)
            return false
        }
        diary?.add(DiaryCode.PUSH, "folder" to safeFileName(targetDir), "files" to files.size)
        return true
    }

    /** Creates a folder that belongs to the browser. */
    override suspend fun ensureDir(path: String, packageName: String): Boolean {
        val uid = uid(packageName) ?: return false
        val p = BrowserPaths.q(path)
        return RootHelper.exec(
            "[ -d $p ] || { mkdir -p $p && chown $uid:$uid $p && chmod 700 $p && " +
                "{ ${relabel(p, packageName)}; }; }"
        ).success
    }

    override suspend fun delete(path: String) {
        RootHelper.exec("rm -f ${BrowserPaths.q(path)}")
    }

    /** File names in a folder of a browser. Empty when the folder is missing. */
    override suspend fun names(dir: String): List<String> =
        RootHelper.exec("ls -1 ${BrowserPaths.q(dir)} 2>/dev/null").outputLines.map { it.trim() }

    /**
     * Shell text that gives a path in the browser's folder the browser's own
     * SELinux label. Without -D restorecon skips everything below /data/data
     * and still reports success; then the browser can read the new files but
     * not write them.
     */
    private suspend fun relabel(quotedPath: String, packageName: String): String {
        val home = BrowserPaths.q(BrowserPaths.dataDir(packageName) ?: "/data/data/$packageName")
        return "restorecon -DRF $quotedPath >/dev/null 2>&1 || " +
            "chcon -R \"\$(stat -c %C $home)\" $quotedPath 2>/dev/null || true"
    }

    private suspend fun uid(packageName: String): String? =
        uids[packageName] ?: BrowserPaths.uid(packageName).also { uids[packageName] = it }

    override fun close() {
        dir.deleteRecursively()
    }

    override suspend fun existing(paths: List<String>): Set<String> = BrowserPaths.existsAll(paths)

    companion object {
        private const val SLOW_MS = 3_000L

        /** The kind of error, without the path that the shell prints in front of it. */
        internal fun shellError(stderr: String): String? =
            stderr.lineSequence().lastOrNull { it.isNotBlank() }?.substringAfterLast(": ")?.trim()?.take(80)
    }
}

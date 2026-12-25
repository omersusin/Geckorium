package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.SafeDbSwap
import com.omersusin.geckorium.core.SqliteSnapshot
import com.omersusin.geckorium.root.RootHelper
import java.io.Closeable
import java.io.File

/**
 * Carries files between a browser's private folder and this app.
 *
 * Root copies a file into one private folder below the app cache. The app
 * reads or changes it there and root puts it back. [close] deletes the folder,
 * so decrypted data never outlives a transfer.
 */
class RootFiles(cacheDir: File, name: String) : Closeable {

    val dir = File(cacheDir, name)
    private val uids = HashMap<String, String?>()

    /** A path inside the private folder. */
    fun local(name: String): File {
        dir.mkdirs()
        return File(dir, name)
    }

    /**
     * Copies one file. SQLite side files come along and are folded into the
     * copy. Returns null when the source is missing, empty or damaged.
     */
    suspend fun pull(source: String, name: String): File? {
        val dest = local(name)
        // Never copy -shm: it is shared memory that SQLite rebuilds.
        val from = BrowserPaths.q(source)
        val to = BrowserPaths.q(dest.absolutePath)
        val uid = android.os.Process.myUid()
        RootHelper.exec(
            "for s in '' -shm -wal -journal; do rm -f $to\"\$s\"; done; " +
                "for s in '' -wal -journal; do " +
                "if [ -f $from\"\$s\" ]; then cp -f $from\"\$s\" $to\"\$s\" && " +
                "chown $uid:$uid $to\"\$s\" && chmod 600 $to\"\$s\"; fi; done"
        )
        if (!dest.isFile || dest.length() <= 0) return null
        if (isSqlite(dest) &&
            !SqliteSnapshot.checkpointAndCheck(dest.absolutePath, fullIntegrity = false).ok
        ) {
            return null
        }
        return dest
    }

    /** Text of a small file, or null. Not limited by the size of a command's output. */
    suspend fun pullText(source: String): String? {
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
    suspend fun pullAll(sourceDir: String, names: List<String>, into: String): Map<String, File> {
        val folder = local(into).apply { mkdirs() }
        val uid = android.os.Process.myUid()
        val to = BrowserPaths.q(folder.absolutePath)
        for (chunk in names.chunked(150)) {
            val list = chunk.joinToString(" ") { BrowserPaths.q(it) }
            RootHelper.exec(
                "cd ${BrowserPaths.q(sourceDir)} 2>/dev/null || exit 0; " +
                    "for f in $list; do [ -f \"\$f\" ] && cp -f \"\$f\" $to/; done; " +
                    "chown -R $uid:$uid $to; chmod -R u+rwX $to"
            )
        }
        return names.map { File(folder, it) }.filter { it.isFile }.associateBy { it.name }
    }

    /** Swaps a changed file into the browser and verifies it. The old file stays on any error. */
    suspend fun push(local: File, target: String, packageName: String): Boolean =
        SafeDbSwap.install(local.absolutePath, target, uid(packageName))

    suspend fun pushText(text: String, target: String, packageName: String): Boolean {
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
    suspend fun pushNew(files: List<File>, targetDir: String, packageName: String): Boolean {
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
        val done = RootHelper.exec(
            "chown -R $uid:$uid $stage && chmod 700 $stage && chmod 600 $stage/* && " +
                "mv -f $stage/* $to/ && rmdir $stage && " +
                "{ ${relabel(to, packageName)}; } && echo __PLACED__"
        )
        if (!done.stdout.contains("__PLACED__")) {
            RootHelper.exec("rm -rf $stage")
            return false
        }
        return true
    }

    /** Creates a folder that belongs to the browser. */
    suspend fun ensureDir(path: String, packageName: String): Boolean {
        val uid = uid(packageName) ?: return false
        val p = BrowserPaths.q(path)
        return RootHelper.exec(
            "[ -d $p ] || { mkdir -p $p && chown $uid:$uid $p && chmod 700 $p && " +
                "{ ${relabel(p, packageName)}; }; }"
        ).success
    }

    suspend fun delete(path: String) {
        RootHelper.exec("rm -f ${BrowserPaths.q(path)}")
    }

    /** File names in a folder of a browser. Empty when the folder is missing. */
    suspend fun names(dir: String): List<String> =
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

    companion object {
        private const val SQLITE_HEADER = "SQLite format 3"

        fun isSqlite(file: File): Boolean {
            val header = ByteArray(SQLITE_HEADER.length)
            return file.length() > header.size &&
                file.inputStream().use { it.read(header) } == header.size &&
                String(header, Charsets.US_ASCII) == SQLITE_HEADER
        }
    }
}

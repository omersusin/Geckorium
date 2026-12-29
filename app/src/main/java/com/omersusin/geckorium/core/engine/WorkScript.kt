package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.ScriptProtocol
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.root.RootHelper
import java.io.File

/** One job of [WorkScript.copy]: a file or a folder that replaces what is at [to]. */
class CopyItem(val from: String, val to: String, val label: String)

/**
 * Runs the few jobs that need root for longer than one command: stopping
 * browsers, backups and copying whole folders. The script only does what it is
 * told. What to copy is decided in Kotlin, where it can be tested.
 */
internal class WorkScript(private val diary: Diary? = null, private val onLog: suspend (String) -> Unit) {

    class Result(val code: Int, val events: List<ScriptProtocol.Event>) {
        val ok: Boolean get() = code == ScriptProtocol.EXIT_COMPLETE
        val cancelled: Boolean get() = code == ScriptProtocol.EXIT_CANCELLED_ROLLED_BACK
    }

    suspend fun stop(packages: List<String>): Boolean = run("stop", packages).ok

    /** Returns the folder of the sealed and verified backup, or null. */
    suspend fun backup(target: BackupTarget, hashEveryFile: Boolean): String? {
        val result = run(
            "backup",
            listOf(target.engine, target.packageName, target.profile, target.dataDir, target.baseDir, target.kind),
            mapOf("HASH_MODE" to if (hashEveryFile) "full" else "none")
        )
        return result.events.firstOrNull { it.code == "BACKUP" && it.status == "OK" }?.itemId?.takeIf { result.ok }
    }

    /**
     * Copies files and folders between browsers. Returns the labels that
     * failed. Each item is written beside its place first and swapped then, so
     * a failed item leaves the old one.
     */
    suspend fun copy(
        items: List<CopyItem>,
        ownerUid: String,
        files: RootFiles,
        onItem: suspend (done: Int) -> Unit = {}
    ): Result {
        if (items.isEmpty()) return Result(ScriptProtocol.EXIT_COMPLETE, emptyList())
        val list = files.local("copy_list.tsv")
        list.writeText(items.joinToString("") { "${it.from}\t${it.to}\t${it.label}\n" })
        var done = 0
        return try {
            run("copy", listOf(list.absolutePath, ownerUid)) { if (it.code == "COPY") onItem(++done) }
        } finally {
            list.delete()
        }
    }

    /** [keepCurrent] makes a backup of the present state first. Use it for restores that the user asked for. */
    suspend fun restore(backup: String, keepCurrent: Boolean = false): Int = execute(
        "rollback.sh", listOf(backup),
        // What is in the target now is only our half of the work, so nobody
        // needs a second backup of it.
        if (keepCurrent) emptyMap() else mapOf("SKIP_SAFETY_BACKUP" to "1")
    ) {}

    /**
     * Asks Android Keystore to open one value that a browser sealed. The value
     * travels only through private files, never through arguments or the log.
     */
    suspend fun unseal(sealed: File, uid: String, alias: String, files: RootFiles, apk: String): String? {
        val out = files.local("unsealed")
        return try {
            val own = android.os.Process.myUid().toString()
            val code = execute(
                "work.sh",
                listOf("unseal", sealed.absolutePath, uid, alias, out.absolutePath, own, apk),
                emptyMap()
            ) {}
            if (code == ScriptProtocol.EXIT_COMPLETE && out.isFile) out.readText().trim().ifEmpty { null } else null
        } finally {
            out.delete()
        }
    }

    suspend fun run(
        verb: String,
        arguments: List<String>,
        environment: Map<String, String> = emptyMap(),
        onEvent: suspend (ScriptProtocol.Event) -> Unit = {}
    ): Result {
        val events = ArrayList<ScriptProtocol.Event>()
        val code = execute("work.sh", listOf(verb) + arguments, environment) {
            events.add(it)
            // Item labels are numbers, but the item of a backup is a path. So only the two codes.
            if (it.status == "FAILED") diary?.add(DiaryCode.SHELL, "job" to verb, "event" to it.code, "status" to it.status)
            onEvent(it)
        }
        return Result(code, events)
    }

    private suspend fun execute(
        script: String,
        arguments: List<String>,
        environment: Map<String, String>,
        onEvent: suspend (ScriptProtocol.Event) -> Unit
    ): Int {
        val start = System.nanoTime()
        val code = RootHelper.execStreaming(
            scriptPath = "${Workspace.SCRIPTS_DIR}/$script",
            args = arguments,
            environment = environment,
            onProtocolLine = { line ->
                val event = ScriptProtocol.parse(line)
                if (event != null) onEvent(event) else onLog(line)
            },
            onLogLine = onLog
        )
        val job = arguments.firstOrNull()?.takeIf { script == "work.sh" }
        diary?.add(DiaryCode.SHELL, "script" to script, "job" to job, "exit" to code, "ms" to (System.nanoTime() - start) / 1_000_000)
        return code
    }
}

/** What the backup script has to know about a browser. */
class BackupTarget(
    val engine: String,
    val packageName: String,
    val profile: String,
    val dataDir: String,
    val baseDir: String,
    val kind: String
)

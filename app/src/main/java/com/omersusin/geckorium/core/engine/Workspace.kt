package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.SafeLog
import com.omersusin.geckorium.core.StorageSpacePolicy
import com.omersusin.geckorium.core.TransferJournal
import com.omersusin.geckorium.root.RootHelper
import com.omersusin.geckorium.root.RootHelper.shellQuote
import java.io.File

/**
 * The folder that only root can read: scripts, log, journal and backups.
 *
 * Lines for the log and the journal are collected and written together,
 * because every root call costs time. Call [flush] before anything that could
 * end badly, so that the journal never knows less than the disk.
 */
internal class Workspace(private val context: Context) {

    private val logLines = ArrayList<String>()
    private val journalLines = ArrayList<String>()

    /** Before [begin] the files on disk belong to an earlier transfer. */
    @Volatile
    private var open = false

    /** Only a transfer writes the journal. */
    @Volatile
    private var journalOpen = false

    /** Copies the scripts of this app version, so an old one can never run. */
    suspend fun installScripts(): Boolean {
        val stage = File(context.cacheDir, "scripts")
        return try {
            stage.mkdirs()
            for (name in SCRIPTS) {
                val text = context.assets.open("scripts/$name").bufferedReader().use { it.readText() }
                File(stage, name).writeText(text.replace("\r", ""))
            }
            val from = shellQuote(stage.absolutePath)
            val to = shellQuote(SCRIPTS_DIR)
            val files = SCRIPTS.joinToString(" ") { "$from/$it" }
            RootHelper.exec(
                "umask 077; mkdir -p $to && chmod 700 ${shellQuote(DIR)} $to && " +
                    "cp -f $files $to/ && chmod 700 $to/*.sh && echo __INSTALLED__"
            ).stdout.contains("__INSTALLED__")
        } catch (_: java.io.IOException) {
            false
        } finally {
            stage.deleteRecursively()
        }
    }

    /**
     * Starts a new journal and a new log. A journal without an END line belongs
     * to a transfer that was killed, so it is put aside and not overwritten.
     */
    suspend fun begin(source: String, target: String, engine: String, startedAt: Long): Boolean {
        synchronized(this) {
            logLines.clear()
            journalLines.clear()
        }
        val header = TransferJournal.formatHeader(
            "transfer_$startedAt", startedAt / 1000, source, target, engine
        )
        open = RootHelper.exec(
            "umask 077; cd ${shellQuote(DIR)} || exit 1; j=${TransferJournal.FILE_NAME}; " +
                "if [ -s \$j ] && ! grep -q '^END' \$j; then " +
                "mv -f \$j \"journal_interrupted_\$(date +%Y%m%d_%H%M%S)_\$\$.tsv\"; fi; " +
                "rm -f cancel_requested .protocol_error; " +
                "printf '%s\\n' ${shellQuote(header)} > \$j && " +
                "printf '%s\\n' ${shellQuote("=== Geckorium transfer ===")} > migration.log && echo __BEGUN__"
        ).stdout.contains("__BEGUN__")
        journalOpen = open
        return open
    }

    /** Starts a new log for a restore or for reading. The journal stays, recovery may still need it. */
    suspend fun beginLog(title: String): Boolean {
        synchronized(this) { logLines.clear() }
        journalOpen = false
        open = RootHelper.exec(
            "umask 077; rm -f ${shellQuote(CANCEL_FILE)}; printf '%s\\n' ${shellQuote("=== Geckorium $title ===")} > ${shellQuote(LOG_FILE)} && " +
                "echo __BEGUN__"
        ).stdout.contains("__BEGUN__")
        return open
    }

    /** Text for people who look for a problem. Addresses and names are cut out here. */
    fun log(line: String) {
        val safe = SafeLog.redactLine(line, 2_000).trim()
        if (safe.isNotEmpty()) synchronized(this) { logLines.add(safe) }
    }

    /** One line in the format of [TransferJournal]. */
    fun journal(line: String) {
        synchronized(this) { journalLines.add(line) }
    }

    suspend fun flush() {
        val (log, journal) = synchronized(this) {
            Pair(logLines.toList(), journalLines.toList()).also {
                logLines.clear()
                journalLines.clear()
            }
        }
        if (!open) return
        // The journal first: recovery depends on it, the log is only for reading.
        if (journalOpen) append(JOURNAL_FILE, journal)
        append(LOG_FILE, log)
    }

    private suspend fun append(file: String, lines: List<String>) {
        for (part in lines.chunked(200)) {
            val text = part.joinToString(" ") { shellQuote(it) }
            RootHelper.exec("umask 077; printf '%s\\n' $text >> ${shellQuote(file)}")
        }
    }

    /** Size of an app's data without its cache, and free space, both in KB. */
    class Space(val usedKb: Long, val freeKb: Long) {
        val neededKb: Long get() = StorageSpacePolicy.requiredKb(usedKb)
        val fits: Boolean get() = StorageSpacePolicy.fits(freeKb, neededKb)
    }

    companion object {
        const val DIR = "/data/local/tmp/geckorium"
        const val SCRIPTS_DIR = "$DIR/scripts"
        const val LOG_FILE = "$DIR/migration.log"
        const val JOURNAL_FILE = "$DIR/${TransferJournal.FILE_NAME}"
        const val CANCEL_FILE = "$DIR/cancel_requested"
        private val SCRIPTS = listOf("common.sh", "work.sh", "rollback.sh")

        /** Null when the phone does not tell. No awk: Android 8 has none. */
        suspend fun space(dataDir: String): Space? {
            val dir = shellQuote(dataDir)
            val out = RootHelper.exec(
                // The backup leaves caches out, so they are left out here as well.
                "u=\$(du -sk $dir 2>/dev/null | cut -f1); c=\$(du -sk $dir/cache 2>/dev/null | cut -f1); " +
                    "a=\$(df -k /data 2>/dev/null | tail -1 | tr -s ' ' | cut -d' ' -f4); " +
                    "echo \"USED=\${u:-x} CACHE=\${c:-0} FREE=\${a:-x}\""
            ).stdout
            val used = StorageSpacePolicy.parseKeyValue(out, "USED") ?: return null
            val free = StorageSpacePolicy.parseKeyValue(out, "FREE") ?: return null
            val cache = StorageSpacePolicy.parseKeyValue(out, "CACHE") ?: 0
            return Space((used - cache).coerceAtLeast(0), free)
        }
    }
}

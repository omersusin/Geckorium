package com.omersusin.geckorium.core

import com.omersusin.geckorium.root.RootHelper
import java.io.File

/**
 * Puts a finished file into a browser's folder. It arrives whole or not at all.
 *
 * The copy is made beside its place, gets owner, mode and SELinux label there
 * and is compared with the original. Only then it takes the place of the old
 * file, by renaming, so nobody ever sees half a database.
 *
 * All of it is one root command. Starting root costs more time than the work.
 */
internal object SafeDbSwap {

    const val STAGED_SUFFIX = ".geckorium-new"
    const val OLD_SUFFIX = ".geckorium-old"

    /** SQLite keeps unsaved work in these. Old ones must never meet a new database. */
    val SIDECARS = listOf("-wal", "-shm", "-journal")

    private const val DONE = "__INSTALLED__"

    suspend fun install(local: String, target: String, ownerUid: String?): Boolean {
        val file = File(local)
        if (!file.isFile || file.length() <= 0) return false
        val command = command(local, target, file.length(), BackupManifest.sha256(file), ownerUid)
        return succeeded(RootHelper.exec(command).stdout)
    }

    fun succeeded(output: String): Boolean = output.contains(DONE)

    /** No awk in here: Android 8 has none. */
    fun command(local: String, target: String, size: Long, sha256: String, ownerUid: String?): String {
        val endings = listOf("") + SIDECARS
        val owner = ownerUid?.takeIf { uid -> uid.isNotEmpty() && uid.all { it.isDigit() } }
        return buildString {
            append("l=${q(local)}; t=${q(target)}; n=\"\$t$STAGED_SUFFIX\"; o=\"\$t$OLD_SUFFIX\"; ")
            append("clean() { rm -f ${endings.joinToString(" ") { "\"\$n$it\"" }}; }; ")
            append("fail() { clean; echo \"__FAILED_\$1__\"; exit 0; }; ")
            append("back() { ")
            append(endings.joinToString(" ") { "if [ -e \"\$o$it\" ]; then mv -f \"\$o$it\" \"\$t$it\"; fi;" })
            append(" }; ")

            // A phone that died between two renames left the old file here.
            append("[ -e \"\$t\" ] || back 2>/dev/null; ")
            append("clean 2>/dev/null; rm -f ${endings.joinToString(" ") { "\"\$o$it\"" }}; ")

            for (end in endings) {
                val copy = "cp -f \"\$l$end\" \"\$n$end\" 2>/dev/null && chmod 600 \"\$n$end\"" +
                    (owner?.let { " && chown $it:$it \"\$n$end\"" } ?: "")
                if (end.isEmpty()) append("{ $copy; } || fail COPY; ")
                else append("if [ -f \"\$l$end\" ]; then { $copy; } || fail COPY; fi; ")
                append("[ ! -e \"\$n$end\" ] || restorecon -F \"\$n$end\" >/dev/null 2>&1 || ")
                append("chcon \"\$(stat -c %C \"\${t%/*}\")\" \"\$n$end\" 2>/dev/null; ")
            }
            append("[ \"\$(stat -c %s \"\$n\" 2>/dev/null)\" = $size ] || fail SIZE; ")
            append("h=\$(sha256sum \"\$n\" 2>/dev/null); ")
            append("[ \"\${h%% *}\" = ${q(sha256.lowercase())} ] || fail CHECKSUM; ")

            for (end in endings) {
                append("if [ -e \"\$t$end\" ]; then mv -f \"\$t$end\" \"\$o$end\" || { back; fail SWAP; }; fi; ")
            }
            for (end in endings.reversed()) {
                append("if [ -e \"\$n$end\" ]; then mv -f \"\$n$end\" \"\$t$end\" || ")
                append("{ rm -f ${endings.joinToString(" ") { "\"\$t$it\"" }}; back; fail SWAP; }; fi; ")
            }
            append("rm -f ${endings.joinToString(" ") { "\"\$o$it\"" }}; echo $DONE")
        }
    }

    private fun q(value: String): String = BrowserPaths.q(value)
}

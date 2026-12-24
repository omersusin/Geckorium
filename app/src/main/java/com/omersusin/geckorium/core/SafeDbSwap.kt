package com.omersusin.geckorium.core

import com.omersusin.geckorium.root.RootHelper
import java.io.File

/**
 * Atomic database installer shared by same-engine merge/patches and
 * cross-engine conversion. The staged copy is verified by size and SHA-256
 * before the target is touched, and the previous target stays in
 * `.geckorium-old` until the installed copy verifies again.
 */
internal object SafeDbSwap {

    const val STAGED_SUFFIX = ".geckorium-new"
    const val OLD_SUFFIX = ".geckorium-old"
    val SIDECARS = listOf("-wal", "-shm", "-journal")

    private const val HASH_FUNCTION =
        "geck_hash() { if command -v sha256sum >/dev/null 2>&1; then " +
            "sha256sum \"\$1\" 2>/dev/null | awk '{print \$1}'; " +
            "elif command -v toybox >/dev/null 2>&1; then " +
            "toybox sha256sum \"\$1\" 2>/dev/null | awk '{print \$1}'; " +
            "else return 1; fi; }; "

    private fun q(value: String): String = BrowserPaths.q(value)

    private fun targets(target: String, sidecars: List<String>): List<String> =
        listOf("") + sidecars

    internal fun stageCommand(
        local: String,
        target: String,
        expectedSize: Long,
        expectedSha256: String,
        ownerUid: String?,
        sidecars: List<String> = SIDECARS
    ): String {
        val staged = target + STAGED_SUFFIX
        val cleanupStaged = (listOf(staged) + sidecars.map { staged + it })
            .joinToString(" ") { q(it) }
        return buildString {
            append("rm -f $cleanupStaged 2>/dev/null; ")
            append("if cp -f ${q(local)} ${q(staged)} 2>/dev/null && [ -s ${q(staged)} ]; then ")
            append("chmod 600 ${q(staged)} 2>/dev/null || true; ")
            if (!ownerUid.isNullOrBlank()) {
                append("chown $ownerUid:$ownerUid ${q(staged)} 2>/dev/null || true; ")
            }
            append(HASH_FUNCTION)
            append("size=\$(stat -c %s ${q(staged)} 2>/dev/null); ")
            append("h=\$(geck_hash ${q(staged)} 2>/dev/null) || h=''; ")
            append("h=\$(printf '%s' \"\$h\" | tr 'A-F' 'a-f'); ")
            append("if [ \"\$size\" = ${q(expectedSize.toString())} ] && ")
            append("[ \"\$h\" = ${q(expectedSha256.lowercase())} ]; then ")
            for (s in sidecars) {
                append("if [ -f ${q(local + s)} ]; then ")
                append("if ! cp -f ${q(local + s)} ${q(staged + s)} 2>/dev/null; then ")
                append("rm -f $cleanupStaged 2>/dev/null; echo __STAGE_FAILED__; exit 0; fi; ")
                append("chmod 600 ${q(staged + s)} 2>/dev/null || true; ")
                if (!ownerUid.isNullOrBlank()) {
                    append("chown $ownerUid:$ownerUid ${q(staged + s)} 2>/dev/null || true; ")
                }
                append("fi; ")
            }
            append(
                "command -v restorecon >/dev/null 2>&1 && " +
                    "restorecon -F ${q(staged)} 2>/dev/null || true; " +
                    "echo __STAGED__; "
            )
            append("else rm -f $cleanupStaged 2>/dev/null; echo __STAGE_FAILED__; fi; ")
            append("else rm -f $cleanupStaged 2>/dev/null; echo __STAGE_FAILED__; fi")
        }
    }

    internal fun swapCommand(
        target: String,
        sidecars: List<String> = SIDECARS
    ): String {
        val staged = target + STAGED_SUFFIX
        val old = target + OLD_SUFFIX
        val suffixes = targets(target, sidecars)
        val restoreOld = buildString {
            for (s in suffixes) {
                append("rm -f ${q(target + s)} 2>/dev/null; ")
            }
            for (s in suffixes) {
                append(
                    "if [ -e ${q(old + s)} ]; then mv -f ${q(old + s)} " +
                        "${q(target + s)} 2>/dev/null || true; fi; "
                )
            }
        }
        return buildString {
            append("rm -f ${q(old)} ${sidecars.joinToString(" ") { q(old + it) }} 2>/dev/null; ")
            append("failed=0; ")
            for (s in suffixes) {
                append(
                    "if [ -e ${q(target + s)} ]; then mv -f ${q(target + s)} " +
                        "${q(old + s)} 2>/dev/null || failed=1; fi; "
                )
            }
            append("if [ \"\$failed\" = 1 ]; then ")
            for (s in suffixes) {
                append(
                    "if [ -e ${q(old + s)} ]; then mv -f ${q(old + s)} " +
                        "${q(target + s)} 2>/dev/null || true; fi; "
                )
            }
            append("echo __BACKUP_FAILED__; exit 0; fi; ")
            append("if ! mv -f ${q(staged)} ${q(target)} 2>/dev/null; then ")
            append(restoreOld)
            append("echo __SWAP_FAILED__; exit 0; fi; ")
            for (s in sidecars) {
                append("if [ -e ${q(staged + s)} ]; then ")
                append("if ! mv -f ${q(staged + s)} ${q(target + s)} 2>/dev/null; then ")
                append(restoreOld)
                append("echo __SWAP_FAILED__; exit 0; fi; fi; ")
            }
            // Keep the previous target in .geckorium-old until verification.
            append("echo __SWAPPED__")
        }
    }

    internal fun verifyCommand(
        target: String,
        expectedSize: Long,
        expectedSha256: String
    ): String = buildString {
        append(HASH_FUNCTION)
        append("test -f ${q(target)} && ")
        append("[ \"\$(stat -c %s ${q(target)} 2>/dev/null)\" = ${q(expectedSize.toString())} ] ")
        append("|| { echo __VERIFY_FAILED__; exit 0; }; ")
        append("h=\$(geck_hash ${q(target)} 2>/dev/null) || h=''; ")
        append("h=\$(printf '%s' \"\$h\" | tr 'A-F' 'a-f'); ")
        append(
            "if [ \"\$h\" = ${q(expectedSha256.lowercase())} ]; then " +
                "echo __VERIFIED__; else echo __VERIFY_FAILED__; fi"
        )
    }

    internal fun postInstallCommands(
        target: String,
        ownerUid: String?,
        sidecars: List<String> = SIDECARS
    ): List<String> = buildList {
        if (!ownerUid.isNullOrBlank()) {
            add("chown $ownerUid:$ownerUid ${q(target)} 2>/dev/null || true")
        }
        add("chmod 600 ${q(target)} 2>/dev/null || true")
        add(
            "command -v restorecon >/dev/null 2>&1 && " +
                "restorecon -F ${q(target)} 2>/dev/null || true"
        )
        for (s in sidecars) {
            val path = target + s
            if (!ownerUid.isNullOrBlank()) {
                add(
                    "if [ -f ${q(path)} ]; then chown $ownerUid:$ownerUid " +
                        "${q(path)} 2>/dev/null || true; fi"
                )
            }
            add("if [ -f ${q(path)} ]; then chmod 600 ${q(path)} 2>/dev/null || true; fi")
            add(
                "if [ -f ${q(path)} ]; then command -v restorecon >/dev/null 2>&1 && " +
                    "restorecon -F ${q(path)} 2>/dev/null || true; fi"
            )
        }
    }

    internal fun restoreOldCommand(
        target: String,
        sidecars: List<String> = SIDECARS
    ): String {
        val staged = target + STAGED_SUFFIX
        val old = target + OLD_SUFFIX
        val suffixes = targets(target, sidecars)
        return buildString {
            append("ok=1; ")
            for (s in suffixes) {
                append("rm -f ${q(target + s)} 2>/dev/null || ok=0; ")
            }
            for (s in suffixes) {
                append(
                    "if [ -e ${q(old + s)} ]; then mv -f ${q(old + s)} " +
                        "${q(target + s)} 2>/dev/null || ok=0; fi; "
                )
            }
            append(
                "rm -f ${q(staged)} ${sidecars.joinToString(" ") { q(staged + it) }} " +
                    "2>/dev/null || true; "
            )
            append(
                "if [ \"\$ok\" = 1 ]; then echo __RESTORED__; " +
                    "else echo __RESTORE_FAILED__; fi"
            )
        }
    }

    internal fun cleanupStagedCommand(
        target: String,
        sidecars: List<String> = SIDECARS
    ): String {
        val staged = target + STAGED_SUFFIX
        return "rm -f ${q(staged)} ${sidecars.joinToString(" ") { q(staged + it) }} " +
            "2>/dev/null || true"
    }

    internal fun cleanupCommand(
        target: String,
        sidecars: List<String> = SIDECARS
    ): String {
        val staged = target + STAGED_SUFFIX
        val old = target + OLD_SUFFIX
        return "rm -f ${q(staged)} ${sidecars.joinToString(" ") { q(staged + it) }} " +
            "${q(old)} ${sidecars.joinToString(" ") { q(old + it) }} 2>/dev/null || true"
    }

    suspend fun install(
        local: String,
        target: String,
        ownerUid: String?,
        sidecars: List<String> = SIDECARS
    ): Boolean {
        val file = File(local)
        if (!file.isFile || file.length() <= 0) return false
        val expectedSize = file.length()
        val expectedSha = BackupManifest.sha256(file)
        val stage = RootHelper.exec(
            stageCommand(local, target, expectedSize, expectedSha, ownerUid, sidecars)
        )
        if (!stage.success || !stage.stdout.contains("__STAGED__")) {
            RootHelper.exec(cleanupStagedCommand(target, sidecars))
            return false
        }
        val swap = RootHelper.exec(swapCommand(target, sidecars))
        if (!swap.success || !swap.stdout.contains("__SWAPPED__")) {
            RootHelper.exec(cleanupStagedCommand(target, sidecars))
            return false
        }
        RootHelper.execMultiple(postInstallCommands(target, ownerUid, sidecars))
        val verify = RootHelper.exec(verifyCommand(target, expectedSize, expectedSha))
        if (!verify.success || !verify.stdout.contains("__VERIFIED__")) {
            val restored = RootHelper.exec(restoreOldCommand(target, sidecars))
            if (restored.stdout.contains("__RESTORED__")) {
                RootHelper.exec(cleanupCommand(target, sidecars))
            }
            return false
        }
        RootHelper.exec(cleanupCommand(target, sidecars))
        return true
    }
}

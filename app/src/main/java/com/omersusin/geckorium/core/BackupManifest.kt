package com.omersusin.geckorium.core

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Verified backup manifest v2.
 *
 * A backup is only considered restorable when it carries the v2 schema id,
 * a backup id matching its directory, the target engine/profile under the
 * allowed target data root, payload counts/bytes that match the files on
 * disk, no symlinks and optionally per-file SHA-256 hashes.
 */
object BackupManifest {

    const val SCHEMA = "GECKORIUM_BACKUP_V2"

    /** Legacy Trestle backup v2 manifests remain restorable after rebrand. */
    val LEGACY_SCHEMAS = setOf("TRESTLE_BACKUP_V2")
    const val MANIFEST_NAME = "manifest.txt"
    const val COMPLETE_NAME = "COMPLETE"
    const val HASH_ALGORITHM = "SHA256"

    val PAYLOAD_PREFIXES = listOf(
        "target_original_profile/",
        "target_files/",
        "target_shared_prefs/",
        "target_databases/",
        "target_tabs/",
        "target_local_state/"
    )

    private val PACKAGE_RE =
        Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$""")
    private val SHA256_RE = Regex("""^[0-9a-f]{64}$""")
    private val BACKUP_ID_RE =
        Regex("""^backup_\d{8}_\d{6}(_safety)?$""")

    data class FileDigest(
        val relativePath: String,
        val size: Long,
        val sha256: String
    )

    data class Manifest(
        val schema: String,
        val backupId: String,
        val createdAtMs: Long,
        val targetPackage: String,
        val engine: String,
        val targetProfile: String,
        val targetDataDir: String,
        val targetBase: String,
        val backupKind: String,
        val fileCount: Long,
        val totalBytes: Long,
        val hashes: List<FileDigest>,
        val completeMarkerRequired: Boolean = true
    )

    fun allowedRoots(packageName: String): List<String> =
        listOf(
            "/data/data/$packageName",
            "/data/user/0/$packageName"
        )

    fun isValidPackage(packageName: String): Boolean =
        PACKAGE_RE.matches(packageName)

    /** Absolute path check without allowing `..`, empty segments or controls. */
    fun isSafeAbsolutePath(path: String): Boolean {
        if (path.isEmpty() || path.length > 512) return false
        if (!path.startsWith("/")) return false
        if (path.any { it.code < 0x20 || it == '\\' }) return false
        val segments = path.split('/').drop(1)
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        return true
    }

    /** True when [path] is inside [root] (or equal when [allowEqual]). */
    fun isWithinRoot(path: String, root: String, allowEqual: Boolean): Boolean {
        if (!isSafeAbsolutePath(path) || !isSafeAbsolutePath(root)) return false
        val cleanRoot = root.trimEnd('/')
        val cleanPath = path.trimEnd('/')
        if (cleanPath == cleanRoot) return allowEqual
        return cleanPath.startsWith("$cleanRoot/")
    }

    fun isWithinAllowedTarget(
        path: String,
        packageName: String,
        allowEqual: Boolean
    ): Boolean = allowedRoots(packageName).any { root ->
        isWithinRoot(path, root, allowEqual)
    }

    /** Relative payload path; rejects traversal, absolute paths and backslash. */
    fun isSafeRelativePayloadPath(relativePath: String): Boolean {
        if (relativePath.isEmpty() || relativePath.length > 512) return false
        if (relativePath.startsWith("/") || relativePath.contains('\\')) return false
        if (relativePath.any { it.code < 0x20 }) return false
        val segments = relativePath.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
        return PAYLOAD_PREFIXES.any { relativePath.startsWith(it) }
    }

    fun parse(text: String): Manifest? {
        val single = HashMap<String, String>()
        val hashes = ArrayList<FileDigest>()
        for (raw in text.lines()) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue
            if (line.startsWith("FILE\t")) {
                val parts = line.split('\t')
                if (parts.size != 4) return null
                val size = parts[2].toLongOrNull() ?: return null
                if (size < 0) return null
                hashes.add(FileDigest(parts[1], size, parts[3].lowercase()))
                continue
            }
            val idx = line.indexOf('=')
            if (idx <= 0) return null
            val key = line.substring(0, idx)
            val value = line.substring(idx + 1)
            if (single.containsKey(key)) return null
            single[key] = value
        }
        fun required(key: String): String? =
            single[key]?.takeIf { it.isNotBlank() }
        val schema = required("SCHEMA") ?: return null
        val backupId = required("BACKUP_ID") ?: return null
        val createdAt = single["CREATED_AT_MS"]?.toLongOrNull()
            ?: single["DATE_MS"]?.toLongOrNull()
            ?: return null
        val targetPackage = required("TARGET_PACKAGE") ?: return null
        val engine = required("ENGINE") ?: return null
        val targetProfile = required("TARGET_PROFILE") ?: return null
        val targetDataDir = required("TARGET_DATA_DIR") ?: return null
        val targetBase = single["TARGET_BASE"].orEmpty()
        val backupKind = required("BACKUP_KIND") ?: return null
        val fileCount = single["FILE_COUNT"]?.toLongOrNull()
            ?: single["PAYLOAD_FILES"]?.toLongOrNull()
            ?: return null
        val totalBytes = single["TOTAL_BYTES"]?.toLongOrNull()
            ?: single["PAYLOAD_BYTES"]?.toLongOrNull()
            ?: return null
        if (createdAt <= 0 || fileCount < 0 || totalBytes < 0) return null
        return Manifest(
            schema = schema,
            backupId = backupId,
            createdAtMs = createdAt,
            targetPackage = targetPackage,
            engine = engine,
            targetProfile = targetProfile,
            targetDataDir = targetDataDir,
            targetBase = targetBase,
            backupKind = backupKind,
            fileCount = fileCount,
            totalBytes = totalBytes,
            hashes = hashes
        )
    }

    /**
     * Pure manifest validation against a backup id and an allowed target root.
     * Filesystem symlink/payload verification is separate so this core can be
     * unit tested without root-owned paths.
     */
    fun validateFields(
        manifest: Manifest,
        expectedBackupId: String,
        allowedRoot: String
    ): List<String> {
        val errors = ArrayList<String>()
        if (manifest.schema != SCHEMA && manifest.schema !in LEGACY_SCHEMAS) {
            errors.add("Unsupported backup schema: ${manifest.schema}")
        }
        if (manifest.backupId != expectedBackupId) {
            errors.add("Backup id does not match its directory")
        }
        if (!BACKUP_ID_RE.matches(manifest.backupId)) {
            errors.add("Invalid backup id")
        }
        if (!isValidPackage(manifest.targetPackage)) {
            errors.add("Invalid target package")
        }
        if (manifest.engine != "GECKO" && manifest.engine != "CHROMIUM") {
            errors.add("Invalid target engine")
        }
        if (manifest.backupKind != "profile" && manifest.backupKind != "files") {
            errors.add("Invalid backup kind")
        }
        if (!isSafeAbsolutePath(allowedRoot)) {
            errors.add("Invalid allowed target root")
        }
        if (!isWithinRoot(manifest.targetDataDir, allowedRoot, allowEqual = true)) {
            errors.add("TARGET_DATA_DIR is outside the allowed target root")
        }
        if (!isWithinRoot(manifest.targetProfile, allowedRoot, allowEqual = false)) {
            errors.add("TARGET_PROFILE is outside the allowed target root")
        }
        if (manifest.targetBase.isNotEmpty() &&
            !isWithinRoot(manifest.targetBase, allowedRoot, allowEqual = false)
        ) {
            errors.add("TARGET_BASE is outside the allowed target root")
        }
        if (manifest.engine == "CHROMIUM" && manifest.targetBase.isEmpty()) {
            errors.add("Chromium backup is missing TARGET_BASE")
        }
        if (manifest.fileCount <= 0) {
            errors.add("Backup contains no payload files")
        }
        if (manifest.hashes.isNotEmpty()) {
            if (manifest.hashes.size.toLong() != manifest.fileCount) {
                errors.add("Hash count does not match FILE_COUNT")
            }
            val seen = HashSet<String>()
            var hashBytes = 0L
            for (hash in manifest.hashes) {
                if (!isSafeRelativePayloadPath(hash.relativePath)) {
                    errors.add("Unsafe manifest path: ${hash.relativePath}")
                }
                if (!seen.add(hash.relativePath)) {
                    errors.add("Duplicate manifest path: ${hash.relativePath}")
                }
                if (hash.size < 0) {
                    errors.add("Negative size for ${hash.relativePath}")
                }
                if (!SHA256_RE.matches(hash.sha256)) {
                    errors.add("Invalid SHA-256 for ${hash.relativePath}")
                }
                hashBytes += hash.size
            }
            if (hashBytes != manifest.totalBytes) {
                errors.add("Hash sizes do not match TOTAL_BYTES")
            }
        }
        return errors
    }

    /** Full on-disk verification used before restoring a backup. */
    fun verifyBackupDirectory(backupDir: File, allowedRoot: String): List<String> {
        val errors = ArrayList<String>()
        if (!backupDir.isDirectory) return listOf("Backup directory not found")
        val backupPath = backupDir.toPath()
        if (Files.isSymbolicLink(backupPath)) {
            return listOf("Backup directory must not be a symlink")
        }
        val manifestFile = File(backupDir, MANIFEST_NAME)
        if (Files.isSymbolicLink(manifestFile.toPath())) {
            errors.add("Manifest must not be a symlink")
        }
        if (!manifestFile.isFile) errors.add("Manifest missing")
        if (!File(backupDir, COMPLETE_NAME).isFile) errors.add("COMPLETE marker missing")
        if (errors.isNotEmpty()) return errors

        val manifest = parse(manifestFile.readText())
            ?: return listOf("Manifest is malformed")
        errors.addAll(validateFields(manifest, backupDir.name, allowedRoot))
        if (errors.isNotEmpty()) return errors

        errors.addAll(checkNoSymlinks(backupDir.toPath()))
        val payloadFiles = collectPayloadFiles(backupDir)
        if (payloadFiles.size.toLong() != manifest.fileCount) {
            errors.add(
                "FILE_COUNT mismatch: manifest=${manifest.fileCount} actual=${payloadFiles.size}"
            )
        }
        var total = 0L
        for (file in payloadFiles) {
            total += file.length()
        }
        if (total != manifest.totalBytes) {
            errors.add("TOTAL_BYTES mismatch: manifest=${manifest.totalBytes} actual=$total")
        }

        if (manifest.hashes.isNotEmpty()) {
            val byRelative = payloadFiles.associateBy {
                it.relativeTo(backupDir).path.replace(File.separatorChar, '/')
            }
            for (hash in manifest.hashes) {
                val file = byRelative[hash.relativePath]
                if (file == null) {
                    errors.add("Manifest hash references missing file: ${hash.relativePath}")
                    continue
                }
                if (file.length() != hash.size) {
                    errors.add("Size mismatch for ${hash.relativePath}")
                    continue
                }
                val actual = sha256(file)
                if (!actual.equals(hash.sha256, ignoreCase = true)) {
                    errors.add("SHA-256 mismatch for ${hash.relativePath}")
                }
            }
            val listed = manifest.hashes.map { it.relativePath }.toSet()
            for (relative in byRelative.keys) {
                if (relative !in listed) {
                    errors.add("Payload file missing from hash manifest: $relative")
                }
            }
        }
        return errors
    }

    fun checkNoSymlinks(root: Path): List<String> {
        val errors = ArrayList<String>()
        Files.walk(root).use { stream ->
            stream.forEach { p: Path ->
                if (Files.isSymbolicLink(p)) {
                    errors.add(
                        "Symlink not allowed in backup: ${root.relativize(p)}"
                    )
                }
            }
        }
        return errors
    }

    fun payloadFiles(backupDir: File): List<File> = collectPayloadFiles(backupDir)

    private fun collectPayloadFiles(backupDir: File): List<File> =
        collectAllFiles(backupDir.toPath()).filter { file ->
            val rel = file.relativeTo(backupDir).path.replace(File.separatorChar, '/')
            rel != MANIFEST_NAME && rel != COMPLETE_NAME
        }.sortedBy { it.relativeTo(backupDir).path }

    private fun collectAllFiles(root: Path): List<File> {
        val files = ArrayList<File>()
        Files.walk(root).use { stream ->
            stream.forEach { p ->
                if (!Files.isSymbolicLink(p) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(p.toFile())
                }
            }
        }
        return files
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

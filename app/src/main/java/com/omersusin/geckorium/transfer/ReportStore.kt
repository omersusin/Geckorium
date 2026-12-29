package com.omersusin.geckorium.transfer

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.omersusin.geckorium.core.diary.Diary
import java.io.File

/**
 * The full log of every transfer as one text file: readable lines first, the
 * same facts as JSON below them. The file is what a user sends when something
 * went wrong, so it holds only what [Diary] and SafeLog let through.
 *
 * History keeps a short copy of the log; this store has all of it.
 */
class ReportStore(private val context: Context) {

    private val dir = File(context.filesDir, "reports")

    fun save(id: Long, lines: List<String>, diary: Diary) {
        runCatching {
            dir.mkdirs()
            file(id).writeText(lines.joinToString("\n", postfix = "\n") + JSON_TITLE + "\n" + diary.json() + "\n")
            dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
        }
    }

    /** The readable part, or null for a transfer of an older version. */
    fun lines(id: Long): List<String>? =
        runCatching { file(id).readText() }.getOrNull()?.substringBefore(JSON_TITLE)?.lines()?.filter { it.isNotBlank() }

    /** A copy that the app chosen in the share sheet may read, see res/xml/file_paths.xml. */
    fun toShare(id: Long, lines: List<String>): Uri {
        val shared = File(context.cacheDir, "shared").apply { mkdirs() }
        val copy = File(shared, "geckorium-log.txt")
        val full = file(id)
        if (id > 0 && full.isFile) full.copyTo(copy, overwrite = true) else copy.writeText(lines.joinToString("\n"))
        return FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
    }

    fun clear() {
        dir.deleteRecursively()
    }

    private fun file(id: Long) = File(dir, "$id.txt")

    private companion object {
        const val KEEP = 30
        const val JSON_TITLE = "--- report.json ---"
    }
}

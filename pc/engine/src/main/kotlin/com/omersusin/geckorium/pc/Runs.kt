package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * One finished transfer in the history of this computer: names of the two
 * browsers, numbers and the detailed log. No page, site or name of a user.
 */
class Run(
    val id: String,
    val createdMillis: Long,
    val source: String,
    val target: String,
    /** COMPLETE, PARTIAL, CANCELLED or the name of a [PcStopped.Reason]. */
    val status: String,
    val rows: List<Row>,
    /** Folder name of the [PcBackup], or "". */
    val backup: String,
    val log: List<String>,
    /** The same log as report.json. */
    val report: String,
    /** For status UNDONE: the backup that was put back. */
    val undoes: String = ""
) {
    class Row(val category: TransferCategory, val state: StepState, val offered: Int, val moved: Int)

    companion object {
        private const val KEEP = 100

        private fun home(machine: Machine) = File(machine.ownFolder, "runs")

        fun save(
            machine: Machine, source: String, target: String, status: String, rows: List<Row>, backup: String, diary: Diary, undoes: String = "",
            nowMillis: Long = System.currentTimeMillis()
        ): Run {
            Machine.privateFolder(machine.ownFolder.toPath())
            Machine.privateFolder(home(machine).toPath())
            val run = Run(nowMillis.toString(), nowMillis, source, target, status, rows, backup, diary.lines, diary.json(), undoes)
            val json = JSONObject().put("format", 1).put("created", nowMillis).put("source", source).put("target", target)
                .put("status", status).put("backup", backup).put("undoes", undoes).put("log", JSONArray(run.log)).put("report", JSONObject(run.report))
                .put("rows", JSONArray().also { all ->
                    rows.forEach { all.put(JSONObject().put("category", it.category.name).put("state", it.state.name).put("offered", it.offered).put("moved", it.moved)) }
                })
            File(home(machine), "${run.id}.json").writeText(json.toString(1))
            home(machine).listFiles().orEmpty().sortedByDescending { it.name }.drop(KEEP).forEach { it.delete() }
            return run
        }

        /** Newest first. A file that cannot be read is left out. */
        fun list(machine: Machine): List<Run> =
            home(machine).listFiles().orEmpty().filter { it.extension == "json" }.mapNotNull(::read).sortedByDescending { it.createdMillis }

        fun delete(machine: Machine, run: Run) {
            File(home(machine), "${run.id}.json").delete()
        }

        private fun read(file: File): Run? = try {
            val json = JSONObject(file.readText())
            val rows = json.getJSONArray("rows")
            if (json.getInt("format") != 1) null else Run(
                file.nameWithoutExtension, json.getLong("created"), json.getString("source"), json.getString("target"), json.getString("status"),
                (0 until rows.length()).map(rows::getJSONObject).mapNotNull { row ->
                    val category = TransferCategory.entries.firstOrNull { it.name == row.getString("category") } ?: return@mapNotNull null
                    val state = StepState.entries.firstOrNull { it.name == row.getString("state") } ?: StepState.DONE
                    Row(category, state, row.optInt("offered"), row.optInt("moved"))
                },
                json.optString("backup"), json.getJSONArray("log").map { it.toString() }, json.getJSONObject("report").toString(1), json.optString("undoes")
            )
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }
}

package com.omersusin.geckorium.pc.cli

import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.link.DeviceLink
import com.omersusin.geckorium.core.link.Discovery
import com.omersusin.geckorium.core.link.LinkException
import com.omersusin.geckorium.core.link.Receiver
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelException
import com.omersusin.geckorium.core.parcel.ParcelSource
import com.omersusin.geckorium.core.parcel.SealedFile
import com.omersusin.geckorium.core.portable.PasswordCsv
import com.omersusin.geckorium.pc.BrowserFinder
import com.omersusin.geckorium.pc.Launcher
import com.omersusin.geckorium.pc.Machine
import com.omersusin.geckorium.pc.Notice
import com.omersusin.geckorium.pc.PC_CATEGORIES
import com.omersusin.geckorium.pc.PcBackup
import com.omersusin.geckorium.pc.PcProfile
import com.omersusin.geckorium.pc.PcResult
import com.omersusin.geckorium.pc.PcStopped
import com.omersusin.geckorium.pc.PcTransfer
import com.omersusin.geckorium.pc.Run
import com.omersusin.geckorium.pc.RunningCheck
import com.omersusin.geckorium.pc.Texts
import com.omersusin.geckorium.pc.Version
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.net.InetAddress
import java.net.Socket
import kotlin.system.exitProcess

/** Exit codes. Scripts depend on them, so they never change. See docs/cli.md. */
object Exit {
    const val OK = 0
    const val PARTIAL = 1
    const val USAGE = 2
    const val STOPPED = 3
    const val REFUSED = 4
}

fun main(args: Array<String>) {
    // The console of Windows has its own character set. Everything else gets UTF-8.
    val console = System.console()?.charset() ?: Charsets.UTF_8
    System.setOut(PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), true, console))
    System.setErr(PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.err), true, console))
    exitProcess(Cli(args.toList()).run())
}

/** Wrong use of the command line. */
private class Usage(message: String) : Exception(message)

class Cli(private val args: List<String>) {

    private val words = ArrayList<String>()
    private val options = HashMap<String, String>()

    private lateinit var texts: Texts
    private lateinit var machine: Machine
    private lateinit var diary: Diary
    private val json get() = "json" in options

    fun run(): Int {
        texts = Texts.forSystem()
        return try {
            parse()
            options["lang"]?.let { texts = Texts(it.takeIf { l -> l in Texts.LANGUAGES } ?: throw Usage("--lang: en, tr")) }
            machine = Machine.current(options["home"]?.let(::File))
            diary = Diary { if ("verbose" in options) System.err.println(it) }
            diary.add(DiaryCode.SYSTEM, "app" to "CLI", "version" to Version.NAME, "os" to machine.os, "os_version" to System.getProperty("os.version"), "arch" to System.getProperty("os.arch"), "java" to Runtime.version().feature())
            try {
                runBlocking { command() }
            } finally {
                writeLog()
            }
        } catch (e: Usage) {
            System.err.println(e.message)
            Exit.USAGE
        } catch (e: PcStopped) {
            problem(e.reason.name, texts.stopped(e))
            Exit.STOPPED
        } catch (e: ParcelException) {
            problem(e.reason.name, texts["parcel.${e.reason.name}"])
            Exit.STOPPED
        } catch (e: LinkException) {
            problem(e.reason.name, texts["link.${e.reason.name}"])
            if (e.reason == LinkException.Reason.REFUSED) Exit.REFUSED else Exit.STOPPED
        } catch (e: IOException) {
            problem("FILE", texts["cli.file_error"])
            Exit.STOPPED
        }
    }

    private fun parse() {
        var i = 0
        while (i < args.size) {
            val arg = args[i++]
            if (!arg.startsWith("-") || arg == "-") {
                words.add(arg)
                continue
            }
            val name = when (arg) {
                "-h" -> "help"
                "-y" -> "yes"
                "-v" -> "verbose"
                else -> arg.removePrefix("--").substringBefore('=')
            }
            when {
                name in FLAGS -> options[name] = ""
                name !in VALUES -> throw Usage(texts["cli.unknown_option", arg])
                '=' in arg -> options[name] = arg.substringAfter('=')
                else -> options[name] = args.getOrNull(i++) ?: throw Usage(texts["cli.needs_value", arg])
            }
        }
    }

    private suspend fun command(): Int {
        if ("version" in options) return say("geckorium ${Version.NAME}").let { Exit.OK }
        val name = words.firstOrNull()
        if ("help" in options || name == null || name == "help") return say(texts["cli.help"]).let { Exit.OK }
        words.removeAt(0)
        return when (name) {
            "list" -> list()
            "inspect" -> inspect()
            "move" -> move()
            "export" -> export()
            "import" -> import()
            "send" -> send()
            "receive" -> receive()
            "backups" -> backups()
            "restore" -> restore()
            else -> throw Usage(texts["cli.unknown_command", name])
        }.also { if (words.isNotEmpty()) throw Usage(texts["cli.too_many", words.first()]) }
    }

    // ---- Commands ----------------------------------------------------------------

    private fun list(): Int {
        val browsers = BrowserFinder(machine).find()
        if (json) {
            say(JSONArray().also { all ->
                for (profile in browsers.flatMap { it.profiles }) all.put(
                    JSONObject().put("id", profile.id).put("browser", profile.browser.label).put("profile", profile.name)
                        .put("engine", profile.browser.engine.name).put("version", profile.browser.version)
                        .put("folder", profile.folder.path).put("running", RunningCheck.isRunning(profile, machine.os))
                )
            }.toString(1))
            return Exit.OK
        }
        if (browsers.isEmpty()) return say(texts["cli.no_browsers"]).let { Exit.OK }
        val rows = browsers.flatMap { it.profiles }.map { p ->
            listOf(p.id, p.label, p.browser.version, if (RunningCheck.isRunning(p, machine.os)) texts["cli.running"] else "")
        }
        table(listOf(texts["cli.column_id"], texts["cli.column_browser"], texts["cli.column_version"], "")  , rows)
        return Exit.OK
    }

    private suspend fun inspect(): Int {
        val profile = profile(next("cli.which_browser"))
        val read = PcTransfer(machine, diary).read(profile, categories(), primaryPassword())
        if (json) say(JSONObject().put("id", profile.id).put("counts", counts(read.parcel)).put("notices", notices(read.notices)).toString(1))
        else {
            say(profile.label)
            table(null, read.parcel.counts.map { (category, count) -> listOf("  " + texts.category(category), count.toString()) })
            show(read.notices)
        }
        return Exit.OK
    }

    private suspend fun move(): Int {
        val from = profile(next("cli.which_source"))
        val to = profile(next("cli.which_target"))
        if (from.folder == to.folder) throw PcStopped(PcStopped.Reason.SAME_PROFILE, "")
        // Ask before the long part, and never read when the target cannot be written.
        if (RunningCheck.isRunning(to, machine.os)) throw PcStopped(PcStopped.Reason.TARGET_RUNNING, to.browser.label)
        val read = PcTransfer(machine, diary).read(from, categories(), primaryPassword())
        return place(read.parcel, to, read.notices)
    }

    private suspend fun export(): Int {
        val from = profile(next("cli.which_browser"))
        val file = File(options["to"] ?: throw Usage(texts["cli.needs_to_file"]))
        if (file.exists() && "yes" !in options) throw Usage(texts["cli.file_exists", file.name])
        val read = PcTransfer(machine, diary).read(from, categories(), primaryPassword())
        val given = secret("GECKORIUM_FILE_PASSWORD")
        if (given != null && given.length < SealedFile.MIN_PASSWORD) throw Usage(texts["cli.short_password", SealedFile.MIN_PASSWORD])
        val password = given ?: SealedFile.newPassword()
        val next = File(file.absoluteFile.parentFile, file.name + ".part")
        next.outputStream().buffered().use { SealedFile.write(read.parcel, password.toCharArray(), it) }
        java.nio.file.Files.move(next.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        if (json) say(JSONObject().put("file", file.path).put("counts", counts(read.parcel)).put("notices", notices(read.notices))
            .also { if (given == null) it.put("password", password) }.toString(1))
        else {
            say(texts["cli.exported", file.path])
            table(null, read.parcel.counts.map { (category, count) -> listOf("  " + texts.category(category), count.toString()) })
            show(read.notices)
            if (given == null) say(texts["cli.new_password", password])
        }
        return Exit.OK
    }

    private suspend fun import(): Int {
        val file = File(next("cli.which_file"))
        val to = profile(options["to"] ?: throw Usage(texts["cli.needs_to_browser"]))
        if (!file.isFile) throw Usage(texts["cli.no_file", file.path])
        if (file.extension.equals("csv", true)) {
            val logins = PasswordCsv.read(file.readText())
            if (logins.logins.isEmpty()) throw Usage(texts["cli.csv_empty"])
            // A password without a time counts as old, so a newer one in the target stays.
            val parcel = Parcel(ParcelSource("CSV", com.omersusin.geckorium.core.capability.EngineKind.UNKNOWN, machine.os.label, System.currentTimeMillis()), logins = logins.logins)
            return place(parcel, to, emptyList()).also { say(texts["cli.csv_delete", file.name]) }
        }
        val password = secret("GECKORIUM_FILE_PASSWORD") ?: ask(texts["cli.ask_file_password"], hidden = true)
        val parcel = file.inputStream().buffered().use { SealedFile.read(it, password.trim().toCharArray()) }
        return place(parcel.only(categories()), to, emptyList())
    }

    private suspend fun send(): Int {
        val from = profile(next("cli.which_browser"))
        val address = options["device"]
        val (host, port) = if (address != null) {
            address.substringBefore(':') to (address.substringAfter(':', "").toIntOrNull() ?: (Discovery.PORT + 1))
        } else {
            note(texts["cli.searching"])
            val found = Discovery.find(4_000)
            if (found.isEmpty()) throw Usage(texts["cli.nobody_found"])
            val number = if (found.size == 1) 1 else {
                found.forEachIndexed { i, peer -> note("  ${i + 1}  ${peer.name} (${peer.system})") }
                ask(texts["cli.which_device"]).toIntOrNull() ?: 0
            }
            val peer = found.getOrNull(number - 1) ?: throw Usage(texts["cli.which_device"])
            peer.address.hostAddress to peer.port
        }
        val read = PcTransfer(machine, diary).read(from, categories(), primaryPassword())
        show(read.notices)
        val socket = Socket().apply { connect(java.net.InetSocketAddress(InetAddress.getByName(host), port), 8_000) }
        DeviceLink.send(socket, deviceName(), read.parcel, confirm = { code, peer -> sameCode(code, peer) })
        say(texts["cli.sent"])
        return Exit.OK
    }

    private suspend fun receive(): Int {
        val to = options["to"]?.let(::profile)
        val save = options["save"]?.let(::File)
        if ((to == null) == (save == null)) throw Usage(texts["cli.receive_where"])
        // Ask before the other person sends everything for nothing.
        if (to != null && RunningCheck.isRunning(to, machine.os)) throw PcStopped(PcStopped.Reason.TARGET_RUNNING, to.browser.label)
        val parcel = Receiver(deviceName(), machine.os.label).use { receiver ->
            val addresses = Discovery.ownAddresses().joinToString("  ") { "$it:${receiver.port}" }
            note(texts["cli.waiting", deviceName()])
            if (addresses.isNotEmpty()) note(texts["cli.own_address", addresses])
            var shown = "" to ""
            DeviceLink.receive(receiver.accept(), deviceName(), { code, peer -> shown = code to peer }, { offer ->
                note(texts["cli.offer", shown.second, offer.browser])
                offer.counts.forEach { (category, count) -> note("  ${texts.category(category)}: $count") }
                sameCode(shown.first, shown.second)
            })
        } ?: return Exit.REFUSED
        diary.add(DiaryCode.LINK, "received" to true, "from" to parcel.source.system)
        if (to != null) return place(parcel.only(categories()), to, emptyList())
        val password = secret("GECKORIUM_FILE_PASSWORD") ?: SealedFile.newPassword().also { say(texts["cli.new_password", it]) }
        save!!.outputStream().buffered().use { SealedFile.write(parcel, password.toCharArray(), it) }
        say(texts["cli.exported", save.path])
        return Exit.OK
    }

    private fun backups(): Int {
        val all = PcBackup.list(machine)
        if (json) say(JSONArray().also { list ->
            all.forEach { list.put(JSONObject().put("id", it.id).put("browser", it.browserLabel).put("created", it.createdMillis).put("files", it.fileCount).put("bytes", it.bytes)) }
        }.toString(1))
        else if (all.isEmpty()) say(texts["cli.no_backups"])
        else table(null, all.map { listOf(it.id, it.browserLabel, "${it.fileCount}", "${it.bytes / 1024} KB") })
        return Exit.OK
    }

    private fun restore(): Int {
        val id = next("cli.which_backup")
        val backup = PcBackup.list(machine).firstOrNull { it.id == id } ?: throw Usage(texts["cli.no_backup", id])
        if (!yes(texts["cli.confirm_restore", backup.browserLabel])) return Exit.REFUSED
        val present = PcBackup.undo(machine, backup, diary)
        Run.save(machine, backup.browserLabel, backup.browserLabel, "UNDONE", emptyList(), present.id, diary, undoes = backup.id)
        say(texts["cli.restored", backup.browserLabel, present.id])
        return Exit.OK
    }

    // ---- Shared by several commands -------------------------------------------------

    private suspend fun place(parcel: Parcel, to: PcProfile, sourceNotices: List<Notice>): Int {
        if (!json) {
            say(texts["cli.plan", parcel.source.label, to.label])
            table(null, parcel.counts.map { (category, count) -> listOf("  " + texts.category(category), count.toString()) })
        }
        if ("dry-run" in options) {
            if (json) say(JSONObject().put("dry_run", true).put("counts", counts(parcel)).put("notices", notices(sourceNotices)).toString(1))
            else show(sourceNotices).also { say(texts["cli.dry_run"]) }
            return Exit.OK
        }
        if (!yes(texts["cli.confirm_move", to.label])) return Exit.REFUSED
        val result = try {
            PcTransfer(machine, diary).write(parcel, to, secret("GECKORIUM_TARGET_PRIMARY_PASSWORD").orEmpty())
        } catch (e: PcStopped) {
            Run.save(machine, parcel.source.label, to.browser.label, e.reason.name, emptyList(), "", diary)
            throw e
        }
        // The window shows it in its history, with the log and "Undo".
        Run.save(machine, parcel.source.label, to.browser.label, if (result.complete) "COMPLETE" else "PARTIAL", result.categories.map {
            Run.Row(it.category, it.state, parcel.counts[it.category] ?: 0, it.moved + it.there)
        }, result.backup?.id.orEmpty(), diary)
        report(result, sourceNotices)
        if ("open-tabs" in options && result.tabsToOpen.isNotEmpty() && !Launcher(machine).open(to, result.tabsToOpen)) say(texts["cli.tabs_failed"])
        return if (result.complete) Exit.OK else Exit.PARTIAL
    }

    private fun report(result: PcResult, sourceNotices: List<Notice>) {
        if (json) {
            say(JSONObject()
                .put("complete", result.complete)
                .put("backup", result.backup?.id ?: JSONObject.NULL)
                .put("categories", JSONArray().also { all ->
                    result.categories.forEach { all.put(JSONObject().put("category", it.category.name).put("state", it.state.name).put("moved", it.moved).put("there", it.there).put("notices", notices(it.notices))) }
                })
                .put("source_notices", notices(sourceNotices))
                .put("tabs_to_open", JSONArray(result.tabsToOpen))
                .put("store_links", JSONArray().also { all -> result.storeLinks.forEach { all.put(JSONObject().put("name", it.name).put("url", it.url)) } })
                .toString(1))
            return
        }
        say("")
        table(null, result.categories.map { listOf("  " + texts.category(it.category), texts.state(it.state), it.moved.toString(), if (it.there == 0) "" else texts["cli.there", it.there]) })
        show(sourceNotices + result.categories.flatMap { it.notices })
        if (result.storeLinks.isNotEmpty()) {
            say("")
            result.storeLinks.forEach { say("  ${it.name}: ${it.url}") }
        }
        if (result.tabsToOpen.isNotEmpty() && "open-tabs" !in options) say(texts["cli.use_open_tabs"])
        result.backup?.let { say(texts["cli.backup_made", it.id]) }
    }

    private fun sameCode(code: String, peer: String): Boolean {
        note(texts["cli.code", peer, code.chunked(3).joinToString(" ")])
        // Never answered by --yes: the comparison is the whole protection.
        return ask(texts["cli.same_code"]).trim().lowercase() in YES
    }

    private fun categories(): Set<TransferCategory> {
        val only = options["only"] ?: return PC_CATEGORIES.toSet()
        return only.split(',').map { word ->
            PC_CATEGORIES.firstOrNull { it.name.equals(word.trim().replace('-', '_'), true) || it.name.removePrefix("OPEN_").equals(word.trim(), true) }
                ?: throw Usage(texts["cli.unknown_category", word, PC_CATEGORIES.joinToString(", ") { it.name.lowercase().replace('_', '-') }])
        }.toSet()
    }

    private fun profile(id: String): PcProfile =
        BrowserFinder(machine).find().flatMap { it.profiles }.firstOrNull { it.id.equals(id, true) }
            ?: throw Usage(texts["cli.no_browser", id])

    private fun next(question: String): String = if (words.isNotEmpty()) words.removeAt(0) else throw Usage(texts[question])

    private fun deviceName(): String = options["name"] ?: try {
        InetAddress.getLocalHost().hostName.take(40)
    } catch (_: IOException) {
        machine.os.label
    }

    private fun primaryPassword() = secret("GECKORIUM_PRIMARY_PASSWORD").orEmpty()

    /** Secrets come from the environment, never from an argument: other users can see arguments. */
    private fun secret(name: String): String? = System.getenv(name)?.takeIf { it.isNotEmpty() }

    private fun yes(question: String): Boolean = "yes" in options || ask(question).trim().lowercase() in YES

    private fun ask(question: String, hidden: Boolean = false): String {
        val console = System.console()
        if (console != null && hidden) return String(console.readPassword("%s ", question) ?: charArrayOf())
        System.err.print("$question ")
        System.err.flush()
        return readlnOrNull() ?: throw Usage(texts["cli.no_answer"])
    }

    // ---- Output ------------------------------------------------------------------------

    private fun say(text: String) = println(text)

    /** For people while the command runs. Goes to the error stream, so that --json stays clean. */
    private fun note(text: String) = System.err.println(text)

    private fun problem(code: String, text: String) {
        diary.add(DiaryCode.END, "status" to code)
        if (json) say(JSONObject().put("error", code).put("message", text).toString(1)) else System.err.println(text)
    }

    private fun show(notices: List<Notice>) {
        for (notice in notices) if (!json) say("  - ${texts.category(notice.category)}: ${texts.notice(notice)}")
    }

    private fun counts(parcel: Parcel) = JSONObject().also { all -> parcel.counts.forEach { (k, v) -> all.put(k.name, v) } }

    private fun notices(list: List<Notice>) = JSONArray().also { all ->
        list.forEach { all.put(JSONObject().put("id", it.id.name).put("category", it.category.name).put("text", texts.notice(it))) }
    }

    private fun table(head: List<String>?, rows: List<List<String>>) {
        val all = listOfNotNull(head) + rows
        if (all.isEmpty()) return
        val widths = all[0].indices.map { i -> all.maxOf { it[i].length } }
        all.forEach { row -> say(row.mapIndexed { i, text -> text.padEnd(widths[i]) }.joinToString("  ").trimEnd()) }
    }

    private fun writeLog() {
        val target = options["log"] ?: return
        try {
            File(target).writeText(if (target.endsWith(".json")) diary.json() else diary.lines.joinToString("\n", postfix = "\n"))
        } catch (_: IOException) {
            note(texts["cli.file_error"])
        }
    }

    private companion object {
        val FLAGS = setOf("json", "yes", "dry-run", "verbose", "help", "version", "open-tabs")
        val VALUES = setOf("only", "to", "save", "home", "lang", "log", "device", "name")
        val YES = setOf("y", "yes", "e", "evet")
    }
}

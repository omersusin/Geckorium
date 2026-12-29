package com.omersusin.geckorium.pc.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.link.DeviceLink
import com.omersusin.geckorium.core.link.Discovery
import com.omersusin.geckorium.core.link.LinkException
import com.omersusin.geckorium.core.link.LinkOffer
import com.omersusin.geckorium.core.link.LinkPeer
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
import com.omersusin.geckorium.pc.NoticeId
import com.omersusin.geckorium.pc.PC_CATEGORIES
import com.omersusin.geckorium.pc.PcBackup
import com.omersusin.geckorium.pc.PcBrowser
import com.omersusin.geckorium.pc.PcProfile
import com.omersusin.geckorium.pc.PcRead
import com.omersusin.geckorium.pc.PcResult
import com.omersusin.geckorium.pc.PcStopped
import com.omersusin.geckorium.pc.PcTransfer
import com.omersusin.geckorium.pc.Run
import com.omersusin.geckorium.pc.RunningCheck
import com.omersusin.geckorium.pc.Texts
import com.omersusin.geckorium.pc.Version
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class Tab { MOVE, RECEIVE, HISTORY, SETTINGS }

/** One end of a transfer. */
sealed interface Spot {
    class Browser(val profile: PcProfile) : Spot
    /** Data that is already here: from a file or from another device. */
    class Box(val parcel: Parcel, val title: String) : Spot
    /** Only as target: an encrypted file. */
    object NewFile : Spot
    /** Only as target: a device in this network. */
    object Device : Spot
}

enum class Stage { CHOOSE, READING, REVIEW, WRITING, DONE }

/** What the last transfer led to. */
sealed interface Outcome {
    class Moved(val result: PcResult, val run: Run) : Outcome
    class Saved(val file: File, val password: String) : Outcome
    class Sent(val device: String) : Outcome
}

/** Talking to another device, on either side. */
class Talk {
    var peers by mutableStateOf(emptyList<LinkPeer>())
    var peer by mutableStateOf("")
    var code by mutableStateOf("")
    var offer by mutableStateOf<LinkOffer?>(null)
    /** The person here has compared the code. */
    var agreed by mutableStateOf(false)
    var bytes by mutableStateOf(0L)
    internal var answer: CompletableDeferred<Boolean>? = null

    fun say(yes: Boolean) {
        agreed = yes
        answer?.complete(yes)
    }

    fun clear() {
        answer?.complete(false)
        answer = null
        peer = ""; code = ""; offer = null; agreed = false; bytes = 0
    }
}

/**
 * Everything that the window shows. The screens only read this class and call
 * its functions, so a new screen never touches a browser itself.
 */
class Desk(val machine: Machine, private val scope: CoroutineScope, language: String? = null) {

    // ---- Settings -------------------------------------------------------------------

    private val settingsFile = File(machine.ownFolder, "settings.json")
    private val saved = try { JSONObject(settingsFile.readText()) } catch (_: IOException) { JSONObject() } catch (_: JSONException) { JSONObject() }

    var texts by mutableStateOf(language?.let(::Texts) ?: saved.optString("language").takeIf { it in Texts.LANGUAGES }?.let(::Texts) ?: Texts.forSystem())
        private set
    /** "system", "light" or "dark" */
    var theme by mutableStateOf(saved.optString("theme", "system"))
        private set
    var deviceName by mutableStateOf(saved.optString("device").ifBlank { computerName() })
        private set

    fun chooseLanguage(language: String) { texts = Texts(language); saveSettings() }
    fun chooseTheme(name: String) { theme = name; saveSettings() }
    fun nameDevice(name: String) { deviceName = name.take(40); saveSettings() }

    private fun saveSettings() = try {
        Machine.privateFolder(machine.ownFolder.toPath())
        settingsFile.writeText(JSONObject().put("language", texts.language).put("theme", theme).put("device", deviceName).toString(1))
    } catch (_: IOException) {
        problem = texts["cli.file_error"]
    }

    private fun computerName() = try { InetAddress.getLocalHost().hostName.take(40) } catch (_: IOException) { machine.os.label }

    // ---- Browsers ---------------------------------------------------------------------

    val launcher = Launcher(machine)
    val logos = Logos(launcher, machine.os)
    var tab by mutableStateOf(Tab.MOVE)
        private set
    var looking by mutableStateOf(true)
        private set
    var browsers by mutableStateOf(emptyList<PcBrowser>())
        private set
    val profiles: List<PcProfile> get() = browsers.flatMap { it.profiles }
    /** Folders of the profiles whose browser is open now. */
    var running by mutableStateOf(emptySet<File>())
        private set

    var from by mutableStateOf<Spot?>(null)
        private set
    var to by mutableStateOf<Spot?>(null)
        private set
    /** Passwords are the user's own decision, so they start switched off. */
    val chosen = mutableStateMapOf<TransferCategory, Boolean>().also { all -> PC_CATEGORIES.forEach { all[it] = it != TransferCategory.PASSWORDS } }

    fun go(next: Tab) {
        if (tab == Tab.RECEIVE && next != Tab.RECEIVE) stopReceiving()
        tab = next
        problem = null
        if (next == Tab.RECEIVE) startReceiving()
        if (next == Tab.HISTORY) scope.launch(Dispatchers.IO) { runs = Run.list(machine) }
    }

    suspend fun look() {
        looking = true
        val found = withContext(Dispatchers.IO) { BrowserFinder(machine).find() }
        browsers = found
        looking = false
        val all = found.flatMap { it.profiles }
        fun same(spot: Spot?) = if (spot is Spot.Browser) all.firstOrNull { it.folder == spot.profile.folder }?.let { Spot.Browser(it) } else spot
        from = same(from) ?: all.firstOrNull()?.let { Spot.Browser(it) }
        val source = (from as? Spot.Browser)?.profile
        // Most people change the engine, so that is the first suggestion.
        to = same(to) ?: (all.firstOrNull { it.browser.engine != source?.browser?.engine } ?: all.firstOrNull { it.folder != source?.folder })?.let { Spot.Browser(it) }
        checkRunning()
    }

    fun refresh() {
        scope.launch { look() }
    }

    /** Runs as long as the window is open. The card of a browser says at once when it was closed. */
    suspend fun watch() {
        while (scope.isActive) {
            delay(2_000)
            if (stage == Stage.CHOOSE || stage == Stage.REVIEW) checkRunning()
        }
    }

    private suspend fun checkRunning() {
        running = withContext(Dispatchers.IO) { profiles.filter { RunningCheck.isRunning(it, machine.os) }.mapTo(HashSet()) { it.folder } }
    }

    fun isRunning(spot: Spot?) = spot is Spot.Browser && spot.profile.folder in running

    fun chooseFrom(spot: Spot) {
        if (spot is Spot.Browser && spot.profile.folder == (to as? Spot.Browser)?.profile?.folder) to = from.takeIf { it is Spot.Browser }
        from = spot
        reset()
    }

    fun chooseTo(spot: Spot) {
        if (spot is Spot.Browser && spot.profile.folder == (from as? Spot.Browser)?.profile?.folder) {
            val old = to as? Spot.Browser ?: return
            from = old
            to = spot
            return reset()
        }
        to = spot
        // The source was read already and is still good.
        if (stage == Stage.DONE) reset() else problem = null
        if (spot !is Spot.Device) stopSearch()
    }

    val canSwap: Boolean get() = from is Spot.Browser && to is Spot.Browser && !busy

    fun swap() {
        if (!canSwap) return
        val old = from
        from = to
        to = old
        reset()
    }

    // ---- The transfer --------------------------------------------------------------------

    var stage by mutableStateOf(Stage.CHOOSE)
        private set
    var active by mutableStateOf<TransferCategory?>(null)
        private set
    private var stepsDone by mutableStateOf(0)
    var read by mutableStateOf<PcRead?>(null)
        private set
    val written = mutableStateMapOf<TransferCategory, Boolean>()
    var outcome by mutableStateOf<Outcome?>(null)
        private set
    /** One sentence, shown until the next step. */
    var problem by mutableStateOf<String?>(null)
    /** "source" or "target" when Firefox asks for its primary password. */
    var askPrimary by mutableStateOf<String?>(null)
    private val primary = HashMap<String, String>()

    private var job: Job? = null
    @Volatile private var stop = false
    var stopping by mutableStateOf(false)
        private set
    private var diary = Diary()

    val busy: Boolean get() = stage == Stage.READING || stage == Stage.WRITING
    val parcel: Parcel? get() = (from as? Spot.Box)?.parcel ?: read?.parcel
    val categories: List<TransferCategory> get() = (from as? Spot.Box)?.parcel?.counts?.keys?.let { keys -> PC_CATEGORIES.filter { it in keys } } ?: PC_CATEGORIES
    private val wanted: Set<TransferCategory> get() = categories.filterTo(LinkedHashSet()) { chosen[it] == true }
    val nothingChosen: Boolean get() = wanted.isEmpty()

    /** 0..1 for the line with the gecko. */
    val progress: Float
        get() = when (stage) {
            Stage.CHOOSE -> 0f
            Stage.READING -> 0.35f * stepsDone / wanted.size.coerceAtLeast(1)
            Stage.REVIEW -> 0.35f
            Stage.WRITING -> 0.35f + 0.65f * stepsDone / wanted.size.coerceAtLeast(1)
            Stage.DONE -> 1f
        }

    fun toggle(category: TransferCategory) {
        if (busy || stage == Stage.DONE) return
        val on = chosen[category] != true
        chosen[category] = on
        // What was not read yet has to be read first.
        if (on && read != null && category !in read!!.parcel.counts) reset()
    }

    fun reset() {
        stage = Stage.CHOOSE
        read = null
        outcome = null
        problem = null
        active = null
        written.clear()
        stopSearch()
        if (from is Spot.Box) stage = Stage.REVIEW
    }

    private fun begin(next: Stage) {
        problem = null
        stop = false
        stopping = false
        stepsDone = 0
        written.clear()
        stage = next
    }

    private fun newDiary() = Diary().also {
        it.add(
            DiaryCode.SYSTEM, "app" to "DESKTOP", "version" to Version.NAME, "os" to machine.os, "os_version" to System.getProperty("os.version"),
            "arch" to System.getProperty("os.arch"), "java" to Runtime.version().feature()
        )
        diary = it
    }

    private fun transfer() = PcTransfer(machine, diary, { stop }) { category, done ->
        if (done) {
            written[category] = true
            // Both live in one database and are written together.
            if (category == TransferCategory.HISTORY && stage == Stage.WRITING) written[TransferCategory.BOOKMARKS] = true
        } else active = category
        stepsDone = if (stage == Stage.READING) wanted.indexOf(category).coerceAtLeast(0) else wanted.count { written[it] == true }
    }

    fun startReading() {
        val source = (from as? Spot.Browser)?.profile ?: return
        if (busy || nothingChosen) return
        begin(Stage.READING)
        newDiary()
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { transfer().read(source, wanted, primary["source"].orEmpty()) }
                read = result
                stage = Stage.REVIEW
                if (result.notices.any { it.id == NoticeId.PRIMARY_PASSWORD }) askPrimary = "source"
            } catch (e: Exception) {
                failed(e)
                stage = Stage.CHOOSE
            }
            active = null
        }
    }

    fun stop() {
        stop = true
        stopping = true
    }

    fun givePrimary(password: String) {
        val which = askPrimary ?: return
        primary[which] = password
        askPrimary = null
        if (which == "source") startReading()
    }

    /** The main button after the user has seen the numbers. */
    fun startWriting(chooseFile: () -> File?) {
        val data = parcel?.only(wanted) ?: return
        if (busy || nothingChosen) return
        when (val target = to) {
            is Spot.Browser -> write(data, target.profile)
            Spot.NewFile -> chooseFile()?.let { save(data, it) }
            else -> Unit
        }
    }

    private fun write(data: Parcel, target: PcProfile) {
        val source = data.source.label
        if (from is Spot.Box) newDiary()
        begin(Stage.WRITING)
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { transfer().write(data, target, primary["target"].orEmpty()) }
                val run = remember(source, target.browser.label, if (result.complete) "COMPLETE" else "PARTIAL", result.categories.map {
                    Run.Row(it.category, it.state, data.counts[it.category] ?: 0, it.moved + it.there)
                }, result.backup?.id.orEmpty())
                outcome = Outcome.Moved(result, run)
                stage = Stage.DONE
                if (result.categories.any { r -> r.notices.any { it.id == NoticeId.PRIMARY_PASSWORD } }) askPrimary = "target"
            } catch (e: Exception) {
                remember(source, target.browser.label, (e as? PcStopped)?.reason?.name ?: "FAILED", emptyList(), "")
                failed(e)
                stage = Stage.REVIEW
            }
            active = null
        }
    }

    private suspend fun remember(source: String, target: String, status: String, rows: List<Run.Row>, backup: String): Run =
        withContext(Dispatchers.IO) { Run.save(machine, source, target, status, rows, backup, diary) }

    private fun failed(e: Exception) {
        problem = when (e) {
            is PcStopped -> texts.stopped(e)
            is ParcelException -> texts["parcel.${e.reason.name}"]
            is LinkException -> texts["link.${e.reason.name}"]
            is kotlinx.coroutines.CancellationException -> throw e
            is IOException -> texts["cli.file_error"]
            else -> {
                diary.error("desktop", e)
                texts["ui.unexpected"]
            }
        }
    }

    fun notices(category: TransferCategory): List<Notice> {
        val moved = (outcome as? Outcome.Moved)?.result?.categories?.firstOrNull { it.category == category }?.notices.orEmpty()
        return (read?.notices.orEmpty().filter { it.category == category } + moved).filter { it.id != NoticeId.NOTHING_THERE }
    }

    fun state(category: TransferCategory): StepState? = (outcome as? Outcome.Moved)?.result?.categories?.firstOrNull { it.category == category }?.state
    /** How many of the items the user finds in the target now. */
    fun arrived(category: TransferCategory): Int? = resultOf(category)?.let { it.moved + it.there }
    fun there(category: TransferCategory): Int = resultOf(category)?.there ?: 0
    private fun resultOf(category: TransferCategory) = (outcome as? Outcome.Moved)?.result?.categories?.firstOrNull { it.category == category }

    fun openTabs() {
        val target = (to as? Spot.Browser)?.profile ?: return
        val result = (outcome as? Outcome.Moved)?.result ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { launcher.open(target, result.tabsToOpen) }
            if (!ok) problem = texts["cli.tabs_failed"]
        }
    }

    /** Opens the store in the browser that should get the extension. */
    fun openStore(url: String) {
        val target = (to as? Spot.Browser)?.profile ?: return
        scope.launch { if (!withContext(Dispatchers.IO) { launcher.open(target, listOf(url)) }) problem = texts["cli.tabs_failed"] }
    }

    // ---- Files -------------------------------------------------------------------------------

    private fun save(data: Parcel, file: File) {
        begin(Stage.WRITING)
        job = scope.launch {
            try {
                val password = SealedFile.newPassword()
                withContext(Dispatchers.IO) {
                    val part = File(file.absoluteFile.parentFile, file.name + ".part")
                    part.outputStream().buffered().use { SealedFile.write(data, password.toCharArray(), it) }
                    Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                diary.add(DiaryCode.END, "status" to "SAVED", "bytes" to file.length())
                outcome = Outcome.Saved(file, password)
                stage = Stage.DONE
            } catch (e: Exception) {
                failed(e)
                stage = Stage.REVIEW
            }
        }
    }

    /** A chosen file that waits for its password. */
    var lockedFile by mutableStateOf<File?>(null)

    fun openFile(file: File) {
        problem = null
        if (!file.extension.equals("csv", true)) {
            lockedFile = file
            return
        }
        scope.launch {
            try {
                val logins = withContext(Dispatchers.IO) { PasswordCsv.read(file.readText()).logins }
                if (logins.isEmpty()) problem = texts["cli.csv_empty"]
                else {
                    chosen[TransferCategory.PASSWORDS] = true
                    chooseFrom(Spot.Box(Parcel(ParcelSource("CSV", EngineKind.UNKNOWN, machine.os.label, System.currentTimeMillis()), logins = logins), file.name))
                    problem = texts["cli.csv_delete", file.name]
                }
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun unlockFile(password: String) {
        val file = lockedFile ?: return
        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) { file.inputStream().buffered().use { SealedFile.read(it, password.trim().toCharArray()) } }
                lockedFile = null
                chooseFrom(Spot.Box(data, data.source.label))
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    // ---- Sending -------------------------------------------------------------------------------

    val sending = Talk()
    private var search: Job? = null
    private var socket: Socket? = null

    /** Looks for devices until [stopSearch]. */
    fun startSearch() {
        if (search?.isActive == true) return
        search = scope.launch(Dispatchers.IO) {
            while (isActive) sending.peers = Discovery.find(2_500)
        }
    }

    private fun stopSearch() {
        search?.cancel()
        search = null
        sending.peers = emptyList()
    }

    fun send(host: String, port: Int) {
        val data = parcel?.only(wanted) ?: return
        if (busy) return
        search?.cancel()
        sending.clear()
        begin(Stage.WRITING)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val answer = CompletableDeferred<Boolean>().also { sending.answer = it }
                    val link = Socket().also { socket = it }
                    link.connect(InetSocketAddress(InetAddress.getByName(host), port), 8_000)
                    DeviceLink.send(link, deviceName, data, { code, peer ->
                        sending.peer = peer
                        sending.code = code
                        runBlocking { answer.await() }
                    }) { sending.bytes = it }
                }
                diary.add(DiaryCode.LINK, "sent" to true, "bytes" to sending.bytes)
                diary.add(DiaryCode.END, "status" to "SENT")
                outcome = Outcome.Sent(sending.peer)
                stage = Stage.DONE
            } catch (e: Exception) {
                val wanted = !stop
                failed(if (e is IOException && e !is LinkException) LinkException(LinkException.Reason.LOST) else e)
                if (!wanted) problem = null
                stage = Stage.REVIEW
                startSearch()
            }
            sending.clear()
        }
    }

    fun stopSending() {
        stop = true
        sending.clear()
        try { socket?.close() } catch (_: IOException) { }
    }

    // ---- Receiving -----------------------------------------------------------------------------

    val receiving = Talk()
    var ownAddresses by mutableStateOf(emptyList<String>())
        private set
    var canBeFound by mutableStateOf(true)
        private set
    private var receiver: Receiver? = null
    private var guest: Socket? = null

    private fun startReceiving() {
        if (receiver != null) return
        receiving.clear()
        scope.launch(Dispatchers.IO) {
            val open = try {
                Receiver(deviceName, machine.os.label)
            } catch (_: IOException) {
                problem = texts["link.LOST"]
                return@launch
            }
            receiver = open
            canBeFound = open.canBeFound
            ownAddresses = Discovery.ownAddresses().map { "$it:${open.port}" }
            while (receiver === open) {
                val socket = try { open.accept() } catch (_: IOException) { break }
                guest = socket
                try {
                    val answer = CompletableDeferred<Boolean>().also { receiving.answer = it }
                    val data = DeviceLink.receive(socket, deviceName, { code, peer ->
                        receiving.peer = peer
                        receiving.code = code
                    }, { offer ->
                        problem = null
                        receiving.offer = offer
                        runBlocking { answer.await() }
                    }) { receiving.bytes = it }
                    if (data != null) withContext(Dispatchers.Main) {
                        if (data.logins != null) chosen[TransferCategory.PASSWORDS] = true
                        chooseFrom(Spot.Box(data, data.source.label))
                        go(Tab.MOVE)
                    }
                } catch (e: Exception) {
                    if (receiver === open) failed(e)
                }
                receiving.clear()
            }
        }
    }

    private fun stopReceiving() {
        receiver?.close()
        receiver = null
        receiving.clear()
        try { guest?.close() } catch (_: IOException) { }
    }

    /** A changed name has to be announced again. */
    fun restartReceiving() {
        stopReceiving()
        startReceiving()
    }

    // ---- History --------------------------------------------------------------------------------

    var runs by mutableStateOf(emptyList<Run>())
        private set
    var opened by mutableStateOf<Run?>(null)

    /** Its backup was put back already. */
    fun isUndone(run: Run) = run.backup.isNotEmpty() && runs.any { it.undoes == run.backup }

    fun canUndo(run: Run) = run.backup.isNotEmpty() && !isUndone(run) && File(machine.ownFolder, "backups/${run.backup}/manifest.json").isFile

    fun undo(run: Run) {
        problem = null
        scope.launch {
            try {
                val log = newDiary()
                withContext(Dispatchers.IO) {
                    val backup = PcBackup.list(machine).firstOrNull { it.id == run.backup } ?: throw PcStopped(PcStopped.Reason.BACKUP_BROWSER_GONE, run.target)
                    val present = PcBackup.undo(machine, backup, log)
                    Run.save(machine, run.source, run.target, "UNDONE", emptyList(), present.id, log, undoes = run.backup)
                }
                runs = withContext(Dispatchers.IO) { Run.list(machine) }
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    /** Also deletes the backup. */
    fun delete(run: Run) {
        scope.launch {
            withContext(Dispatchers.IO) {
                PcBackup.list(machine).firstOrNull { it.id == run.backup }?.delete()
                Run.delete(machine, run)
            }
            if (opened === run) opened = null
            runs = withContext(Dispatchers.IO) { Run.list(machine) }
        }
    }

    fun saveLog(run: Run, file: File) = try {
        file.writeText(if (file.extension.equals("json", true)) run.report else run.log.joinToString("\n", postfix = "\n"))
    } catch (_: IOException) {
        problem = texts["cli.file_error"]
    }
}

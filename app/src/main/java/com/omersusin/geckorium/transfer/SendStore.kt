package com.omersusin.geckorium.transfer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.CategoryTally
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.TransferPlan
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.link.DeviceLink
import com.omersusin.geckorium.core.link.Discovery
import com.omersusin.geckorium.core.link.LinkException
import com.omersusin.geckorium.core.link.LinkPeer
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.SealedFile
import com.omersusin.geckorium.model.MigrationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Why a send or a receive ended. The screens have a sentence for each. */
enum class LinkProblem { NOT_TRUSTED, NEWER_VERSION, REFUSED, TIMEOUT, LOST, BAD_ADDRESS, FILE }

internal fun LinkException.toProblem() = LinkProblem.valueOf(reason.name)

enum class SendStep { CHOOSE, READING, READY, CODE, SENDING, SENT, SAVED }

data class SendState(
    val step: SendStep = SendStep.CHOOSE,
    /** What the user switched off. Passwords only go when somebody asks for it. */
    val off: Set<TransferCategory> = setOf(TransferCategory.PASSWORDS),
    val label: String = "",
    /** What was read, one row per category. */
    val tallies: List<CategoryTally> = emptyList(),
    val stopping: Boolean = false,
    val peers: List<LinkPeer> = emptyList(),
    val peer: String = "",
    val code: String = "",
    val bytes: Long = 0,
    /** The file is being encrypted. Making the key takes seconds on a slow phone. */
    val saving: Boolean = false,
    /** Password of the saved file. Shown once and never stored. */
    val filePassword: String = "",
    val problem: LinkProblem? = null,
    /** What the engine said when the browser could not be read. */
    val message: String = ""
)

/**
 * Sends a browser of this phone to another device: read it into a [Parcel],
 * find the device, compare the code, send. The same parcel can go into a file.
 *
 * It lives in [AppGraph], so turning the phone does not end a connection.
 */
class SendStore(private val graph: AppGraph) {

    private val _state = MutableStateFlow(SendState())
    val state: StateFlow<SendState> = _state.asStateFlow()

    private var parcel: Parcel? = null
    private var search: Job? = null
    private var forgetting: Job? = null
    private var socket: Socket? = null
    private var answer: CompletableDeferred<Boolean>? = null

    /** The browser is being read. No transfer may start now. */
    val isReading: Boolean get() = _state.value.step == SendStep.READING

    fun switch(category: TransferCategory, on: Boolean) =
        _state.update { it.copy(off = if (on) it.off - category else it.off + category, message = "") }

    fun read(source: BrowserRef, categories: Set<TransferCategory>) {
        if (graph.transfers.isBusy || isReading || categories.isEmpty()) return
        val ledger = TransferLedger(TransferPlan.sort(categories)) { rows -> _state.update { it.copy(tallies = rows) } }
        _state.value = SendState(SendStep.READING, label = source.label, tallies = ledger.snapshot())
        val log = graph.transfers.log
        log.clear()
        graph.scope.launch(Dispatchers.IO) {
            val diary = Diary(onLine = log::put)
            val (result, data) = graph.mover.pack(source.packageName, ledger, diary) { log.add(it.detail) }
            val rows = ledger.snapshot()
            if (data == null) {
                val why = (result as? MigrationResult.Failure)?.takeIf { !it.aftermath.isCancelled }?.error.orEmpty()
                _state.value = SendState(message = why)
                return@launch
            }
            parcel = data
            forgetLater()
            _state.value = SendState(SendStep.READY, label = source.label, tallies = rows)
        }
    }

    fun stopReading() {
        if (!isReading) return
        _state.update { it.copy(stopping = true) }
        graph.scope.launch(Dispatchers.IO) { runCatching { graph.mover.requestCancel() } }
    }

    // ---- Another device ----------------------------------------------------------

    /** Looks as long as the list is on the screen. */
    fun search(on: Boolean) {
        if (!on) {
            search?.cancel()
            search = null
        } else if (search?.isActive != true) {
            search = graph.scope.launch(Dispatchers.IO) {
                while (isActive) {
                    val found = try {
                        Discovery.find(SEARCH_MILLIS)
                    } catch (_: IOException) {
                        delay(SEARCH_MILLIS)
                        emptyList()
                    }
                    if (isActive) _state.update { it.copy(peers = found) }
                }
            }
        }
    }

    fun sendTo(peer: LinkPeer) = connect(peer.name, InetSocketAddress(peer.address, peer.port))

    /** "192.168.1.20" or "192.168.1.20:47772" */
    fun sendTo(address: String) {
        val host = address.substringBefore(':').trim()
        val port = if (':' in address) address.substringAfter(':').trim().toIntOrNull() else Discovery.PORT + 1
        // Only an address. A name would be looked up on the internet.
        if (!IPV4.matches(host) || port == null || port !in 1..65535) {
            _state.update { it.copy(problem = LinkProblem.BAD_ADDRESS) }
            return
        }
        connect(host, InetSocketAddress(host, port))
    }

    private fun connect(name: String, address: InetSocketAddress) {
        val data = parcel ?: return reset()
        if (_state.value.step != SendStep.READY) return
        val wait = CompletableDeferred<Boolean>().also { answer = it }
        _state.update { it.copy(step = SendStep.CODE, peer = name, code = "", bytes = 0, problem = null) }
        val diary = Diary(onLine = graph.transfers.log::put)
        graph.scope.launch(Dispatchers.IO) {
            try {
                val link = Socket().also { socket = it }
                link.connect(address, CONNECT_MILLIS)
                DeviceLink.send(link, graph.deviceName, data, { code, peer ->
                    _state.update { it.copy(code = code, peer = peer) }
                    runBlocking { wait.await() }
                }) { sent -> _state.update { it.copy(step = SendStep.SENDING, bytes = sent) } }
                diary.add(DiaryCode.LINK, "sent" to true, "bytes" to _state.value.bytes)
                _state.update { it.copy(step = SendStep.SENT) }
                forget()
            } catch (e: IOException) {
                val problem = (e as? LinkException)?.toProblem() ?: LinkProblem.LOST
                diary.add(DiaryCode.LINK, "sent" to false, "reason" to problem)
                // A person who pressed "different" knows why it ended.
                val own = wait.isCompleted && !runBlocking { wait.await() }
                _state.update {
                    if (it.step == SendStep.CHOOSE) it
                    else it.copy(step = SendStep.READY, code = "", problem = problem.takeIf { !own })
                }
            } finally {
                socket = null
            }
        }
    }

    /** The person compared the two codes. */
    fun sameCode(same: Boolean) {
        answer?.complete(same)
        if (same) _state.update { if (it.step == SendStep.CODE) it.copy(step = SendStep.SENDING) else it }
        else hangUp()
    }

    fun hangUp() {
        answer?.complete(false)
        val open = socket ?: return
        graph.scope.launch(Dispatchers.IO) { runCatching { open.close() } }
    }

    // ---- A file --------------------------------------------------------------------

    fun saveTo(resolver: ContentResolver, uri: Uri) {
        val data = parcel ?: return reset()
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, problem = null) }
        graph.scope.launch(Dispatchers.IO) {
            val password = SealedFile.newPassword()
            val done = try {
                resolver.openOutputStream(uri, "wt")?.use { SealedFile.write(data, password.toCharArray(), it) } != null
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
            if (!_state.value.saving) {
                // The screen was closed, so nobody saw the password. Nobody could open this file.
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                return@launch
            }
            _state.update {
                if (done) it.copy(step = SendStep.SAVED, saving = false, filePassword = password)
                else it.copy(saving = false, problem = LinkProblem.FILE)
            }
        }
    }

    // ---- Tidying up -------------------------------------------------------------------

    /** The screen was closed. Reading goes on until its safe point. */
    fun reset() {
        search(false)
        hangUp()
        forget()
        if (isReading) stopReading() else _state.value = SendState()
    }

    private fun forget() {
        parcel = null
        forgetting?.cancel()
    }

    /** Passwords and cookies must not stay in memory because a screen was left open. */
    private fun forgetLater() {
        forgetting?.cancel()
        forgetting = graph.scope.launch {
            delay(KEEP_MILLIS)
            if (_state.value.step == SendStep.READY) reset()
        }
    }

    private companion object {
        const val SEARCH_MILLIS = 2_500L
        const val CONNECT_MILLIS = 8_000
        const val KEEP_MILLIS = 30 * 60 * 1_000L
        val IPV4 = Regex("(\\d{1,3})(\\.\\d{1,3}){3}")
    }
}

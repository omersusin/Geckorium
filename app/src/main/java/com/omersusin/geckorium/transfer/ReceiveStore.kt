package com.omersusin.geckorium.transfer

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.link.DeviceLink
import com.omersusin.geckorium.core.link.Discovery
import com.omersusin.geckorium.core.link.LinkException
import com.omersusin.geckorium.core.link.LinkOffer
import com.omersusin.geckorium.core.link.Receiver
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelException
import com.omersusin.geckorium.core.parcel.SealedFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.Socket

enum class ReceiveStep { WAITING, OFFER, RECEIVING, HERE }

data class ReceiveState(
    val step: ReceiveStep = ReceiveStep.WAITING,
    /** Other devices find this phone in their list. When not, the address has to be typed. */
    val canBeFound: Boolean = true,
    val addresses: List<String> = emptyList(),
    val peer: String = "",
    val code: String = "",
    val offer: LinkOffer? = null,
    val bytes: Long = 0,
    /** What arrived. Only names of categories and counts, never the data. */
    val counts: Map<TransferCategory, Int> = emptyMap(),
    val source: BrowserRef? = null,
    /** What the user does not want from it. */
    val off: Set<TransferCategory> = emptySet(),
    /** The file that waits for its password. */
    val lockedFile: Uri? = null,
    val opening: Boolean = false,
    val fileProblem: ParcelException.Reason? = null,
    val problem: LinkProblem? = null
)

/**
 * Takes a parcel from another device or from a .geckorium file. The data waits
 * in memory until the user chooses a browser, then the normal engine writes it.
 */
class ReceiveStore(private val graph: AppGraph) {

    private val _state = MutableStateFlow(ReceiveState())
    val state: StateFlow<ReceiveState> = _state.asStateFlow()

    private var parcel: Parcel? = null
    private var receiver: Receiver? = null
    private var guest: Socket? = null
    private var answer: CompletableDeferred<Boolean>? = null
    private var forgetting: Job? = null
    private var multicast: WifiManager.MulticastLock? = null

    /** Answers other devices as long as the screen is open. */
    fun open() {
        if (receiver != null || parcel != null) return
        graph.scope.launch(Dispatchers.IO) {
            val listening = try {
                Receiver(graph.deviceName, SYSTEM)
            } catch (_: IOException) {
                _state.update { it.copy(canBeFound = false, problem = LinkProblem.LOST) }
                return@launch
            }
            val first = synchronized(this@ReceiveStore) { (receiver == null).also { if (it) receiver = listening } }
            if (!first) return@launch listening.close()
            holdMulticast(true)
            _state.update {
                it.copy(canBeFound = listening.canBeFound, addresses = Discovery.ownAddresses().map { ip -> "$ip:${listening.port}" })
            }
            while (receiver === listening) {
                val socket = try {
                    listening.accept()
                } catch (_: IOException) {
                    break
                }
                guest = socket
                talk(socket, listening)
                if (parcel != null) break
            }
            if (receiver === listening) stopListening()
        }
    }

    private fun talk(socket: Socket, listening: Receiver) {
        val diary = Diary(onLine = graph.transfers.log::put)
        val wait = CompletableDeferred<Boolean>().also { answer = it }
        try {
            val data = DeviceLink.receive(
                socket, graph.deviceName,
                onCode = { code, peer -> _state.update { it.copy(code = code, peer = peer, problem = null) } },
                accept = { offer ->
                    _state.update { it.copy(step = ReceiveStep.OFFER, offer = offer) }
                    runBlocking { wait.await() }
                }
            ) { got -> _state.update { it.copy(bytes = got) } }
            diary.add(DiaryCode.LINK, "received" to (data != null), "bytes" to _state.value.bytes)
            if (data == null) waitAgain(null) else arrived(data)
        } catch (e: IOException) {
            val problem = (e as? LinkException)?.toProblem() ?: LinkProblem.NOT_TRUSTED
            diary.add(DiaryCode.LINK, "received" to false, "reason" to problem)
            if (receiver === listening) waitAgain(problem)
        }
    }

    /** The person compared the codes and saw what is offered. */
    fun accept(yes: Boolean) {
        if (yes) _state.update { if (it.step == ReceiveStep.OFFER) it.copy(step = ReceiveStep.RECEIVING) else it }
        answer?.complete(yes)
    }

    private fun waitAgain(problem: LinkProblem?) = _state.update {
        ReceiveState(canBeFound = it.canBeFound, addresses = it.addresses, problem = problem)
    }

    // ---- A file -------------------------------------------------------------------

    fun choose(uri: Uri) = _state.update { it.copy(lockedFile = uri, fileProblem = null) }

    fun openFile(resolver: ContentResolver, password: String) {
        val uri = _state.value.lockedFile ?: return
        _state.update { it.copy(opening = true, fileProblem = null) }
        graph.scope.launch(Dispatchers.IO) {
            try {
                val data = resolver.openInputStream(uri)?.use { SealedFile.read(it, password.trim().toCharArray()) }
                    ?: throw IOException()
                arrived(data)
                stopListening()
            } catch (e: ParcelException) {
                // A wrong password can be typed again. Everything else needs another file.
                val again = e.reason == ParcelException.Reason.WRONG_PASSWORD
                _state.update { it.copy(opening = false, fileProblem = e.reason, lockedFile = uri.takeIf { again }) }
            } catch (_: IOException) {
                _state.update { it.copy(opening = false, problem = LinkProblem.FILE, lockedFile = null) }
            } catch (_: SecurityException) {
                _state.update { it.copy(opening = false, problem = LinkProblem.FILE, lockedFile = null) }
            }
        }
    }

    fun forgetFile() = _state.update { it.copy(lockedFile = null, fileProblem = null) }

    // ---- What arrived ----------------------------------------------------------------

    private fun arrived(data: Parcel) {
        parcel = data
        val from = data.source
        val source = BrowserRef(SOURCE, from.label, from.engine)
        _state.value = ReceiveState(ReceiveStep.HERE, counts = data.counts, source = source, peer = from.system)
        forgetting?.cancel()
        forgetting = graph.scope.launch {
            delay(KEEP_MILLIS)
            if (_state.value.step == ReceiveStep.HERE) close()
        }
    }

    fun switch(category: TransferCategory, on: Boolean) =
        _state.update { it.copy(off = if (on) it.off - category else it.off + category) }

    /** Names of the extensions, for the list with store links. */
    val extensions get() = parcel?.extensions.orEmpty()

    /** Hands the data to the engine. It stays here, so a failed transfer can be tried again. */
    fun take(categories: Set<TransferCategory>): Parcel? = parcel?.only(categories)

    /** The transfer is over, or the screen was closed. */
    fun close() {
        stopListening()
        answer?.complete(false)
        parcel = null
        forgetting?.cancel()
        _state.value = ReceiveState()
    }

    /** Nobody looks at the screen, so nobody could compare a code. */
    fun pause() {
        if (_state.value.step == ReceiveStep.WAITING) stopListening()
    }

    @Synchronized
    private fun stopListening() {
        val open = receiver
        val talking = guest
        receiver = null
        guest = null
        holdMulticast(false)
        graph.scope.launch(Dispatchers.IO) {
            open?.close()
            runCatching { talking?.close() }
        }
    }

    /** Without this lock many phones drop the packets that other devices search with. */
    private fun holdMulticast(on: Boolean) {
        runCatching {
            if (on) {
                val wifi = graph.app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                multicast = wifi?.createMulticastLock("Geckorium:receive")?.apply { acquire() }
            } else {
                multicast?.takeIf { it.isHeld }?.release()
                multicast = null
            }
        }
    }

    companion object {
        /** Stands where a package name would be when the source is another device. */
        const val SOURCE = "device.parcel"
        private const val SYSTEM = "Android"
        private const val KEEP_MILLIS = 30 * 60 * 1_000L
    }
}

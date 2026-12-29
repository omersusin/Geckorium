package com.omersusin.geckorium.core.link

import org.json.JSONException
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** A device that waits for data. */
data class LinkPeer(val name: String, val system: String, val address: InetAddress, val port: Int)

/**
 * Finds devices in the same network. Only a device whose person opened
 * "Receive" answers; nobody announces themselves otherwise.
 *
 * The sender asks by multicast and by broadcast, because many routers drop one
 * of them. The answer comes back directly. The name in it is not proof of
 * anything: the six digits of [DeviceLink] are.
 */
object Discovery {

    const val PORT = 47_771
    private const val GROUP = "239.255.77.71"
    private const val MAX_PACKET = 1_024

    /** Asks several times during [millis], because UDP packets get lost. */
    fun find(millis: Long, onFound: (LinkPeer) -> Unit = {}): List<LinkPeer> {
        val found = LinkedHashMap<String, LinkPeer>()
        DatagramSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.broadcast = true
            socket.bind(InetSocketAddress(0))
            val question = JSONObject().put("geckorium", 1).put("ask", "receivers").toString().toByteArray()
            val end = System.nanoTime() + millis * 1_000_000
            var nextQuestion = 0L
            val buffer = ByteArray(MAX_PACKET)
            while (true) {
                val now = System.nanoTime()
                if (now >= end) break
                if (nextQuestion == 0L || now >= nextQuestion) {
                    for (address in questionAddresses()) try {
                        socket.send(DatagramPacket(question, question.size, address, PORT))
                    } catch (_: IOException) {
                        // A network card without a route. The others still work.
                    }
                    nextQuestion = now + 700_000_000
                }
                socket.soTimeout = 200
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val peer = peer(packet) ?: continue
                if (found.put("${peer.address.hostAddress}:${peer.port}", peer) == null) onFound(peer)
            }
        }
        return found.values.toList()
    }

    private fun peer(packet: DatagramPacket): LinkPeer? = try {
        val j = JSONObject(String(packet.data, 0, packet.length, Charsets.UTF_8))
        val port = j.optInt("port")
        if (j.optInt("geckorium") != 1 || port !in 1..65535) null
        else LinkPeer(cleanName(j.optString("name")), j.optString("system").take(20), packet.address, port)
    } catch (_: JSONException) {
        null
    }

    internal fun cleanName(name: String) =
        name.filter { !it.isISOControl() && it.category != CharCategory.FORMAT }.trim().take(40).ifEmpty { "?" }

    private fun questionAddresses(): Set<InetAddress> {
        val all = LinkedHashSet<InetAddress>()
        all.add(InetAddress.getByName(GROUP))
        all.add(InetAddress.getByName("255.255.255.255"))
        for (card in networkCards()) card.interfaceAddresses.mapNotNullTo(all) { it.broadcast }
        return all
    }

    internal fun networkCards(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
    } catch (_: SocketException) {
        emptyList()
    }

    /** Addresses for typing in by hand when the search finds nothing. */
    fun ownAddresses(): List<String> = networkCards()
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }

    internal fun joinGroup(socket: MulticastSocket) {
        for (card in networkCards()) try {
            socket.joinGroup(InetSocketAddress(InetAddress.getByName(GROUP), PORT), card)
        } catch (_: IOException) {
            // Virtual cards often cannot do multicast.
        }
    }
}

/** Waits for a sender. [close] ends the waiting and the answers to the search. */
class Receiver(name: String, system: String) : Closeable {

    private val server = open()
    private val answers: MulticastSocket? = try {
        MulticastSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(Discovery.PORT))
            Discovery.joinGroup(this)
        }
    } catch (_: IOException) {
        null
    }

    val port: Int get() = server.localPort

    /** False when another program uses the port. Then the address has to be typed in. */
    val canBeFound: Boolean get() = answers != null

    init {
        val answer = JSONObject().put("geckorium", 1).put("name", Discovery.cleanName(name)).put("system", system)
            .put("port", port).toString().toByteArray()
        answers?.let { socket ->
            thread(isDaemon = true, name = "geckorium-answers") {
                val buffer = ByteArray(1_024)
                while (!socket.isClosed) try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val question = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    if ("\"geckorium\"" in question && "\"ask\"" in question) {
                        socket.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                    }
                } catch (_: IOException) {
                    // Closed, or one bad packet. The loop condition decides.
                }
            }
        }
    }

    /** Blocks until somebody connects. Throws SocketException after [close]. */
    fun accept(): Socket = server.accept()

    override fun close() {
        server.close()
        answers?.close()
    }

    private companion object {
        /** A fixed port is easier to allow in a firewall. Any other one works as well. */
        fun open(): ServerSocket = try {
            ServerSocket(Discovery.PORT + 1)
        } catch (_: IOException) {
            ServerSocket(0)
        }
    }
}

package com.omersusin.geckorium.core.link

import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

class DeviceLinkTest {

    private val pool = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())

    private fun connect(port: Int = server.localPort) = Socket(InetAddress.getLoopbackAddress(), port)
    private fun <T> later(work: () -> T): Future<T> = pool.submit(Callable(work))

    /** The reason, or null when all went well. */
    private fun ending(work: Future<*>): LinkException.Reason? = try {
        work.get(20, TimeUnit.SECONDS)
        null
    } catch (e: java.util.concurrent.ExecutionException) {
        (e.cause as? LinkException ?: throw e).reason
    }

    @Test
    fun `both see the same code and the parcel arrives`() {
        val codes = java.util.concurrent.ConcurrentHashMap<String, String>()
        val receiver = later<Parcel?> {
            DeviceLink.receive(server.accept(), "PC", { code, peer -> codes["pc"] = "$code $peer" }, { offer ->
                assertEquals(ParcelTest.sample().counts, offer.counts)
                assertEquals("Brave", offer.browser)
                true
            })
        }
        val sender = later { DeviceLink.send(connect(), "Phone", ParcelTest.sample(), { code, peer -> codes["phone"] = "$code $peer"; true }) }
        assertNull(ending(sender))
        assertEquals(ParcelTest.sample().cookies, receiver.get()!!.cookies)
        assertEquals(codes["pc"]!!.take(6), codes["phone"]!!.take(6))
        assertEquals("Phone", codes["pc"]!!.drop(7))
        assertEquals("PC", codes["phone"]!!.drop(7))
    }

    @Test
    fun `nothing is sent after a no on either side`() {
        val refusing = later<Parcel?> { DeviceLink.receive(server.accept(), "PC", { _, _ -> }, { false }) }
        assertEquals(LinkException.Reason.REFUSED, ending(later { DeviceLink.send(connect(), "Phone", ParcelTest.sample(), { _, _ -> true }) }))
        assertNull(refusing.get())

        val waiting = later<Parcel?> { DeviceLink.receive(server.accept(), "PC", { _, _ -> }, { throw AssertionError("no offer may arrive") }) }
        assertEquals(LinkException.Reason.REFUSED, ending(later { DeviceLink.send(connect(), "Phone", ParcelTest.sample(), { _, _ -> false }) }))
        assertEquals(LinkException.Reason.LOST, ending(waiting))
    }

    /** Somebody in between has to use other keys, and then the digits differ. */
    @Test
    fun `a man in the middle gives different codes`() {
        val middle = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        var pc = ""
        var phone = ""
        later<Any?> { DeviceLink.receive(server.accept(), "PC", { code, _ -> pc = code }, { false }) }
        later<Any?> { DeviceLink.receive(middle.accept(), "PC", { _, _ -> }, { false }) }
        val evil = later { DeviceLink.send(connect(), "Phone", ParcelTest.sample(), { _, _ -> true }) }
        later { DeviceLink.send(connect(middle.localPort), "Phone", ParcelTest.sample(), { code, _ -> phone = code; false }) }.let(::ending)
        ending(evil)
        assertEquals(6, pc.length)
        assertNotEquals(pc, phone)
    }

    @Test
    fun `other programs are refused`() {
        val receiver = later<Any?> { DeviceLink.receive(server.accept(), "PC", { _, _ -> }, { true }) }
        connect().use { it.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray()) }
        assertEquals(LinkException.Reason.NOT_TRUSTED, ending(receiver))
    }

    @Test
    fun `a key that is not on the curve is refused`() {
        val bad = LinkCrypto.encode(LinkCrypto.newKeys()).also { it[64]++ }
        try {
            LinkCrypto.agree(LinkCrypto.newKeys(), bad)
            throw AssertionError("accepted")
        } catch (_: java.security.GeneralSecurityException) {
        }
    }

    @Test
    fun `the search finds a receiver on this computer`() {
        Receiver("Test\u202E PC", "Linux").use { receiver ->
            org.junit.Assume.assumeTrue("port is in use", receiver.canBeFound)
            val found = Discovery.find(1_500)
            org.junit.Assume.assumeTrue("this computer has no network", found.isNotEmpty())
            assertTrue(found.any { it.name == "Test PC" && it.port == receiver.port })
            assertFalse(found.any { it.system != "Linux" && it.port == receiver.port })
        }
    }
}

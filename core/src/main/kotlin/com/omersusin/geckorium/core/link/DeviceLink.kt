package com.omersusin.geckorium.core.link

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelCodec
import com.omersusin.geckorium.core.parcel.ParcelException
import com.omersusin.geckorium.core.parcel.SealedStream
import org.json.JSONException
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class LinkException(val reason: Reason) : IOException(reason.name) {
    enum class Reason {
        /** The other side is not Geckorium, or something changed the messages. */
        NOT_TRUSTED,
        NEWER_VERSION,
        /** The other person said no, or the codes did not match. */
        REFUSED,
        TIMEOUT,
        LOST
    }
}

/** What the receiver sees before the data comes. */
class LinkOffer(val browser: String, val engine: EngineKind, val system: String, val counts: Map<TransferCategory, Int>)

/**
 * Sends a [Parcel] directly from one device to another in the same network.
 *
 * No server, no account. Both devices show the same six digits. When two people
 * see the same digits, nobody sits in between: the sender has to commit to its
 * key before it sees the other key, so an attacker gets one guess in a million.
 * All functions block. Call them on a background thread and close the socket to stop.
 */
object DeviceLink {

    private const val MAGIC = 0x47454B4F // "GEKO"
    private const val VERSION = 1
    private const val NONCE = 16
    private const val MAX_NAME = 200
    private const val MAX_FRAME = 64 * 1024
    private const val TALK_MILLIS = 20_000
    private const val PEOPLE_MILLIS = 180_000
    private val random = SecureRandom()

    private class Session(val code: String, val peer: String, val toReceiver: SecretKeySpec, val toSender: SecretKeySpec, val data: SecretKeySpec)

    /**
     * [confirm] shows the code and the name of the other device and waits until the
     * person has compared it. False ends the link before anything is sent.
     */
    fun send(
        socket: Socket,
        myName: String,
        parcel: Parcel,
        confirm: (code: String, peer: String) -> Boolean,
        onBytes: (Long) -> Unit = {}
    ) = guarded(socket) {
        val input = DataInputStream(socket.getInputStream())
        val out = DataOutputStream(socket.getOutputStream())
        val session = greetAsSender(input, out, myName)
        if (!confirm(session.code, session.peer)) throw LinkException(LinkException.Reason.REFUSED)
        frame(out, session.toReceiver, 0, offerJson(parcel))
        socket.soTimeout = PEOPLE_MILLIS
        if (open(input, session.toSender, 0) != "yes") throw LinkException(LinkException.Reason.REFUSED)
        SealedStream.Writer(Counting(out, onBytes), session.data, ByteArray(SealedStream.PREFIX), ByteArray(0))
            .use { ParcelCodec.write(parcel, it) }
        // The end of the stream tells the receiver which block is the last one.
        socket.shutdownOutput()
        if (open(input, session.toSender, 1) != "done") throw LinkException(LinkException.Reason.LOST)
    }

    /**
     * [onCode] shows the code as soon as it is known. [accept] waits for the
     * person, who sees the code and what is offered. Null when they said no.
     */
    fun receive(
        socket: Socket,
        myName: String,
        onCode: (code: String, peer: String) -> Unit,
        accept: (LinkOffer) -> Boolean,
        onBytes: (Long) -> Unit = {}
    ): Parcel? = guarded(socket) {
        val input = DataInputStream(socket.getInputStream())
        val out = DataOutputStream(socket.getOutputStream())
        val session = greetAsReceiver(input, out, myName)
        onCode(session.code, session.peer)
        socket.soTimeout = PEOPLE_MILLIS
        val offer = offer(open(input, session.toReceiver, 0))
        if (!accept(offer)) {
            frame(out, session.toSender, 0, "no")
            return@guarded null
        }
        frame(out, session.toSender, 0, "yes")
        socket.soTimeout = TALK_MILLIS
        val plain = SealedStream.Reader(CountingInput(input, onBytes), session.data, ByteArray(SealedStream.PREFIX), ByteArray(0))
        val parcel = ParcelCodec.read(plain)
        SealedStream.drain(plain)
        frame(out, session.toSender, 1, "done")
        parcel
    }

    // ---- Handshake -----------------------------------------------------------

    private fun greetAsSender(input: DataInputStream, out: DataOutputStream, myName: String): Session {
        val keys = LinkCrypto.newKeys()
        val mine = LinkCrypto.encode(keys)
        val myNonce = nonce()
        out.writeInt(MAGIC)
        out.writeByte(VERSION)
        out.write(LinkCrypto.sha256(mine, myNonce))
        name(out, myName)
        out.flush()

        checkStart(input)
        val theirs = bytes(input, LinkCrypto.POINT)
        val theirNonce = bytes(input, NONCE)
        val peer = name(input)
        out.write(mine)
        out.write(myNonce)
        out.flush()
        return session(LinkCrypto.agree(keys, theirs), mine, myNonce, myName, theirs, theirNonce, peer, peer)
    }

    private fun greetAsReceiver(input: DataInputStream, out: DataOutputStream, myName: String): Session {
        checkStart(input)
        val promise = bytes(input, 32)
        val peer = name(input)
        val keys = LinkCrypto.newKeys()
        val mine = LinkCrypto.encode(keys)
        val myNonce = nonce()
        out.writeInt(MAGIC)
        out.writeByte(VERSION)
        out.write(mine)
        out.write(myNonce)
        name(out, myName)
        out.flush()

        val theirs = bytes(input, LinkCrypto.POINT)
        val theirNonce = bytes(input, NONCE)
        if (!LinkCrypto.sha256(theirs, theirNonce).contentEquals(promise)) throw LinkException(LinkException.Reason.NOT_TRUSTED)
        return session(LinkCrypto.agree(keys, theirs), theirs, theirNonce, peer, mine, myNonce, myName, peer)
    }

    private fun session(
        secret: ByteArray, senderKey: ByteArray, senderNonce: ByteArray, senderName: String,
        receiverKey: ByteArray, receiverNonce: ByteArray, receiverName: String, peer: String
    ): Session {
        val transcript = LinkCrypto.sha256(
            byteArrayOf(VERSION.toByte()), senderKey, senderNonce, senderName.toByteArray(),
            receiverKey, receiverNonce, receiverName.toByteArray()
        )
        return Session(
            LinkCrypto.code(transcript), peer,
            LinkCrypto.key(secret, transcript, "offer"),
            LinkCrypto.key(secret, transcript, "answer"),
            LinkCrypto.key(secret, transcript, "data")
        )
    }

    private fun checkStart(input: DataInputStream) {
        if (input.readInt() != MAGIC) throw LinkException(LinkException.Reason.NOT_TRUSTED)
        if (input.readUnsignedByte() != VERSION) throw LinkException(LinkException.Reason.NEWER_VERSION)
    }

    private fun nonce() = ByteArray(NONCE).also(random::nextBytes)
    private fun bytes(input: DataInputStream, size: Int) = ByteArray(size).also(input::readFully)

    private fun name(out: DataOutputStream, name: String) {
        val bytes = name.toByteArray()
        require(bytes.size <= MAX_NAME) { "Name is too long" }
        out.writeByte(bytes.size)
        out.write(bytes)
    }

    private fun name(input: DataInputStream): String {
        val size = input.readUnsignedByte()
        if (size > MAX_NAME) throw LinkException(LinkException.Reason.NOT_TRUSTED)
        val text = String(bytes(input, size), Charsets.UTF_8)
        if (text.any { it.isISOControl() || it.category == CharCategory.FORMAT }) throw LinkException(LinkException.Reason.NOT_TRUSTED)
        return text
    }

    // ---- Short messages --------------------------------------------------------

    private fun frame(out: DataOutputStream, key: SecretKeySpec, number: Int, text: String) {
        val sealed = LinkCrypto.crypt(Cipher.ENCRYPT_MODE, key, number, text.toByteArray())
        out.writeInt(sealed.size)
        out.write(sealed)
        out.flush()
    }

    private fun open(input: DataInputStream, key: SecretKeySpec, number: Int): String {
        val size = input.readInt()
        if (size !in 16..MAX_FRAME) throw LinkException(LinkException.Reason.NOT_TRUSTED)
        return String(LinkCrypto.crypt(Cipher.DECRYPT_MODE, key, number, bytes(input, size)), Charsets.UTF_8)
    }

    

    private fun offerJson(parcel: Parcel) = JSONObject()
        .put("browser", parcel.source.label).put("engine", parcel.source.engine.name).put("system", parcel.source.system)
        .put("counts", JSONObject().also { all -> parcel.counts.forEach { (k, v) -> all.put(k.name, v) } }).toString()

    private fun offer(json: String): LinkOffer {
        val j = JSONObject(json)
        val counts = j.optJSONObject("counts") ?: JSONObject()
        return LinkOffer(
            j.optString("browser").filter { !it.isISOControl() }.take(80),
            EngineKind.values().firstOrNull { it.name == j.optString("engine") } ?: EngineKind.UNKNOWN,
            j.optString("system").take(20),
            TransferCategory.values().filter { counts.has(it.name) }.associateWith { counts.optInt(it.name) }
        )
    }

    // ---- Every way it can end -----------------------------------------------------

    private inline fun <T> guarded(socket: Socket, work: () -> T): T = socket.use {
        socket.tcpNoDelay = true
        socket.soTimeout = TALK_MILLIS
        try {
            work()
        } catch (e: LinkException) {
            throw e
        } catch (e: ParcelException) {
            throw e
        } catch (_: SocketTimeoutException) {
            throw LinkException(LinkException.Reason.TIMEOUT)
        } catch (_: GeneralSecurityException) {
            throw LinkException(LinkException.Reason.NOT_TRUSTED)
        } catch (_: JSONException) {
            throw LinkException(LinkException.Reason.NOT_TRUSTED)
        } catch (_: IOException) {
            throw LinkException(LinkException.Reason.LOST)
        }
    }

    private class Counting(out: OutputStream, private val onBytes: (Long) -> Unit) : FilterOutputStream(out) {
        private var total = 0L
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            total += len
            onBytes(total)
        }
    }

    private class CountingInput(input: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        private var total = 0L
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also {
            if (it > 0) {
                total += it
                onBytes(total)
            }
        }
    }
}

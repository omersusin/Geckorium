package com.omersusin.geckorium.core.parcel

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * An encrypted parcel file (".geckorium"). There is no version without
 * encryption, because the file can hold passwords and sign-ins.
 *
 *   9 bytes  "GECKORIUM"
 *   1 byte   version, 1
 *   4 bytes  rounds of PBKDF2-HMAC-SHA256
 *   16 bytes salt
 *   7 bytes  random start of every nonce
 *   then blocks of 65536 bytes, each sealed with AES-256-GCM
 *
 * The nonce of a block is the random start, the number of the block (4 bytes)
 * and 1 for the last block or 0. So nobody can cut, repeat or reorder blocks
 * without being noticed. The header is authenticated with every block.
 */
object SealedFile {

    const val EXTENSION = "geckorium"
    const val MIN_PASSWORD = 8

    private val MAGIC = "GECKORIUM".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    private const val ROUNDS = 600_000
    private const val MAX_ROUNDS = 10_000_000
    private const val SALT = 16
    private const val HEADER = 9 + 1 + 4 + SALT + SealedStream.PREFIX

    fun write(parcel: Parcel, password: CharArray, out: OutputStream, rounds: Int = ROUNDS) {
        require(password.size >= MIN_PASSWORD) { "The password is too short" }
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val prefix = ByteArray(SealedStream.PREFIX).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION.toByte()).putInt(rounds).put(salt).put(prefix).array()
        out.write(header)
        SealedStream.Writer(out, key(password, salt, rounds), prefix, header).use { ParcelCodec.write(parcel, it) }
    }

    fun read(input: InputStream, password: CharArray): Parcel {
        val header = ByteArray(HEADER)
        try {
            DataInputStream(input).readFully(header)
        } catch (_: EOFException) {
            throw ParcelException(ParcelException.Reason.NOT_A_PARCEL)
        }
        val fields = ByteBuffer.wrap(header)
        val magic = ByteArray(MAGIC.size).also(fields::get)
        if (!magic.contentEquals(MAGIC)) throw ParcelException(ParcelException.Reason.NOT_A_PARCEL)
        if (fields.get().toInt() != VERSION) throw ParcelException(ParcelException.Reason.NEWER_VERSION)
        val rounds = fields.getInt()
        if (rounds !in 1..MAX_ROUNDS) throw ParcelException(ParcelException.Reason.DAMAGED)
        val salt = ByteArray(SALT).also(fields::get)
        val prefix = ByteArray(SealedStream.PREFIX).also(fields::get)
        val plain = SealedStream.Reader(input, key(password, salt, rounds), prefix, header)
        // The ZIP reader stops before the end. Only the last block proves that nothing was cut off.
        return ParcelCodec.read(plain).also { SealedStream.drain(plain) }
    }

    /** A password that is easy to type: 4 groups of 5 characters, 100 bits. No 0/O and 1/I/L. */
    fun newPassword(): String {
        val random = SecureRandom()
        return List(4) { String(CharArray(5) { LETTERS[random.nextInt(LETTERS.length)] }) }.joinToString("-")
    }

    private const val LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

/** Blocks of AES-GCM. The file and the link between two devices use the same ones. */
object SealedStream {

    const val PREFIX = 7
    private const val BLOCK = 65_536
    private const val TAG = 16

    private fun cipher(mode: Int, key: SecretKeySpec, prefix: ByteArray, number: Int, last: Boolean, header: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            val nonce = ByteBuffer.allocate(12).put(prefix).putInt(number).put(if (last) 1 else 0).array()
            init(mode, key, GCMParameterSpec(TAG * 8, nonce))
            updateAAD(header)
        }

    /** [close] writes the last block. It does not close [out]. */
    class Writer(
        private val out: OutputStream,
        private val key: SecretKeySpec,
        private val prefix: ByteArray,
        private val header: ByteArray
    ) : OutputStream() {
        private val block = ByteArrayOutputStream(BLOCK)
        private var number = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var at = off
            while (at < off + len) {
                // Only when more follows is it certain that this block is not the last one.
                if (block.size() == BLOCK) seal(false)
                val size = minOf(BLOCK - block.size(), off + len - at)
                block.write(b, at, size)
                at += size
            }
        }

        private fun seal(last: Boolean) {
            check(number >= 0) { "Too much data" }
            out.write(cipher(Cipher.ENCRYPT_MODE, key, prefix, number++, last, header).doFinal(block.toByteArray()))
            block.reset()
        }

        override fun flush() = Unit

        override fun close() {
            if (closed) return
            closed = true
            seal(true)
            out.flush()
        }
    }

    class Reader(
        private val input: InputStream,
        private val key: SecretKeySpec,
        private val prefix: ByteArray,
        private val header: ByteArray
    ) : InputStream() {
        private var next: ByteArray? = fill()
        private var plain = ByteArray(0)
        private var at = 0
        private var number = 0

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (at == plain.size) if (!openNext()) return -1
            val size = minOf(len, plain.size - at)
            System.arraycopy(plain, at, b, off, size)
            at += size
            return size
        }

        private fun openNext(): Boolean {
            val sealed = next ?: return false
            next = if (sealed.size == BLOCK + TAG) fill() else null
            try {
                plain = cipher(Cipher.DECRYPT_MODE, key, prefix, number, next == null, header).doFinal(sealed)
            } catch (_: GeneralSecurityException) {
                // The first block says whether the key is right at all.
                throw ParcelException(if (number == 0) ParcelException.Reason.WRONG_PASSWORD else ParcelException.Reason.DAMAGED)
            }
            number++
            at = 0
            return true
        }

        private fun fill(): ByteArray? {
            val data = ByteArray(BLOCK + TAG)
            var size = 0
            while (size < data.size) {
                val n = input.read(data, size, data.size - size)
                if (n < 0) break
                size += n
            }
            return if (size == 0) null else data.copyOf(size)
        }
    }

    /** For callers that have to be sure that nothing is missing at the end. */
    fun drain(input: InputStream) {
        val rest = ByteArray(8192)
        while (input.read(rest) >= 0) Unit
    }
}

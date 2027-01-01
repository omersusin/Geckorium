package com.omersusin.geckorium.core.link

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Keys and the six digits for a link. docs/link-protocol.md explains why each step is there. */
internal object LinkCrypto {

    const val POINT = 65

    private val curve: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").run {
            init(ECGenParameterSpec("secp256r1"))
            getParameterSpec(ECParameterSpec::class.java)
        }
    }

    fun newKeys(): KeyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        generateKeyPair()
    }

    /** 0x04, x, y */
    fun encode(keys: KeyPair): ByteArray {
        val point = (keys.public as ECPublicKey).w
        return byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY)
    }

    fun agree(keys: KeyPair, otherPoint: ByteArray): ByteArray {
        val other = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(decode(otherPoint), curve))
        return KeyAgreement.getInstance("ECDH").run {
            init(keys.private)
            doPhase(other, true)
            generateSecret()
        }
    }

    /** A point that is not on the curve can reveal the private key, so it is refused. */
    private fun decode(bytes: ByteArray): ECPoint {
        if (bytes.size != POINT || bytes[0].toInt() != 4) throw GeneralSecurityException("Bad point")
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        val p = (curve.curve.field as ECFieldFp).p
        val right = x.pow(3).add(curve.curve.a.multiply(x)).add(curve.curve.b).mod(p)
        if (x >= p || y >= p || y.multiply(y).mod(p) != right) throw GeneralSecurityException("Bad point")
        return ECPoint(x, y)
    }

    private fun fixed(number: BigInteger): ByteArray {
        val bytes = number.toByteArray()
        return ByteArray(32).also { out ->
            val size = minOf(32, bytes.size)
            System.arraycopy(bytes, bytes.size - size, out, 32 - size, size)
        }
    }

    fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        // The length in front keeps ("ab", "c") different from ("a", "bc").
        for (part in parts) {
            update(ByteBuffer.allocate(4).putInt(part.size).array())
            update(part)
        }
        digest()
    }

    /** Six digits that both people compare. */
    fun code(transcript: ByteArray): String {
        val number = ByteBuffer.wrap(sha256("geckorium-code".toByteArray(), transcript)).getLong() ushr 1
        return (number % 1_000_000).toString().padStart(6, '0')
    }

    /** HKDF-SHA256 with one block of output. */
    fun key(secret: ByteArray, transcript: ByteArray, purpose: String): SecretKeySpec {
        fun mac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }
        return SecretKeySpec(mac(mac(transcript, secret), purpose.toByteArray() + 1), "AES")
    }

    /** Each key seals exactly one message or one numbered row of them, so a counter is a safe nonce. */
    fun crypt(mode: Int, key: SecretKeySpec, number: Int, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(number).array()))
            doFinal(data)
        }
}

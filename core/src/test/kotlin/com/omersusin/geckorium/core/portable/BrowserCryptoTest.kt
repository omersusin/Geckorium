package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class BrowserCryptoTest {

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** Made with: openssl enc -aes-128-cbc -K <key> -iv 2020…20 */
    @Test
    fun chromiumValueMatchesOpenSsl() {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec("peanuts".toCharArray(), "saltysalt".toByteArray(), 1, 128)).encoded
        assertEquals("fd621fe5a2b402539dfa147ca9272778", hex(key))
        assertEquals(OPENSSL_SECRET, hex(ChromiumCrypto.encrypt("secret".toByteArray())))
        assertEquals("secret", String(ChromiumCrypto.decrypt(hex(OPENSSL_SECRET))!!))
    }

    @Test
    fun chromiumLeavesOldPlainValuesAndRefusesUnknownSchemes() {
        assertEquals("plain", String(ChromiumCrypto.decrypt("plain".toByteArray())!!))
        assertArrayEquals(ByteArray(0), ChromiumCrypto.decrypt(ByteArray(0)))
        assertNull(ChromiumCrypto.decrypt(null))
        assertNull("v11 needs a key of the desktop", ChromiumCrypto.decrypt("v11abcdefghijklmnop".toByteArray()))
        assertNull("damaged", ChromiumCrypto.decrypt("v10abc".toByteArray()))
    }

    @Test
    fun cookieSchema24BindsTheValueToItsHost() {
        val sealed = ChromiumCrypto.encryptCookie("çerez=1", ".example.com", 24)
        assertEquals("çerez=1", ChromiumCrypto.decryptCookie(sealed, ".example.com", 24))
        assertNull(ChromiumCrypto.decryptCookie(sealed, "example.com", 24))
        val old = ChromiumCrypto.encryptCookie("a", "example.com", 23)
        assertEquals("a", ChromiumCrypto.decryptCookie(old, "other.example", 23))
        val empty = ChromiumCrypto.encryptCookie("", "example.com", 24)
        assertTrue(empty.isNotEmpty())
        assertEquals("", ChromiumCrypto.decryptCookie(empty, "example.com", 24))
    }

    @Test
    fun fenixValueOpensOnlyWithItsOwnKey() {
        val key = FenixCrypto.newKey()
        val sealed = FenixCrypto.encrypt(key, "{\"u\":\"ada\",\"p\":\"ş1\"}")
        assertEquals(5, sealed.split('.').size)
        assertTrue(sealed.startsWith("eyJhbGciOiJkaXIiLCJlbmMiOiJBMjU2R0NNIn0.."))
        assertEquals("{\"u\":\"ada\",\"p\":\"ş1\"}", FenixCrypto.decrypt(key, sealed))
        assertNull(FenixCrypto.decrypt(FenixCrypto.newKey(), sealed))
        assertNull(FenixCrypto.decrypt(key, sealed.dropLast(4) + "AAAA"))
        assertNull(FenixCrypto.decrypt(key, null))
        assertNull(FenixCrypto.decrypt(key, "not.a.jwe"))
        assertNotEquals("every value needs its own nonce", sealed, FenixCrypto.encrypt(key, "{\"u\":\"ada\",\"p\":\"ş1\"}"))
    }

    /** Made with Node's crypto module, the same way application-services does it. */
    @Test
    fun fenixReadsAForeignJwe() {
        val key = FenixCrypto.fromJwk(NODE_JWK)!!
        assertEquals("{\"u\":\"lab\",\"p\":\"pw\"}", FenixCrypto.decrypt(key, NODE_JWE))
        assertEquals(NODE_JWK, FenixCrypto.toJwk(key))
    }

    @Test
    fun fenixKeyDocumentIsChecked() {
        assertNull(FenixCrypto.fromJwk(null))
        assertNull(FenixCrypto.fromJwk("{}"))
        assertNull(FenixCrypto.fromJwk("{\"kty\":\"oct\",\"k\":\"c2hvcnQ\"}"))
        assertNull(FenixCrypto.fromJwk("sealed text"))
    }

    @Test
    fun preferencesKeepEverythingElse() {
        val xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" +
            "    <string name=\"other\">a &amp; b</string>\n    <int name=\"n\" value=\"3\" />\n</map>\n"
        val value = "{\"kty\":\"oct\",\"k\":\"a_b-c$1\"}"
        val once = PrefsXml.put(xml, "loginsKey", value)
        assertEquals(value, PrefsXml.get(once, "loginsKey"))
        assertEquals("a & b", PrefsXml.get(once, "other"))
        assertTrue(once.contains("<int name=\"n\" value=\"3\" />"))
        val twice = PrefsXml.put(once, "loginsKey", "x<y>\n")
        assertEquals("x<y>\n", PrefsXml.get(twice, "loginsKey"))
        assertEquals(1, Regex("loginsKey").findAll(twice).count())
        assertEquals("v", PrefsXml.get(PrefsXml.put("<map />", "k", "v"), "k"))
        assertEquals("v", PrefsXml.get(PrefsXml.put(null, "k", "v"), "k"))
        assertNull(PrefsXml.get(null, "k"))
        assertEquals("", PrefsXml.get("<map><string name=\"k\" /></map>", "k"))
    }

    private companion object {
        const val OPENSSL_SECRET = "7631305c865d54c5041625114957bacfe96faf"
        const val NODE_JWK = "{\"kty\":\"oct\",\"k\":\"ih9AQ8GgIekU199rOcs4MIXtBHSh9gKDij1CyYNMb_s\"}"
        const val NODE_JWE = "eyJhbGciOiJkaXIiLCJlbmMiOiJBMjU2R0NNIn0..CrMGgjA1Zhu426Ic.V5SOssS4zTat8PH1_pyK6z_mYYE.WvgVET02IW7xPxxE6s4ayg"
    }
}

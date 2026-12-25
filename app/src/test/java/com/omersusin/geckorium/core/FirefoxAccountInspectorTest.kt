package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.portable.PrefsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirefoxAccountInspectorTest {

    private fun file(value: String) = PrefsXml.put(null, FirefoxAccountFiles.KEY, value)

    @Test
    fun aPlainStateShowsWhoIsSignedIn() {
        val state = file("""{"schema_version":"V2","last_seen_profile":{"response":{"email":"ada@example.org"}}}""")
        assertEquals(
            FirefoxAccountState(found = true, email = "ada@example.org"),
            FirefoxAccountInspector.read(mapOf(FirefoxAccountFiles.STATE to state))
        )
    }

    @Test
    fun aLockedStateIsFoundWithoutAName() {
        val found = FirefoxAccountInspector.read(mapOf("fxaStateAC_kp_post_m.xml" to file("c2VhbGVk")))
        assertTrue(found.found)
        assertNull(found.email)
    }

    @Test
    fun signedOutMeansNoAccount() {
        assertFalse(FirefoxAccountInspector.read(emptyMap()).found)
        assertFalse(FirefoxAccountInspector.read(mapOf(FirefoxAccountFiles.STATE to file(""))).found)
        assertFalse(FirefoxAccountInspector.read(mapOf(FirefoxAccountFiles.STATE to null)).found)
    }

    @Test
    fun aStateOfAnUnknownShapeIsStillAnAccount() {
        assertEquals(
            FirefoxAccountState(found = true),
            FirefoxAccountInspector.read(mapOf(FirefoxAccountFiles.STATE to file("not json")))
        )
    }
}

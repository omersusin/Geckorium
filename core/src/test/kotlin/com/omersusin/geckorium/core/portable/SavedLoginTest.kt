package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedLoginTest {

    private fun login(user: String, password: String, changed: Long = 0, origin: String = "https://a.example") =
        SavedLogin(origin, user, password, changedMillis = changed)

    private fun stored(row: Int, login: SavedLogin) =
        StoredLogin(row, login.key, login.password, login.changedMillis)

    @Test
    fun mergeNeverLosesATargetPassword() {
        val plan = LoginMerge.plan(
            source = listOf(login("new", "1"), login("same", "2"), login("older", "3", 10), login("newer", "4", 90)),
            target = listOf(
                stored(1, login("same", "2", 5)),
                stored(2, login("older", "x", 50)),
                stored(3, login("newer", "y", 50))
            )
        )
        assertEquals(listOf("new"), plan.add.map { it.username })
        assertEquals(listOf(3), plan.change.map { it.first.row })
        assertEquals("4", plan.change.single().second.password)
        assertEquals(1, plan.same)
        assertEquals(1, plan.keptNewer)
    }

    @Test
    fun duplicatesInTheSourceBecomeOne() {
        val plan = LoginMerge.plan<Int>(listOf(login("u", "old", 1), login("u", "new", 2)), emptyList())
        assertEquals("new", plan.add.single().password)
    }

    @Test
    fun anUnreadableTargetRowIsReplacedOnlyByANewerOne() {
        val row = StoredLogin(1, login("u", "").key, null, 10)
        assertEquals(1, LoginMerge.plan(listOf(login("u", "p", 20)), listOf(row)).change.size)
        assertEquals(1, LoginMerge.plan(listOf(login("u", "p", 5)), listOf(row)).keptNewer)
    }

    @Test
    fun secretsNeverReachText() {
        val login = login("ada", "hunter2")
        assertFalse(login.toString().contains("hunter2") || login.toString().contains("ada"))
        assertFalse(login.key.toString().contains("ada"))
    }

    @Test
    fun originsAreNormalized() {
        assertEquals("https://example.com", webOrigin("https://Example.com:443/login?a=b"))
        assertEquals("http://example.com:8080", webOrigin("http://user:pw@example.com:8080/"))
        assertEquals("http://127.0.0.1:8770", webOrigin("http://127.0.0.1:8770/login"))
        assertEquals("https://xn--mnchen-3ya.de", webOrigin("https://münchen.de"))
        assertEquals("http://[::1]:80".removeSuffix(":80"), webOrigin("http://[::1]:80/"))
        assertNull(webOrigin("android://hash@com.app/"))
        assertNull(webOrigin("chrome://settings"))
        assertNull(webOrigin("  "))
        assertNull(webOrigin(null))
    }

    @Test
    fun fenixAcceptsOnlyWhatFirefoxAccepts() {
        assertNull(FenixLoginStore.fit(login("u", "")))
        assertNull(FenixLoginStore.fit(login("u", "p", origin = "android://x@com.app")))
        assertNull(FenixLoginStore.fit(login("u", "p\u0000")))
        val form = FenixLoginStore.fit(
            login("u", "p").copy(formAction = "https://a.example/submit?x", usernameField = ".", passwordField = "pw\n")
        )!!
        assertEquals("https://a.example", form.formAction)
        assertEquals("", form.usernameField)
        assertEquals("pw", form.passwordField)
        val basic = FenixLoginStore.fit(login("u", "p").copy(httpRealm = "Office", usernameField = "x"))!!
        assertNull(basic.formAction)
        assertEquals("", basic.usernameField)
        assertNotNull(FenixLoginStore.fit(login("u", "p").copy(httpRealm = "", formAction = null))!!.formAction)
    }

    @Test
    fun chromiumTimeRoundTrips() {
        assertEquals(1_798_000_000_000L, ChromiumTime.toMillis(ChromiumTime.fromMillis(1_798_000_000_000L)))
        assertEquals(0L, ChromiumTime.toMillis(0))
        assertEquals(0L, ChromiumTime.fromMillis(0))
    }

    @Test
    fun csvRoundTripsHardValues() {
        val hard = login("a,\"b\"", " p\r\nw,\"x\" ").copy(pageUrl = "https://a.example/login")
        val back = PasswordCsv.read(PasswordCsv.write(listOf(hard)))
        assertEquals(0, back.unreadable)
        assertEquals("a,\"b\"", back.logins.single().username)
        assertEquals(" p\r\nw,\"x\" ", back.logins.single().password)
        assertEquals("https://a.example", back.logins.single().origin)
    }

    @Test
    fun csvReadsOtherExports() {
        val firefox = "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\",\"timeCreated\",\"timeLastUsed\",\"timePasswordChanged\"\n" +
            "\"https://a.example\",\"u\",\"p\",,\"https://a.example\",\"{g}\",\"5\",\"6\",\"7\"\n" +
            "\"https://b.example\",\"u\",\"p\",\"Office\",,\"{g}\",\"5\",\"6\",\"7\"\n"
        val read = PasswordCsv.read(firefox)
        assertEquals(2, read.logins.size)
        assertEquals(7L, read.logins[0].changedMillis)
        assertEquals("Office", read.logins[1].httpRealm)
        val bitwarden = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            ",,login,Shop,,,0,shop.example,me,pw,\n,,note,Memo,text,,0,,,,\n"
        val other = PasswordCsv.read(bitwarden)
        assertEquals("https://shop.example", other.logins.single().origin)
        assertEquals(1, other.unreadable)
        assertTrue(PasswordCsv.read("").logins.isEmpty())
        assertTrue(PasswordCsv.read("a,b\n1,2").logins.isEmpty())
    }
}

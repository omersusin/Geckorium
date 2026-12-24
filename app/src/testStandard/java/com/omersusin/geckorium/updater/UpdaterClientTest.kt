package com.omersusin.geckorium.updater

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterClientTest {

    private class FakeTransport : HttpTransport {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        var reply: HttpReply? = null
        var failure: Exception? = null
        override fun get(url: String, headers: Map<String, String>): HttpReply {
            calls += url to headers
            failure?.let { throw it }
            return reply ?: error("no reply configured")
        }
    }

    private class MemoryCache : UpdaterCacheStore {
        val values = mutableMapOf<UpdateChannel, CachedHttpResponse>()
        override fun read(channel: UpdateChannel): CachedHttpResponse? = values[channel]
        override fun write(channel: UpdateChannel, value: CachedHttpResponse) {
            values[channel] = value
        }
        override fun clear(channel: UpdateChannel) {
            values.remove(channel)
        }
    }

    private fun releaseJson(versionCode: Int, prerelease: Boolean = false, tag: String = "stable-$versionCode"): String {
        fun asset(name: String, digestChar: String): JSONObject = JSONObject()
            .put("name", name)
            .put("size", 1024L)
            .put("digest", "sha256:" + digestChar.repeat(64))
            .put(
                "browser_download_url",
                "https://github.com/omersusin/Geckorium/releases/download/$tag/$name"
            )
        return JSONObject()
            .put("tag_name", tag)
            .put("name", "Geckorium 3.0.0 (build $versionCode)")
            .put("body", "Notes")
            .put("prerelease", prerelease)
            .put("draft", false)
            .put("html_url", "https://github.com/omersusin/Geckorium/releases/tag/$tag")
            .put(
                "assets",
                JSONArray(
                    listOf(
                        asset("Geckorium-v$versionCode-universal.apk", "a"),
                        asset("SHA256SUMS.txt", "b")
                    )
                )
            )
            .toString()
    }

    @Test
    fun manualCheckCachesEtagAndRevalidatesWith304() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        var now = 5_000_000L
        val client = UpdaterClient(transport, cache) { now }
        transport.reply = HttpReply(200, mapOf("ETag" to "\"abc\""), releaseJson(26000042))

        val first = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(first is CheckOutcome.UpdateAvailable)
        assertEquals(UpdaterConstants.STABLE_API_URL, transport.calls.single().first)
        assertEquals("application/vnd.github+json", transport.calls.single().second["Accept"])
        assertEquals("\"abc\"", cache.values[UpdateChannel.STABLE]?.etag)

        now += 10_000L
        transport.reply = HttpReply(304, mapOf("ETag" to "\"abc\""), "")
        val second = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(second is CheckOutcome.UpdateAvailable)
        assertEquals("\"abc\"", transport.calls.last().second["If-None-Match"])
        assertEquals(now, cache.values[UpdateChannel.STABLE]?.fetchedAtMillis)
        assertEquals(26000042, (second as CheckOutcome.UpdateAvailable).release.versionCode)
    }

    @Test
    fun backgroundCheckUsesFreshCacheWithoutNetworkAndRefetchesWhenStale() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        var now = 1_000_000L
        val client = UpdaterClient(transport, cache) { now }
        transport.reply = HttpReply(200, mapOf("etag" to "v1"), releaseJson(26000042))

        client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"), CheckMode.MANUAL)
        assertEquals(1, transport.calls.size)

        // Fresh cached body is used by background mode without a request.
        val cached = client.check(
            UpdateChannel.STABLE,
            26,
            listOf("arm64-v8a"),
            CheckMode.BACKGROUND
        )
        assertTrue(cached is CheckOutcome.UpdateAvailable)
        assertEquals(1, transport.calls.size)

        // After TTL the background check revalidates conditionally.
        now += UpdaterConstants.CACHE_TTL_MS + 1
        transport.reply = HttpReply(304, emptyMap(), "")
        val afterTtl = client.check(
            UpdateChannel.STABLE,
            26,
            listOf("arm64-v8a"),
            CheckMode.BACKGROUND
        )
        assertTrue(afterTtl is CheckOutcome.UpdateAvailable)
        assertEquals(2, transport.calls.size)
        assertEquals("v1", transport.calls.last().second["If-None-Match"])
    }

    @Test
    fun reportsRateLimitFrom403And429WithRetryHeaders() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val now = 2_000_000L
        val client = UpdaterClient(transport, cache) { now }
        transport.reply = HttpReply(403, mapOf("Retry-After" to "90"), "")
        val forbidden = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(forbidden is CheckOutcome.RateLimited)
        assertEquals(now + 90_000L, (forbidden as CheckOutcome.RateLimited).retryAtMillis)

        transport.reply = HttpReply(429, mapOf("X-RateLimit-Reset" to "2100000"), "")
        val limited = client.check(UpdateChannel.NIGHTLY, 26, listOf("arm64-v8a"))
        assertTrue(limited is CheckOutcome.RateLimited)
        assertEquals(2_100_000_000L, (limited as CheckOutcome.RateLimited).retryAtMillis)
        assertEquals(UpdaterConstants.NIGHTLY_API_URL, transport.calls.last().first)
    }

    @Test
    fun mapsNoReleaseOfflineHttpAndInvalidJsonHonestly() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val client = UpdaterClient(transport, cache) { 1000L }

        transport.reply = HttpReply(404, emptyMap(), "")
        assertTrue(
            client.check(UpdateChannel.NIGHTLY, 26, listOf("arm64-v8a"))
                is CheckOutcome.NoRelease
        )
        transport.failure = java.io.IOException("network down")
        assertTrue(
            client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a")) is CheckOutcome.Offline
        )
        transport.failure = null
        transport.reply = HttpReply(500, emptyMap(), "")
        val http = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(http is CheckOutcome.HttpError)
        assertEquals(500, (http as CheckOutcome.HttpError).code)

        transport.reply = HttpReply(200, emptyMap(), "{broken")
        val invalid = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(invalid is CheckOutcome.InvalidRelease)
    }

    @Test
    fun equalAndOlderReleaseVersionsAreUpToDateWithDowngradeCue() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val client = UpdaterClient(transport, cache) { 1000L }
        transport.reply = HttpReply(200, emptyMap(), releaseJson(26000042))

        val equal = client.check(UpdateChannel.STABLE, 26000042, listOf("arm64-v8a"))
        assertTrue(equal is CheckOutcome.UpToDate)
        assertTrue(!(equal as CheckOutcome.UpToDate).installedIsNewer)

        val newerInstalled = client.check(UpdateChannel.STABLE, 26000099, listOf("arm64-v8a"))
        assertTrue(newerInstalled is CheckOutcome.UpToDate)
        val upToDate = newerInstalled as CheckOutcome.UpToDate
        assertTrue(upToDate.installedIsNewer)
        assertEquals(26000042, upToDate.latestVersionCode)

        transport.reply = HttpReply(200, emptyMap(), releaseJson(26000043, true, "nightly"))
        val noCompatible = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(noCompatible is CheckOutcome.NoCompatibleRelease)
    }

    @Test
    fun cachedBodyIsKeptWhenTransportFailsLater() {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val client = UpdaterClient(transport, cache) { 1000L }
        transport.reply = HttpReply(200, mapOf("etag" to "x"), releaseJson(26000042))
        client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertNotNull(cache.values[UpdateChannel.STABLE])
        transport.failure = java.io.IOException("offline")
        val offline = client.check(UpdateChannel.STABLE, 26, listOf("arm64-v8a"))
        assertTrue(offline is CheckOutcome.Offline)
        assertNotNull(cache.values[UpdateChannel.STABLE]?.body)
        assertNull(cache.values[UpdateChannel.NIGHTLY])
    }
}

package com.omersusin.geckorium.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdaterTransportTest {

    private val assetUrl =
        "https://github.com/omersusin/Geckorium/releases/download/nightly/SHA256SUMS.txt"

    @Test
    fun follows302FromGithubToReleaseAssetsOverHttps() {
        val calls = mutableListOf<String>()
        val fetcher = RedirectingHttpFetcher { url, _ ->
            calls += url
            if (url == assetUrl) {
                HttpReply(
                    302,
                    mapOf("Location" to "https://release-assets.githubusercontent.com/github-production-release-asset/1"),
                    ""
                )
            } else {
                HttpReply(200, emptyMap(), "checksum-body")
            }
        }
        val reply = fetcher.get(assetUrl, mapOf("Accept" to "text/plain"))
        assertEquals(200, reply.code)
        assertEquals("checksum-body", reply.body)
        assertEquals(2, calls.size)
        assertEquals(assetUrl, calls.first())
        assertTrue(calls.last().startsWith("https://release-assets.githubusercontent.com/"))
    }

    @Test
    fun accepts200WithoutRedirect() {
        val fetcher = RedirectingHttpFetcher { _, _ -> HttpReply(200, emptyMap(), "ok") }
        val reply = fetcher.get(assetUrl, emptyMap())
        assertEquals(200, reply.code)
        assertEquals("ok", reply.body)
    }

    @Test
    fun rejectsHttpsToHttpDowngradeAndUntrustedHost() {
        val downgrade = RedirectingHttpFetcher { _, _ ->
            HttpReply(302, mapOf("Location" to "http://github.com/omersusin/Geckorium"), "")
        }
        assertFails("untrusted-url") { downgrade.get(assetUrl, emptyMap()) }

        val untrusted = RedirectingHttpFetcher { _, _ ->
            HttpReply(302, mapOf("Location" to "https://evil.example/file"), "")
        }
        assertFails("untrusted-host") { untrusted.get(assetUrl, emptyMap()) }

        val lookalike = RedirectingHttpFetcher { _, _ ->
            HttpReply(302, mapOf("Location" to "https://github.com.evil.example/file"), "")
        }
        assertFails("untrusted-host") { lookalike.get(assetUrl, emptyMap()) }
    }

    @Test
    fun rejectsRedirectLoopAfterFiveHopsAndMissingLocation() {
        var hops = 0
        val loop = RedirectingHttpFetcher { _, _ ->
            hops += 1
            HttpReply(302, mapOf("Location" to assetUrl), "")
        }
        assertFails("too-many-redirects") { loop.get(assetUrl, emptyMap()) }
        assertEquals(6, hops)

        val missing = RedirectingHttpFetcher { _, _ -> HttpReply(302, emptyMap(), "") }
        assertFails("missing-redirect") { missing.get(assetUrl, emptyMap()) }
    }

    @Test
    fun resolvesRelativeRedirectWithinAllowedHost() {
        val next = UpdaterUrlPolicy.resolveRedirect(
            assetUrl,
            "/omersusin/Geckorium/releases/download/nightly/other.txt",
            0
        )
        assertTrue(next.startsWith("https://github.com/omersusin/Geckorium/"))
    }

    @Test
    fun passesThroughRateLimitAndServerErrorsAndKeepsStatusCodes() {
        val forbidden = RedirectingHttpFetcher { _, _ ->
            HttpReply(403, mapOf("Retry-After" to "30"), "")
        }
        assertEquals(403, forbidden.get(assetUrl, emptyMap()).code)

        val limited = RedirectingHttpFetcher { _, _ ->
            HttpReply(429, mapOf("Retry-After" to "30"), "")
        }
        assertEquals(429, limited.get(assetUrl, emptyMap()).code)

        val notModified = RedirectingHttpFetcher { _, _ -> HttpReply(304, emptyMap(), "") }
        assertEquals(304, notModified.get(assetUrl, emptyMap()).code)
        assertFalse(UpdaterUrlPolicy.isRedirect(304))
    }

    @Test
    fun rejectsUntrustedInitialUrlAndNonHttps() {
        assertFails("untrusted-host") {
            UpdaterUrlPolicy.validate("https://example.com/SHA256SUMS.txt")
        }
        assertFails("untrusted-url") {
            UpdaterUrlPolicy.validate("http://github.com/omersusin/Geckorium")
        }
        assertFails("untrusted-url") {
            UpdaterUrlPolicy.validate("https://github.com:8443/omersusin/Geckorium")
        }
    }

    @Test
    fun malformedChecksumBodiesYieldNoSumsEntry() {
        val sums = "not a checksum\n" + "zz".repeat(32) + "  Geckorium-v26000226-universal.apk\n"
        assertEquals(
            null,
            ChecksumPolicy.parseSums(sums, "Geckorium-v26000226-universal.apk")
        )
        assertEquals(
            ChecksumResult.MissingSumsEntry,
            ChecksumPolicy.verify(
                computedHex = "ab".repeat(32),
                sumsText = sums,
                assetName = "Geckorium-v26000226-universal.apk",
                apiDigest = "ab".repeat(32)
            )
        )
    }

    private fun assertFails(expectedMessage: String, block: () -> Unit) {
        val error = try {
            block()
            null
        } catch (e: IOException) {
            e
        }
        assertTrue("expected IOException($expectedMessage), got $error", error?.message == expectedMessage)
    }
}

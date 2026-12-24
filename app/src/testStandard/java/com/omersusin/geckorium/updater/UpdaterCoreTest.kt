package com.omersusin.geckorium.updater

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterCoreTest {

    private fun assetJson(
        name: String,
        tag: String = "stable-26000042",
        size: Long = if (name == UpdaterConstants.CHECKSUM_ASSET) 128L else 12_345_678L,
        digest: String = "sha256:" + (if (name == UpdaterConstants.CHECKSUM_ASSET) "b" else "a").repeat(64),
        url: String = "https://github.com/omersusin/Geckorium/releases/download/$tag/$name"
    ): JSONObject = JSONObject()
        .put("name", name)
        .put("size", size)
        .put("digest", digest)
        .put("browser_download_url", url)

    private fun releaseJson(
        tag: String = "stable-26000042",
        prerelease: Boolean = false,
        draft: Boolean = false,
        title: String = "Geckorium 3.0.0 (build 26000042)",
        body: String = "Release notes here",
        assets: List<JSONObject> = listOf(
            assetJson("Geckorium-v26000042-universal.apk", tag),
            assetJson("SHA256SUMS.txt", tag, size = 128L, digest = "sha256:" + "b".repeat(64))
        )
    ): String = JSONObject()
        .put("tag_name", tag)
        .put("name", title)
        .put("body", body)
        .put("prerelease", prerelease)
        .put("draft", draft)
        .put("html_url", "https://github.com/omersusin/Geckorium/releases/tag/$tag")
        .put("published_at", "2026-12-24T12:00:00Z")
        .put("assets", JSONArray(assets))
        .toString()

    @Test
    fun parsesStableReleaseAndSelectsUniversalAsset() {
        val parsed = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(),
            listOf("arm64-v8a")
        )
        assertTrue(parsed is ReleaseParse.Success)
        val release = (parsed as ReleaseParse.Success).release
        assertEquals(UpdateChannel.STABLE, release.channel)
        assertEquals("stable-26000042", release.tag)
        assertEquals(26000042, release.versionCode)
        assertEquals("Geckorium-v26000042-universal.apk", release.asset.name)
        assertEquals("universal", release.asset.abi)
        assertEquals("a".repeat(64), release.asset.digestSha256)
        assertEquals(
            "https://github.com/omersusin/Geckorium/releases/download/stable-26000042/SHA256SUMS.txt",
            release.checksumUrl
        )
        assertEquals("b".repeat(64), release.checksumDigestSha256)
    }

    @Test
    fun selectsAbiAssetByDeviceOrderWithUniversalFallback() {
        val tag = "stable-26000042"
        val assets = listOf(
            assetJson("Geckorium-v26000042-arm64-v8a.apk", tag),
            assetJson("Geckorium-v26000042-x86_64.apk", tag),
            assetJson("Geckorium-v26000042-universal.apk", tag),
            assetJson("SHA256SUMS.txt", tag)
        )
        val arm = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(assets = assets),
            listOf("arm64-v8a", "armeabi-v7a")
        )
        assertTrue(arm is ReleaseParse.Success)
        assertEquals("arm64-v8a", (arm as ReleaseParse.Success).release.asset.abi)

        val x86 = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(assets = assets),
            listOf("x86_64")
        )
        assertTrue(x86 is ReleaseParse.Success)
        assertEquals("x86_64", (x86 as ReleaseParse.Success).release.asset.abi)

        val fallback = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(assets = assets),
            listOf("armeabi-v7a")
        )
        assertTrue(fallback is ReleaseParse.Success)
        assertEquals("universal", (fallback as ReleaseParse.Success).release.asset.abi)
    }

    @Test
    fun rejectsMissingAbiAndUniversalAssetsAsNoCompatibleRelease() {
        val tag = "stable-26000042"
        val parsed = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(
                assets = listOf(
                    assetJson("Geckorium-v26000042-arm64-v8a.apk", tag),
                    assetJson("SHA256SUMS.txt", tag)
                )
            ),
            listOf("armeabi-v7a")
        )
        assertTrue(parsed is ReleaseParse.NoCompatibleRelease)

        val oldTrestle = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            releaseJson(
                assets = listOf(assetJson("Trestle-2.6.0.apk", tag), assetJson("SHA256SUMS.txt", tag))
            ),
            listOf("arm64-v8a")
        )
        assertTrue(oldTrestle is ReleaseParse.NoCompatibleRelease)
    }

    @Test
    fun nightlyRequiresPrereleaseTagAndStableRejectsPrerelease() {
        val validNightly = UpdaterReleaseParser.parse(
            UpdateChannel.NIGHTLY,
            releaseJson(tag = "nightly", prerelease = true),
            listOf("arm64-v8a")
        )
        assertTrue(validNightly is ReleaseParse.Success)

        assertTrue(
            UpdaterReleaseParser.parse(
                UpdateChannel.NIGHTLY,
                releaseJson(tag = "nightly", prerelease = false),
                listOf("arm64-v8a")
            ) is ReleaseParse.NoCompatibleRelease
        )
        assertTrue(
            UpdaterReleaseParser.parse(
                UpdateChannel.NIGHTLY,
                releaseJson(tag = "other", prerelease = true),
                listOf("arm64-v8a")
            ) is ReleaseParse.NoCompatibleRelease
        )
        assertTrue(
            UpdaterReleaseParser.parse(
                UpdateChannel.STABLE,
                releaseJson(prerelease = true),
                listOf("arm64-v8a")
            ) is ReleaseParse.NoCompatibleRelease
        )
        assertTrue(
            UpdaterReleaseParser.parse(
                UpdateChannel.STABLE,
                releaseJson(draft = true),
                listOf("arm64-v8a")
            ) is ReleaseParse.NoCompatibleRelease
        )
    }

    @Test
    fun rejectsMissingMetadataUntrustedUrlsAndMixedVersionCodes() {
        val tag = "stable-26000042"
        val noChecksum = releaseJson(
            assets = listOf(assetJson("Geckorium-v26000042-universal.apk", tag))
        )
        assertTrue(
            UpdaterReleaseParser.parse(UpdateChannel.STABLE, noChecksum, listOf("arm64-v8a"))
                is ReleaseParse.Invalid
        )

        val missingDigest = releaseJson(
            assets = listOf(
                assetJson(
                    "Geckorium-v26000042-universal.apk",
                    digest = ""
                ),
                assetJson("SHA256SUMS.txt", tag)
            )
        )
        assertTrue(
            UpdaterReleaseParser.parse(UpdateChannel.STABLE, missingDigest, listOf("arm64-v8a"))
                is ReleaseParse.NoCompatibleRelease
        )

        val foreignUrl = releaseJson(
            assets = listOf(
                assetJson(
                    "Geckorium-v26000042-universal.apk",
                    url = "https://evil.example/Geckorium-v26000042-universal.apk"
                ),
                assetJson(
                    "SHA256SUMS.txt",
                    url = "https://evil.example/SHA256SUMS.txt"
                )
            )
        )
        assertTrue(
            UpdaterReleaseParser.parse(UpdateChannel.STABLE, foreignUrl, listOf("arm64-v8a"))
                is ReleaseParse.Invalid
        )

        val mixed = releaseJson(
            assets = listOf(
                assetJson("Geckorium-v26000042-universal.apk", tag),
                assetJson("Geckorium-v26000043-arm64-v8a.apk", tag),
                assetJson("SHA256SUMS.txt", tag)
            )
        )
        val mixedParsed = UpdaterReleaseParser.parse(
            UpdateChannel.STABLE,
            mixed,
            listOf("arm64-v8a")
        )
        assertTrue(mixedParsed is ReleaseParse.Invalid)

        assertTrue(
            UpdaterReleaseParser.parse(
                UpdateChannel.STABLE,
                "{not json",
                listOf("arm64-v8a")
            ) is ReleaseParse.Invalid
        )
    }

    @Test
    fun sanitizesReleaseNotesAndTitle() {
        val raw = "\u0000Hello\r\n\r\nWorld\t\u0007 " + "x".repeat(2000)
        val cleaned = ReleaseNotes.sanitize(raw)
        assertTrue(cleaned.startsWith("Hello\n\nWorld"))
        assertTrue(!cleaned.contains('\u0000'))
        assertTrue(!cleaned.contains('\u0007'))
        assertTrue(cleaned.length <= UpdaterConstants.MAX_RELEASE_NOTES_CHARS + 3)
        assertTrue(cleaned.endsWith("..."))
        val title = ReleaseNotes.sanitizeTitle("Line one\nLine\ttwo" + " y".repeat(200))
        assertTrue(!title.contains('\n'))
        assertTrue(title.length <= UpdaterConstants.MAX_TITLE_CHARS + 3)
    }

    @Test
    fun versionPolicyIsStrictlyIncreasing() {
        assertEquals(VersionDecision.UPDATE_AVAILABLE, VersionPolicy.decide(26, 26000001))
        assertEquals(VersionDecision.ALREADY_INSTALLED, VersionPolicy.decide(26000001, 26000001))
        assertEquals(VersionDecision.DOWNGRADE_BLOCKED, VersionPolicy.decide(26000002, 26000001))
        assertEquals(26_000_000, UpdaterConstants.BASE_VERSION_CODE)
        assertEquals("Geckorium-v26000042-universal.apk", UpdaterConstants.assetName(26000042))
        assertTrue(UpdaterConstants.BACKGROUND_INTERVAL_MS >= 12L * 60L * 60L * 1000L)
        assertTrue(UpdaterConstants.BACKGROUND_INTERVAL_MS <= 24L * 60L * 60L * 1000L)
    }

    @Test
    fun cachePolicyHonorsTtlAndClockRollback() {
        val now = 1_000_000L
        val cached = CachedHttpResponse("etag", "{}", now)
        assertTrue(CachePolicy.isFresh(cached, now))
        assertTrue(CachePolicy.isFresh(cached, now + UpdaterConstants.CACHE_TTL_MS - 1))
        assertTrue(!CachePolicy.isFresh(cached, now + UpdaterConstants.CACHE_TTL_MS))
        assertTrue(!CachePolicy.isFresh(cached, now - 1))
    }

    @Test
    fun rateLimitParserReadsRetryAfterAndResetHeaders() {
        val now = 1_000_000L
        assertEquals(
            now + 120_000L,
            RateLimitParser.parseRetryAt(mapOf("Retry-After" to "120"), now)
        )
        assertEquals(
            now,
            RateLimitParser.parseRetryAt(mapOf("retry-after" to "0"), now)
        )
        val date = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(
            java.time.Instant.ofEpochMilli(now + 60_000L).atZone(java.time.ZoneOffset.UTC)
        )
        assertEquals(
            now + 60_000L,
            RateLimitParser.parseRetryAt(mapOf("retry-after" to date), now)
        )
        assertEquals(
            1_700_000_000_000L,
            RateLimitParser.parseRetryAt(
                mapOf("X-RateLimit-Reset" to "1700000000"),
                now
            )
        )
        assertNull(RateLimitParser.parseRetryAt(emptyMap(), now))
        assertNull(RateLimitParser.parseRetryAt(mapOf("retry-after" to "nonsense"), now))
    }

    @Test
    fun pendingUpdatePolicyRecoversAllProcessDeathStates() {
        val pending = PendingUpdateInfo(
            versionCode = 26000042,
            channel = UpdateChannel.NIGHTLY,
            sessionId = 7,
            apkPath = "/cache/updater/update-26000042.apk",
            sha256 = "a".repeat(64),
            state = PendingState.STARTED
        )
        assertEquals(
            PendingRecovery.None,
            PendingUpdatePolicy.reconcile(26, null, false, false)
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(26000042, pending, false, false)
                is PendingRecovery.Installed
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(
                26000042,
                pending.copy(state = PendingState.SUCCESS),
                false,
                false
            ) is PendingRecovery.Installed
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(
                26,
                pending.copy(state = PendingState.SUCCESS),
                false,
                false
            ) is PendingRecovery.RestartRequired
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(26, pending, true, true)
                is PendingRecovery.ActiveSession
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(26, pending, false, true)
                is PendingRecovery.ReadyToInstall
        )
        assertTrue(
            PendingUpdatePolicy.reconcile(26, pending, false, false)
                is PendingRecovery.Interrupted
        )
        val failed = PendingUpdatePolicy.reconcile(
            26,
            pending.copy(state = PendingState.FAILED),
            false,
            true,
            InstallResultKind.BLOCKED
        )
        assertTrue(failed is PendingRecovery.Failed)
        assertEquals(InstallResultKind.BLOCKED, (failed as PendingRecovery.Failed).resultKind)
    }

    @Test
    fun installResultPolicyMapsStatusesAndDeveloperVerification() {
        assertEquals(
            InstallResultKind.PENDING_USER_ACTION,
            InstallResultPolicy.classify(-1, false)
        )
        assertEquals(InstallResultKind.SUCCESS, InstallResultPolicy.classify(0, false))
        assertEquals(InstallResultKind.ABORTED, InstallResultPolicy.classify(3, false))
        assertEquals(InstallResultKind.BLOCKED, InstallResultPolicy.classify(2, false))
        assertEquals(InstallResultKind.CONFLICT, InstallResultPolicy.classify(5, false))
        assertEquals(InstallResultKind.STORAGE, InstallResultPolicy.classify(6, false))
        assertEquals(InstallResultKind.INCOMPATIBLE, InstallResultPolicy.classify(7, false))
        assertEquals(InstallResultKind.INVALID, InstallResultPolicy.classify(4, false))
        assertEquals(InstallResultKind.TIMEOUT, InstallResultPolicy.classify(8, false))
        assertEquals(InstallResultKind.FAILED, InstallResultPolicy.classify(99, false))
        assertEquals(
            InstallResultKind.DEVELOPER_VERIFICATION,
            InstallResultPolicy.classify(2, true)
        )
        assertEquals(
            InstallResultKind.SUCCESS,
            InstallResultPolicy.classify(0, true)
        )
        assertNotNull(UpdaterConstants.releasesPage(UpdateChannel.NIGHTLY))
        assertEquals(
            "https://github.com/omersusin/Geckorium/releases/tag/nightly",
            UpdaterConstants.releasesPage(UpdateChannel.NIGHTLY)
        )
    }
}

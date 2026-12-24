package com.omersusin.geckorium.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdaterSecurityTest {

    @Test
    fun sha256UtilsMatchesKnownVectorAndStreamsFiles() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256Utils.digestHex("abc".toByteArray())
        )
        val file = File.createTempFile("geckorium-sha", ".bin")
        try {
            file.writeBytes("abc".toByteArray())
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Sha256Utils.fileHex(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun checksumPolicyRequiresBothApiDigestAndSumsEntry() {
        val hash = "ab".repeat(32)
        val sums = "# comment\n$hash  Geckorium-v26000042-universal.apk\n" +
            "${"cd".repeat(32)} *other.apk\n"
        assertEquals(hash, ChecksumPolicy.parseSums(sums, "Geckorium-v26000042-universal.apk"))
        assertEquals(
            "cd".repeat(32),
            ChecksumPolicy.parseSums(sums, "other.apk")
        )
        assertNull(ChecksumPolicy.parseSums(sums, "missing.apk"))

        assertEquals(
            ChecksumResult.Valid,
            ChecksumPolicy.verify(hash, sums, "Geckorium-v26000042-universal.apk", "sha256:$hash")
        )
        assertEquals(
            ChecksumResult.MissingApiDigest,
            ChecksumPolicy.verify(hash, sums, "Geckorium-v26000042-universal.apk", null)
        )
        assertEquals(
            ChecksumResult.MissingSumsEntry,
            ChecksumPolicy.verify(hash, sums, "missing.apk", hash)
        )
        assertEquals(
            ChecksumResult.Mismatch,
            ChecksumPolicy.verify(hash, sums, "Geckorium-v26000042-universal.apk", "ef".repeat(32))
        )
        assertEquals(
            ChecksumResult.Mismatch,
            ChecksumPolicy.verify("zz", sums, "Geckorium-v26000042-universal.apk", hash)
        )
    }

    @Test
    fun digestNormalizationAcceptsGithubPrefixOnlyAt64Hex() {
        val hex = "0123456789abcdef".repeat(4)
        assertEquals(hex, UpdaterReleaseParser.normalizeDigest("sha256:$hex"))
        assertEquals(hex, UpdaterReleaseParser.normalizeDigest(" SHA256:${hex.uppercase()} "))
        assertNull(UpdaterReleaseParser.normalizeDigest("md5:$hex"))
        assertNull(UpdaterReleaseParser.normalizeDigest(hex.dropLast(1)))
        assertNull(UpdaterReleaseParser.normalizeDigest(""))
    }

    @Test
    fun signerPolicyAcceptsSameKeyAndForwardRotationOnly() {
        val oldKey = "old"
        val newKey = "new"
        assertTrue(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = setOf(oldKey),
                installedHistory = setOf(oldKey),
                candidateCurrent = setOf(oldKey),
                candidateHistory = setOf(oldKey)
            )
        )
        assertTrue(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = setOf(oldKey),
                installedHistory = setOf(oldKey),
                candidateCurrent = setOf(newKey),
                candidateHistory = setOf(oldKey, newKey)
            )
        )
        // Candidate signed by the rotated-out old key must be rejected.
        assertFalse(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = setOf(newKey),
                installedHistory = setOf(oldKey, newKey),
                candidateCurrent = setOf(oldKey),
                candidateHistory = setOf(oldKey)
            )
        )
        // Different signer with no lineage is rejected even with empty history.
        assertFalse(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = setOf(oldKey),
                installedHistory = setOf(oldKey),
                candidateCurrent = setOf(newKey),
                candidateHistory = emptySet()
            )
        )
        assertFalse(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = setOf(oldKey, "second"),
                installedHistory = setOf(oldKey, "second"),
                candidateCurrent = setOf(newKey),
                candidateHistory = setOf(oldKey, "second", newKey)
            )
        )
        assertFalse(
            SignerPolicy.isTrustedUpdate(
                installedCurrent = emptySet(),
                installedHistory = emptySet(),
                candidateCurrent = setOf(oldKey),
                candidateHistory = setOf(oldKey)
            )
        )
    }

    @Test
    fun apkVerifyPolicyRejectsTamperedPackageVersionAndSignature() {
        val signers = setOf("signer")
        val apk = ApkInfoData(
            packageName = UpdaterConstants.PACKAGE_NAME,
            versionCode = 26000042,
            signerDigests = signers,
            signerHistoryDigests = signers
        )
        assertEquals(
            ApkVerifyResult.Valid,
            ApkVerifyPolicy.verify(
                expectedPackage = UpdaterConstants.PACKAGE_NAME,
                installedVersionCode = 26,
                assetVersionCode = 26000042,
                installedCurrentSigners = signers,
                installedSignerHistory = signers,
                apk = apk
            )
        )
        assertEquals(
            ApkVerifyFailure.INVALID_APK,
            rejectedFailure(
                ApkVerifyPolicy.verify(
                    UpdaterConstants.PACKAGE_NAME, 26, 26000042, signers, signers, null
                )
            )
        )
        assertEquals(
            ApkVerifyFailure.PACKAGE_MISMATCH,
            rejectedFailure(
                ApkVerifyPolicy.verify(
                    UpdaterConstants.PACKAGE_NAME,
                    26,
                    26000042,
                    signers,
                    signers,
                    apk.copy(packageName = "com.browserrelay.app")
                )
            )
        )
        assertEquals(
            ApkVerifyFailure.VERSION_MISMATCH,
            rejectedFailure(
                ApkVerifyPolicy.verify(
                    UpdaterConstants.PACKAGE_NAME,
                    26,
                    26000043,
                    signers,
                    signers,
                    apk
                )
            )
        )
        assertEquals(
            ApkVerifyFailure.NOT_NEWER,
            rejectedFailure(
                ApkVerifyPolicy.verify(
                    UpdaterConstants.PACKAGE_NAME,
                    26000042,
                    26000042,
                    signers,
                    signers,
                    apk
                )
            )
        )
        assertEquals(
            ApkVerifyFailure.SIGNATURE_MISMATCH,
            rejectedFailure(
                ApkVerifyPolicy.verify(
                    UpdaterConstants.PACKAGE_NAME,
                    26,
                    26000042,
                    setOf("other"),
                    setOf("other"),
                    apk
                )
            )
        )

        // Forward cert rotation lineage is accepted.
        assertEquals(
            ApkVerifyResult.Valid,
            ApkVerifyPolicy.verify(
                expectedPackage = UpdaterConstants.PACKAGE_NAME,
                installedVersionCode = 26,
                assetVersionCode = 26000042,
                installedCurrentSigners = setOf("old"),
                installedSignerHistory = setOf("old"),
                apk = apk.copy(
                    signerDigests = setOf("new"),
                    signerHistoryDigests = setOf("old", "new")
                )
            )
        )
    }

    private fun rejectedFailure(result: ApkVerifyResult): ApkVerifyFailure {
        assertTrue(result is ApkVerifyResult.Rejected)
        return (result as ApkVerifyResult.Rejected).failure
    }
}

package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CorePackagePolicyTest {
    private fun manifest(
        license: String = "MIT",
        abi: String = "arm64-v8a",
        url: String = "https://packages.example.org/cores/test.zip",
        sha256: String = "0".repeat(64),
        sizeBytes: Long = 1024L
    ) = CorePackageManifest(
        coreId = "test-core",
        version = "1.0.0",
        platformIds = setOf("game_boy"),
        abi = abi,
        license = license,
        downloadUrl = url,
        sha256 = sha256,
        sizeBytes = sizeBytes
    )

    @Test
    fun acceptsManifestWhenAllRequirementsAreMet() {
        assertTrue(
            CorePackagePolicy.validateManifest(
                manifest(),
                setOf("arm64-v8a")
            ) is CorePackageValidation.Valid
        )
    }

    @Test
    fun rejectsLicenseOutsideApprovedAllowlist() {
        assertFalse(
            CorePackagePolicy.validateManifest(
                manifest(license = "GPL-3.0-or-later"),
                setOf("arm64-v8a")
            ) is CorePackageValidation.Valid
        )
    }

    @Test
    fun rejectsIncompatibleAbi() {
        assertFalse(
            CorePackagePolicy.validateManifest(
                manifest(abi = "x86_64"),
                setOf("arm64-v8a")
            ) is CorePackageValidation.Valid
        )
    }

    @Test
    fun rejectsNonHttpsDownloadAddress() {
        assertFalse(
            CorePackagePolicy.validateManifest(
                manifest(url = "http://packages.example.org/test.zip"),
                setOf("arm64-v8a")
            ) is CorePackageValidation.Valid
        )
    }

    @Test
    fun rejectsInvalidChecksum() {
        assertFalse(
            CorePackagePolicy.validateManifest(
                manifest(sha256 = "not-a-checksum"),
                setOf("arm64-v8a")
            ) is CorePackageValidation.Valid
        )
    }

    @Test
    fun verifiesSha256AgainstActualBytes() {
        val bytes = "RetroGames core package".toByteArray()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

        assertTrue(CorePackagePolicy.verifySha256(bytes, digest))
        assertFalse(CorePackagePolicy.verifySha256(bytes, "f".repeat(64)))
    }
}

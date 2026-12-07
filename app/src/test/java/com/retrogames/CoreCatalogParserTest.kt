package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCatalogParserTest {
    private fun payload(
        version: Long = 7L,
        packages: String = validPackage
    ) = """{"schemaVersion":1,"catalogVersion":$version,"packages":[$packages]}"""
        .toByteArray(Charsets.UTF_8)

    @Test
    fun parsesValidCatalogAndManifest() {
        val result = CoreCatalogParser.parse(payload(), 7L, setOf("arm64-v8a"))
        assertTrue(result is CoreCatalogParseResult.Parsed)
        val catalog = (result as CoreCatalogParseResult.Parsed).catalog
        assertEquals(7L, catalog.catalogVersion)
        assertEquals("sample-core", catalog.packages.single().coreId)
        assertEquals(setOf("game_boy"), catalog.packages.single().platformIds)
    }

    @Test
    fun rejectsCatalogVersionMismatch() {
        assertTrue(CoreCatalogParser.parse(payload(), 8L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
    }

    @Test
    fun rejectsUnknownFieldsAndUnsupportedSchema() {
        val extra = """{"schemaVersion":1,"catalogVersion":7,"packages":[],"extra":true}"""
        val future = """{"schemaVersion":2,"catalogVersion":7,"packages":[]}"""
        assertTrue(CoreCatalogParser.parse(extra.toByteArray(), 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
        assertTrue(CoreCatalogParser.parse(future.toByteArray(), 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
    }

    @Test
    fun rejectsDuplicateCoreIdsAndInvalidLicense() {
        val duplicate = payload(packages = "$validPackage,$validPackage")
        val unapproved = payload(packages = validPackage.replace("MIT", "GPL-3.0-or-later"))
        assertTrue(CoreCatalogParser.parse(duplicate, 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
        assertTrue(CoreCatalogParser.parse(unapproved, 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
    }

    @Test
    fun rejectsIncompatibleAbiAndMalformedPayload() {
        val incompatible = payload(packages = validPackage.replace("arm64-v8a", "x86_64"))
        assertTrue(CoreCatalogParser.parse(incompatible, 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
        assertTrue(CoreCatalogParser.parse("not-json".toByteArray(), 7L, setOf("arm64-v8a")) is CoreCatalogParseResult.Rejected)
    }

    companion object {
        private val validPackage = """{"coreId":"sample-core","version":"1.0.0","platformIds":["game_boy"],"abi":"arm64-v8a","license":"MIT","downloadUrl":"https://packages.example.org/sample.zip","sha256":"0000000000000000000000000000000000000000000000000000000000000000","sizeBytes":1024}"""
    }
}

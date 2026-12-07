package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCatalogDiscoveryTest {
    private val endpoint = "https://catalog.example.org/v1/catalog.json"
    private val validPayload = """{"schemaVersion":1,"catalogVersion":9,"packages":[{"coreId":"sample-core","version":"1.0.0","platformIds":["game_boy"],"abi":"arm64-v8a","license":"MIT","downloadUrl":"https://packages.example.org/sample.zip","sha256":"0000000000000000000000000000000000000000000000000000000000000000","sizeBytes":1024}]}""".toByteArray()

    @Test
    fun rejectedFetchNeverProducesCatalog() {
        var parserInputObserved = false
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = { CoreCatalogFetchResult.Rejected("assinatura inválida") },
            deviceAbis = setOf("arm64-v8a")
        )

        val result = discovery.discover(endpoint)
        assertTrue(result is CoreCatalogDiscoveryResult.Rejected)
        assertFalse(result is CoreCatalogDiscoveryResult.Available)
        assertFalse(parserInputObserved)
    }

    @Test
    fun parsesOnlyVerifiedPayload() {
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = {
                assertEquals(endpoint, it)
                CoreCatalogFetchResult.Verified(validPayload, 9L, Long.MAX_VALUE)
            },
            deviceAbis = setOf("arm64-v8a")
        )

        val result = discovery.discover(endpoint)
        assertTrue(result is CoreCatalogDiscoveryResult.Available)
        val catalog = (result as CoreCatalogDiscoveryResult.Available).catalog
        assertEquals(9L, catalog.catalogVersion)
        assertEquals("sample-core", catalog.packages.single().coreId)
    }

    @Test
    fun invalidVerifiedPayloadIsRejected() {
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = {
                CoreCatalogFetchResult.Verified("invalid".toByteArray(), 9L, Long.MAX_VALUE)
            },
            deviceAbis = setOf("arm64-v8a")
        )
        assertTrue(discovery.discover(endpoint) is CoreCatalogDiscoveryResult.Rejected)
    }

    @Test
    fun rejectsWhenDeviceAbiIsMissing() {
        var fetched = false
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = {
                fetched = true
                CoreCatalogFetchResult.Verified(validPayload, 9L, Long.MAX_VALUE)
            },
            deviceAbis = emptySet()
        )
        assertTrue(discovery.discover(endpoint) is CoreCatalogDiscoveryResult.Rejected)
        assertFalse(fetched)
    }

    @Test
    fun convertsFetcherExceptionIntoFailClosedResult() {
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = { throw IllegalStateException("network failure") },
            deviceAbis = setOf("arm64-v8a")
        )
        assertTrue(discovery.discover(endpoint) is CoreCatalogDiscoveryResult.Rejected)
    }
}

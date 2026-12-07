package com.retrogames

/**
 * Coordinates the only permitted path from remote catalog bytes to package
 * manifests: HTTP client authentication first, strict parsing second.
 *
 * Supply CoreCatalogHttpClient::fetch as fetchCatalog. The HTTP client returns
 * Verified only after endpoint policy, bounded transport, expiry and Ed25519
 * signature checks succeed. This class has no download, storage or loading side
 * effects. Call discover() from a background thread.
 */
class CoreCatalogDiscovery(
    private val fetchCatalog: (String) -> CoreCatalogFetchResult,
    private val deviceAbis: Set<String>
) {
    fun discover(endpoint: String): CoreCatalogDiscoveryResult {
        if (deviceAbis.isEmpty()) {
            return CoreCatalogDiscoveryResult.Rejected("Nenhuma ABI compatível foi informada.")
        }

        return when (val fetched = runCatching { fetchCatalog(endpoint) }
            .getOrElse { CoreCatalogFetchResult.Rejected("Falha ao consultar o catálogo.") }) {
            is CoreCatalogFetchResult.Rejected ->
                CoreCatalogDiscoveryResult.Rejected(fetched.reason)

            is CoreCatalogFetchResult.Verified ->
                when (val parsed = CoreCatalogParser.parse(
                    payload = fetched.payload,
                    expectedCatalogVersion = fetched.catalogVersion,
                    deviceAbis = deviceAbis
                )) {
                    is CoreCatalogParseResult.Parsed ->
                        CoreCatalogDiscoveryResult.Available(parsed.catalog)
                    is CoreCatalogParseResult.Rejected ->
                        CoreCatalogDiscoveryResult.Rejected(parsed.reason)
                }
        }
    }
}

sealed interface CoreCatalogDiscoveryResult {
    data class Available(val catalog: ParsedCoreCatalog) : CoreCatalogDiscoveryResult
    data class Rejected(val reason: String) : CoreCatalogDiscoveryResult
}

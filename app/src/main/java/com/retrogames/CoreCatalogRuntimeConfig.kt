package com.retrogames

/**
 * Publisher configuration is intentionally empty until the official catalog
 * endpoint, host allowlist and real Ed25519 key have been reviewed and pinned.
 */
object CoreCatalogRuntimeConfig {
    const val ENDPOINT: String = ""
    const val PUBLISHER_KEY_ID: String = ""
    val ALLOWED_HOSTS: Set<String> = emptySet()

    fun isReady(): Boolean =
        CoreCatalogEndpointPolicy.validate(ENDPOINT, ALLOWED_HOSTS) &&
            CoreCatalogSignatureVerifier.isPublisherKeyConfigured(PUBLISHER_KEY_ID)
}

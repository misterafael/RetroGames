package com.retrogames

import java.net.URL

/**
 * Endpoint policy for the signed core catalog.
 *
 * The allowlist must be supplied by the application owner after selecting
 * and reviewing the official catalog host. An empty allowlist rejects all URLs.
 */
object CoreCatalogEndpointPolicy {
    fun validate(endpoint: String, allowedHosts: Set<String>): Boolean {
        if (allowedHosts.isEmpty() || endpoint.isBlank()) return false
        val url = runCatching { URL(endpoint) }.getOrNull() ?: return false
        if (!url.protocol.equals("https", ignoreCase = true)) return false
        if (url.host.isBlank() || url.userInfo != null) return false
        if (url.port !in setOf(-1, 443)) return false
        if (url.ref != null) return false
        if (url.query != null) return false
        return allowedHosts.any { it.equals(url.host, ignoreCase = true) }
    }
}

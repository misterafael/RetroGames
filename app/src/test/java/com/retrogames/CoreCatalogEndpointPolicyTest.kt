package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCatalogEndpointPolicyTest {
    private val hosts = setOf("catalog.retrogames.example")

    @Test
    fun acceptsOnlyHttpsOnExplicitlyAllowedHost() {
        assertTrue(
            CoreCatalogEndpointPolicy.validate(
                "https://catalog.retrogames.example/v1/catalog.json",
                hosts
            )
        )
    }

    @Test
    fun rejectsHttpAndUnlistedHosts() {
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "http://catalog.retrogames.example/catalog.json",
                hosts
            )
        )
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://attacker.example/catalog.json",
                hosts
            )
        )
    }

    @Test
    fun rejectsCredentialsNonstandardPortsQueriesAndFragments() {
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://user:pass@catalog.retrogames.example/catalog.json",
                hosts
            )
        )
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://catalog.retrogames.example:8443/catalog.json",
                hosts
            )
        )
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://catalog.retrogames.example/catalog.json?redirect=attacker",
                hosts
            )
        )
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://catalog.retrogames.example/catalog.json#fragment",
                hosts
            )
        )
    }

    @Test
    fun emptyAllowlistFailsClosed() {
        assertFalse(
            CoreCatalogEndpointPolicy.validate(
                "https://catalog.retrogames.example/catalog.json",
                emptySet()
            )
        )
    }
}

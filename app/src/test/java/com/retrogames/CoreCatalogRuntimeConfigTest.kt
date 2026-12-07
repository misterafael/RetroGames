package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Test

class CoreCatalogRuntimeConfigTest {
    @Test
    fun backgroundSyncRemainsDisabledWithoutOfficialEndpointAndPinnedKey() {
        assertFalse(CoreCatalogRuntimeConfig.isReady())
    }
}

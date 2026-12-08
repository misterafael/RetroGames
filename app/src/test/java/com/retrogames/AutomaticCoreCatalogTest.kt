package com.retrogames

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticCoreCatalogTest {

    private fun descriptor(
        delivery: CoreDelivery = CoreDelivery.BUNDLED_IN_APP,
        supportedAbis: Set<String> = setOf("arm64-v8a")
    ) = CoreDescriptor(
        id = "test-core",
        displayName = "Test Core",
        license = "MIT",
        platforms = setOf(RetroPlatform.GAME_BOY),
        supportedAbis = supportedAbis,
        delivery = delivery,
        sourceRevision = "test-revision",
        notes = "Test descriptor"
    )

    @Test
    fun bundledCoreIsAvailableOnlyWhenEngineIsRegisteredAndReady() {
        val core = descriptor()

        assertTrue(
            core.isRuntimeAvailable(
                deviceAbis = setOf("arm64-v8a"),
                registeredEngineIds = setOf("test-core"),
                engineReady = true
            )
        )
        assertFalse(
            core.isRuntimeAvailable(
                deviceAbis = setOf("arm64-v8a"),
                registeredEngineIds = emptySet(),
                engineReady = true
            )
        )
        assertFalse(
            core.isRuntimeAvailable(
                deviceAbis = setOf("arm64-v8a"),
                registeredEngineIds = setOf("test-core"),
                engineReady = false
            )
        )
    }

    @Test
    fun incompatibleDeviceAbiNeverReportsCoreAsAvailable() {
        val core = descriptor()

        assertFalse(
            core.isRuntimeAvailable(
                deviceAbis = setOf("armeabi-v7a"),
                registeredEngineIds = setOf("test-core"),
                engineReady = true
            )
        )
    }

    @Test
    fun unapprovedOrBlockedCoreNeverReportsCoreAsAvailable() {
        listOf(
            CoreDelivery.DOWNLOAD_NOT_APPROVED,
            CoreDelivery.BLOCKED_PENDING_LICENSE_REVIEW
        ).forEach { delivery ->
            assertFalse(
                descriptor(delivery = delivery).isRuntimeAvailable(
                    deviceAbis = setOf("arm64-v8a"),
                    registeredEngineIds = setOf("test-core"),
                    engineReady = true
                )
            )
        }
    }

    @Test
    fun emptyAbiDeclarationNeverReportsCoreAsAvailable() {
        assertFalse(
            descriptor(supportedAbis = emptySet()).isRuntimeAvailable(
                deviceAbis = setOf("arm64-v8a"),
                registeredEngineIds = setOf("test-core"),
                engineReady = true
            )
        )
    }
}

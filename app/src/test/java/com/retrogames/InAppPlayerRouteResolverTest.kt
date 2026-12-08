package com.retrogames

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InAppPlayerRouteResolverTest {
    private val context: Context = android.content.ContextWrapper(null)
    private val testAbis = setOf("arm64-v8a")

    @Before
    fun registerTestEngines() {
        InAppEngineRegistry.clearForTests()
        InAppEngineRegistry.register(TestEngine("sameboy", setOf(
            RetroPlatform.GAME_BOY,
            RetroPlatform.GAME_BOY_COLOR
        )))
        InAppEngineRegistry.register(TestEngine("mgba", setOf(RetroPlatform.GAME_BOY_ADVANCE)))
    }

    @After
    fun clearTestEngines() {
        InAppEngineRegistry.clearForTests()
    }

    private fun resolve(fileName: String, selectedPlatformId: String? = null) =
        InAppPlayerRouteResolver.resolve(context, fileName, selectedPlatformId, testAbis)

    @Test
    fun routesGameBoyAndColorToSameBoyWhenRuntimeIsReady() {
        assertEquals(InAppPlayerRoute.SameBoy, resolve("game.gb"))
        assertEquals(InAppPlayerRoute.SameBoy, resolve("game.gbc"))
    }

    @Test
    fun routesAdvanceToMgbaPlayerWhenRuntimeIsReady() {
        assertEquals(InAppPlayerRoute.Gba, resolve("game.gba"))
    }

    @Test
    fun ambiguousDiskImageRequiresPlatformSelection() {
        assertTrue(resolve("disc.iso") is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun selectedPlatformMustMatchFileCandidates() {
        assertEquals(InAppPlayerRoute.SameBoy, resolve("game.gb", RetroPlatform.GAME_BOY.id))
        assertTrue(resolve("game.gb", RetroPlatform.PLAYSTATION_1.id) is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun unsupportedPlatformDoesNotLaunchAnotherEmulator() {
        val route = resolve("game.chd", RetroPlatform.PLAYSTATION_1.id)
        assertTrue(route is InAppPlayerRoute.Unsupported)
        assertEquals(RetroPlatform.PLAYSTATION_1, (route as InAppPlayerRoute.Unsupported).platform)
    }

    @Test
    fun runtimeNotReadyPreventsRouteFromClaimingSupport() {
        InAppEngineRegistry.unregister("sameboy")
        InAppEngineRegistry.register(TestEngine(
            "sameboy",
            setOf(RetroPlatform.GAME_BOY, RetroPlatform.GAME_BOY_COLOR),
            ready = false
        ))
        assertTrue(resolve("game.gb") is InAppPlayerRoute.Unsupported)
    }

    @Test
    fun unknownExtensionIsUnsupported() {
        assertTrue(resolve("game.unknown") is InAppPlayerRoute.Unsupported)
    }

    private class TestEngine(
        override val engineId: String,
        override val supportedPlatforms: Set<RetroPlatform>,
        private val ready: Boolean = true
    ) : InAppEmulationEngine {
        override val licenseName: String = "Test"

        override fun checkReadiness(context: Context) =
            EngineReadiness(ready, if (ready) "Pronto para teste." else "Núcleo indisponível para teste.")

        override suspend fun launch(request: EmulationLaunchRequest): EngineLaunchResult =
            EngineLaunchResult.RequiresPlayerRoute
    }
}

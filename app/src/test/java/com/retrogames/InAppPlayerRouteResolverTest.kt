package com.retrogames

import android.content.Context
import android.net.Uri
import android.test.mock.MockContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InAppPlayerRouteResolverTest {
    private val context: Context = MockContext()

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

    @Test
    fun routesGameBoyAndColorToSameBoyWhenRuntimeIsReady() {
        assertEquals(InAppPlayerRoute.SameBoy, InAppPlayerRouteResolver.resolve(context, "game.gb"))
        assertEquals(InAppPlayerRoute.SameBoy, InAppPlayerRouteResolver.resolve(context, "game.gbc"))
    }

    @Test
    fun routesAdvanceToMgbaPlayerWhenRuntimeIsReady() {
        assertEquals(InAppPlayerRoute.Gba, InAppPlayerRouteResolver.resolve(context, "game.gba"))
    }

    @Test
    fun ambiguousDiskImageRequiresPlatformSelection() {
        val route = InAppPlayerRouteResolver.resolve(context, "disc.iso")
        assertTrue(route is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun selectedPlatformMustMatchFileCandidates() {
        val valid = InAppPlayerRouteResolver.resolve(context, "game.gb", RetroPlatform.GAME_BOY.id)
        assertEquals(InAppPlayerRoute.SameBoy, valid)

        val invalid = InAppPlayerRouteResolver.resolve(context, "game.gb", RetroPlatform.PLAYSTATION_1.id)
        assertTrue(invalid is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun unsupportedPlatformDoesNotLaunchAnotherEmulator() {
        val route = InAppPlayerRouteResolver.resolve(
            context,
            "game.chd",
            RetroPlatform.PLAYSTATION_1.id
        )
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

        val route = InAppPlayerRouteResolver.resolve(context, "game.gb")
        assertTrue(route is InAppPlayerRoute.Unsupported)
    }

    @Test
    fun unknownExtensionIsUnsupported() {
        assertTrue(InAppPlayerRouteResolver.resolve(context, "game.unknown") is InAppPlayerRoute.Unsupported)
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

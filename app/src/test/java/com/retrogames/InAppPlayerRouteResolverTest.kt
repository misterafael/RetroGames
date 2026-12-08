package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppPlayerRouteResolverTest {
    @Test
    fun routesGameBoyAndColorToSameBoy() {
        assertEquals(InAppPlayerRoute.SameBoy, InAppPlayerRouteResolver.resolve("game.gb"))
        assertEquals(InAppPlayerRoute.SameBoy, InAppPlayerRouteResolver.resolve("game.gbc"))
    }

    @Test
    fun routesAdvanceToMgbaPlayer() {
        assertEquals(InAppPlayerRoute.Gba, InAppPlayerRouteResolver.resolve("game.gba"))
    }

    @Test
    fun ambiguousDiskImageRequiresPlatformSelection() {
        val route = InAppPlayerRouteResolver.resolve("disc.iso")
        assertTrue(route is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun selectedPlatformMustMatchFileCandidates() {
        // .gb is a unique Game Boy extension; .bin is ambiguous and must not
        // be used to claim compatibility with an unrelated platform.
        val valid = InAppPlayerRouteResolver.resolve("game.gb", RetroPlatform.GAME_BOY.id)
        assertEquals(InAppPlayerRoute.SameBoy, valid)

        val invalid = InAppPlayerRouteResolver.resolve("game.gb", RetroPlatform.PLAYSTATION_1.id)
        assertTrue(invalid is InAppPlayerRoute.ChoosePlatform)
    }

    @Test
    fun unsupportedPlatformDoesNotLaunchAnotherEmulator() {
        assertEquals(
            InAppPlayerRoute.Unsupported(RetroPlatform.PLAYSTATION_1),
            InAppPlayerRouteResolver.resolve("game.chd", RetroPlatform.PLAYSTATION_1.id)
        )
    }

    @Test
    fun unknownExtensionIsUnsupported() {
        assertEquals(InAppPlayerRoute.Unsupported(null), InAppPlayerRouteResolver.resolve("game.unknown"))
    }
}

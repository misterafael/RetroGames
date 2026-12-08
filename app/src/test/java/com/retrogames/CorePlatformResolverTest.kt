package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CorePlatformResolverTest {

    @Test
    fun identifiesUniqueExtensionsCaseInsensitively() {
        assertEquals(
            RetroPlatformMatch.Identified(RetroPlatform.GAME_BOY),
            RetroPlatformResolver.resolve("Pokemon.gb")
        )
        assertEquals(
            RetroPlatformMatch.Identified(RetroPlatform.GAME_BOY_COLOR),
            RetroPlatformResolver.resolve("game.GBC")
        )
        assertEquals(
            RetroPlatformMatch.Identified(RetroPlatform.GAME_BOY_ADVANCE),
            RetroPlatformResolver.resolve("Metroid.gba")
        )
    }

    @Test
    fun ambiguousExtensionsRequireExplicitSelection() {
        val bin = RetroPlatformResolver.resolve("track.bin")
        assertTrue(bin is RetroPlatformMatch.NeedsSelection)
        assertTrue((bin as RetroPlatformMatch.NeedsSelection).candidates.size > 1)

        val iso = RetroPlatformResolver.resolve("disc.iso")
        assertTrue(iso is RetroPlatformMatch.NeedsSelection)
        assertTrue((iso as RetroPlatformMatch.NeedsSelection).candidates.size > 1)

        val cue = RetroPlatformResolver.resolve("disc.cue")
        assertTrue(cue is RetroPlatformMatch.NeedsSelection)
    }

    @Test
    fun explicitSelectionMustBeOneOfTheCandidates() {
        assertEquals(
            RetroPlatformMatch.Identified(RetroPlatform.PLAYSTATION_1),
            RetroPlatformResolver.resolve("disc.iso", RetroPlatform.PLAYSTATION_1.id)
        )

        val invalid = RetroPlatformResolver.resolve("disc.iso", RetroPlatform.GAME_BOY.id)
        assertTrue(invalid is RetroPlatformMatch.NeedsSelection)
    }

    @Test
    fun unknownOrMissingExtensionsAreUnsupported() {
        assertEquals(
            RetroPlatformMatch.Unsupported,
            RetroPlatformResolver.resolve("game.unknown")
        )
        assertEquals(
            RetroPlatformMatch.Unsupported,
            RetroPlatformResolver.resolve("game")
        )
    }
}

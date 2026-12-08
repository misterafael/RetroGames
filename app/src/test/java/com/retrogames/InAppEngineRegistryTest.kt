package com.retrogames

import android.content.Context
import android.net.Uri
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class InAppEngineRegistryTest {

    private class FakeEngine(
        override val engineId: String,
        override val supportedPlatforms: Set<RetroPlatform>,
        override val licenseName: String = "MIT"
    ) : InAppEmulationEngine {
        override fun checkReadiness(context: Context) = EngineReadiness(true, "Pronto")

        override suspend fun launch(request: EmulationLaunchRequest): EngineLaunchResult =
            EngineLaunchResult.Started
    }

    @Before
    fun setUp() {
        InAppEngineRegistry.clearForTests()
    }

    @After
    fun tearDown() {
        InAppEngineRegistry.clearForTests()
    }

    @Test
    fun registryStartsEmptyAndDoesNotInventEngines() {
        assertNull(InAppEngineRegistry.engineFor(RetroPlatform.GAME_BOY))
        assertEquals(emptyList<FakeEngine>(), InAppEngineRegistry.registeredEngines())
    }

    @Test
    fun engineIsSelectedOnlyForPlatformsItDeclares() {
        val gameBoyEngine = FakeEngine(
            engineId = "sameboy",
            supportedPlatforms = setOf(
                RetroPlatform.GAME_BOY,
                RetroPlatform.GAME_BOY_COLOR
            )
        )
        InAppEngineRegistry.register(gameBoyEngine)

        assertSame(gameBoyEngine, InAppEngineRegistry.engineFor(RetroPlatform.GAME_BOY))
        assertSame(gameBoyEngine, InAppEngineRegistry.engineFor(RetroPlatform.GAME_BOY_COLOR))
        assertNull(InAppEngineRegistry.engineFor(RetroPlatform.GAME_BOY_ADVANCE))
    }

    @Test
    fun unregisterRemovesEngineFromSelection() {
        val engine = FakeEngine(
            engineId = "mgba",
            supportedPlatforms = setOf(RetroPlatform.GAME_BOY_ADVANCE)
        )
        InAppEngineRegistry.register(engine)

        InAppEngineRegistry.unregister("mgba")

        assertNull(InAppEngineRegistry.engineFor(RetroPlatform.GAME_BOY_ADVANCE))
        assertEquals(emptyList<FakeEngine>(), InAppEngineRegistry.registeredEngines())
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankEngineIdIsRejected() {
        InAppEngineRegistry.register(
            FakeEngine("", setOf(RetroPlatform.GAME_BOY))
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankLicenseIsRejected() {
        InAppEngineRegistry.register(
            FakeEngine("unlicensed", setOf(RetroPlatform.GAME_BOY), licenseName = " ")
        )
    }
}

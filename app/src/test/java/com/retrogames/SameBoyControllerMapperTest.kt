package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Test

class SameBoyControllerMapperTest {
    @Test
    fun mapsSharedDirectionsToSameBoyButtonIds() {
        assertEquals(
            setOf(0, 2),
            SameBoyControllerMapper.mapAxes(ControllerAxisState(x = 0.9f, y = -0.8f))
        )
        assertEquals(
            setOf(1, 3),
            SameBoyControllerMapper.mapAxes(ControllerAxisState(x = -0.9f, y = 0.8f))
        )
    }

    @Test
    fun ignoresStickDrift() {
        assertEquals(
            emptySet<Int>(),
            SameBoyControllerMapper.mapAxes(ControllerAxisState(x = 0.1f, y = -0.2f))
        )
    }

    @Test
    fun mapsDigitalHatUsingSharedDeadZoneRules() {
        assertEquals(
            setOf(0, 3),
            SameBoyControllerMapper.mapAxes(
                ControllerAxisState(x = -0.1f, y = 0.1f, hatX = 1f, hatY = 1f)
            )
        )
    }
}

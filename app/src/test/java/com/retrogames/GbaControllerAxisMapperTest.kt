package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Test

class GbaControllerAxisMapperTest {
    @Test
    fun mapsAnalogStickDirections() {
        assertEquals(
            setOf(GbaNative.BUTTON_LEFT, GbaNative.BUTTON_UP),
            GbaControllerAxisMapper.directions(x = -0.8f, y = -0.9f)
        )
        assertEquals(
            setOf(GbaNative.BUTTON_RIGHT, GbaNative.BUTTON_DOWN),
            GbaControllerAxisMapper.directions(x = 0.8f, y = 0.9f)
        )
    }

    @Test
    fun ignoresSmallAnalogDrift() {
        assertEquals(
            emptySet<Int>(),
            GbaControllerAxisMapper.directions(x = 0.2f, y = -0.3f)
        )
    }

    @Test
    fun digitalHatOverridesSmallerStickMovement() {
        assertEquals(
            setOf(GbaNative.BUTTON_RIGHT, GbaNative.BUTTON_DOWN),
            GbaControllerAxisMapper.directions(x = -0.1f, y = 0.1f, hatX = 1f, hatY = 1f)
        )
    }
}

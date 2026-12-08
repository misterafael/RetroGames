package com.retrogames

import org.junit.Assert.assertEquals
import org.junit.Test

class ControllerInputMapperTest {
    @Test
    fun mapsStickAndHatDirectionsToSharedButtons() {
        assertEquals(
            setOf(RetroGamepadButton.LEFT, RetroGamepadButton.UP),
            ControllerInputMapper.mapAxes(ControllerAxisState(x = -0.8f, y = -0.9f))
        )
        assertEquals(
            setOf(RetroGamepadButton.RIGHT, RetroGamepadButton.DOWN),
            ControllerInputMapper.mapAxes(ControllerAxisState(x = 0.8f, y = 0.9f))
        )
    }

    @Test
    fun rejectsAnalogDrift() {
        assertEquals(
            emptySet<RetroGamepadButton>(),
            ControllerInputMapper.mapAxes(ControllerAxisState(x = 0.2f, y = -0.3f))
        )
    }

    @Test
    fun mapsAnalogTriggersAndPedalsToShoulders() {
        assertEquals(
            setOf(RetroGamepadButton.LEFT_SHOULDER, RetroGamepadButton.RIGHT_SHOULDER),
            ControllerInputMapper.mapAxes(
                ControllerAxisState(leftTrigger = 0.8f, gas = 0.9f)
            )
        )
    }

    @Test
    fun digitalHatWinsWhenItsMagnitudeIsGreater() {
        assertEquals(
            setOf(RetroGamepadButton.RIGHT, RetroGamepadButton.DOWN),
            ControllerInputMapper.mapAxes(
                ControllerAxisState(x = -0.1f, y = 0.1f, hatX = 1f, hatY = 1f)
            )
        )
    }

    @Test
    fun triggerThresholdCanBeAdjusted() {
        assertEquals(
            emptySet<RetroGamepadButton>(),
            ControllerInputMapper.mapAxes(
                ControllerAxisState(leftTrigger = 0.6f),
                triggerThreshold = 0.7f
            )
        )
    }
}

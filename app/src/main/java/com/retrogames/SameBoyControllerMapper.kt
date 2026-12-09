package com.retrogames

/** Adapter from shared controller directions to SameBoy's native button IDs. */
internal object SameBoyControllerMapper {
    fun mapAxes(axes: ControllerAxisState, deadZone: Float = 0.35f): Set<Int> =
        ControllerInputMapper.mapAxes(axes, deadZone = deadZone).mapNotNullTo(mutableSetOf()) {
            when (it) {
                RetroGamepadButton.RIGHT -> 0
                RetroGamepadButton.LEFT -> 1
                RetroGamepadButton.UP -> 2
                RetroGamepadButton.DOWN -> 3
                else -> null
            }
        }
}

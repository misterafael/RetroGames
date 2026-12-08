package com.retrogames

/** GBA adapter for the shared, platform-neutral controller input mapper. */
internal object GbaControllerAxisMapper {
    private fun RetroGamepadButton.toGbaButton(): Int? = when (this) {
        RetroGamepadButton.LEFT -> GbaNative.BUTTON_LEFT
        RetroGamepadButton.RIGHT -> GbaNative.BUTTON_RIGHT
        RetroGamepadButton.UP -> GbaNative.BUTTON_UP
        RetroGamepadButton.DOWN -> GbaNative.BUTTON_DOWN
        RetroGamepadButton.LEFT_SHOULDER -> GbaNative.BUTTON_L
        RetroGamepadButton.RIGHT_SHOULDER -> GbaNative.BUTTON_R
        else -> null
    }

    fun buttons(
        leftTrigger: Float,
        rightTrigger: Float,
        brake: Float = 0f,
        gas: Float = 0f,
        threshold: Float = 0.55f
    ): Set<Int> = ControllerInputMapper.mapAxes(
        ControllerAxisState(
            leftTrigger = leftTrigger,
            rightTrigger = rightTrigger,
            brake = brake,
            gas = gas
        ),
        triggerThreshold = threshold
    ).mapNotNullTo(mutableSetOf()) { it.toGbaButton() }

    fun directions(
        x: Float,
        y: Float,
        hatX: Float = 0f,
        hatY: Float = 0f,
        deadZone: Float = 0.35f
    ): Set<Int> = ControllerInputMapper.mapAxes(
        ControllerAxisState(x = x, y = y, hatX = hatX, hatY = hatY),
        deadZone = deadZone
    ).mapNotNullTo(mutableSetOf()) { it.toGbaButton() }
}

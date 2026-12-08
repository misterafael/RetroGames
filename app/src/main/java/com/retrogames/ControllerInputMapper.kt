package com.retrogames

/**
 * Platform-neutral controls emitted by Android gamepads.
 * Emulator-specific adapters translate these values to each core's button IDs.
 */
internal enum class RetroGamepadButton {
    A, B, X, Y, START, SELECT,
    UP, DOWN, LEFT, RIGHT,
    LEFT_SHOULDER, RIGHT_SHOULDER,
    LEFT_STICK, RIGHT_STICK
}

/** Raw analog values from MotionEvent, normalized to the [-1, 1] range. */
internal data class ControllerAxisState(
    val x: Float = 0f,
    val y: Float = 0f,
    val hatX: Float = 0f,
    val hatY: Float = 0f,
    val leftTrigger: Float = 0f,
    val rightTrigger: Float = 0f,
    val brake: Float = 0f,
    val gas: Float = 0f
)

/**
 * Shared Android-controller axis mapper. It knows nothing about GBA or a
 * specific emulator, so future cores can reuse the same normalized input.
 */
internal object ControllerInputMapper {
    private const val DEFAULT_DEAD_ZONE = 0.35f
    private const val DEFAULT_TRIGGER_THRESHOLD = 0.55f

    fun mapAxes(
        axes: ControllerAxisState,
        deadZone: Float = DEFAULT_DEAD_ZONE,
        triggerThreshold: Float = DEFAULT_TRIGGER_THRESHOLD
    ): Set<RetroGamepadButton> {
        val directionThreshold = deadZone.coerceIn(0.05f, 0.95f)
        val triggerLimit = triggerThreshold.coerceIn(0.1f, 0.95f)
        val horizontal = if (kotlin.math.abs(axes.hatX) > kotlin.math.abs(axes.x)) axes.hatX else axes.x
        val vertical = if (kotlin.math.abs(axes.hatY) > kotlin.math.abs(axes.y)) axes.hatY else axes.y
        return mutableSetOf<RetroGamepadButton>().apply {
            if (horizontal <= -directionThreshold) add(RetroGamepadButton.LEFT)
            if (horizontal >= directionThreshold) add(RetroGamepadButton.RIGHT)
            if (vertical <= -directionThreshold) add(RetroGamepadButton.UP)
            if (vertical >= directionThreshold) add(RetroGamepadButton.DOWN)
            if (maxOf(axes.leftTrigger, axes.brake) >= triggerLimit) add(RetroGamepadButton.LEFT_SHOULDER)
            if (maxOf(axes.rightTrigger, axes.gas) >= triggerLimit) add(RetroGamepadButton.RIGHT_SHOULDER)
        }
    }
}

package com.retrogames

/**
 * Converts analog stick/hat values into the GBA's digital directional buttons.
 * A dead zone prevents drift from lightly resting analog sticks.
 */
internal object GbaControllerAxisMapper {
    private const val DEFAULT_DEAD_ZONE = 0.35f

    fun buttons(
        leftTrigger: Float,
        rightTrigger: Float,
        brake: Float = 0f,
        gas: Float = 0f,
        threshold: Float = 0.55f
    ): Set<Int> {
        val limit = threshold.coerceIn(0.1f, 0.95f)
        return buildSet {
            if (maxOf(leftTrigger, brake) >= limit) add(GbaNative.BUTTON_L)
            if (maxOf(rightTrigger, gas) >= limit) add(GbaNative.BUTTON_R)
        }
    }

    fun directions(
        x: Float,
        y: Float,
        hatX: Float = 0f,
        hatY: Float = 0f,
        deadZone: Float = DEFAULT_DEAD_ZONE
    ): Set<Int> {
        val threshold = deadZone.coerceIn(0.05f, 0.95f)
        val horizontal = if (kotlin.math.abs(hatX) > kotlin.math.abs(x)) hatX else x
        val vertical = if (kotlin.math.abs(hatY) > kotlin.math.abs(y)) hatY else y
        return buildSet {
            if (horizontal <= -threshold) add(GbaNative.BUTTON_LEFT)
            if (horizontal >= threshold) add(GbaNative.BUTTON_RIGHT)
            if (vertical <= -threshold) add(GbaNative.BUTTON_UP)
            if (vertical >= threshold) add(GbaNative.BUTTON_DOWN)
        }
    }
}

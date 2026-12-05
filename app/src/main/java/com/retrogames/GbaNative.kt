package com.retrogames

/**
 * Fronteira JNI do núcleo mGBA para Game Boy Advance.
 * A ROM é fornecida como bytes lidos pelo Storage Access Framework.
 */
class GbaNative {
    companion object {
        init {
            System.loadLibrary("retrogames_emulation")
        }

        const val BUTTON_A = 0
        const val BUTTON_B = 1
        const val BUTTON_SELECT = 2
        const val BUTTON_START = 3
        const val BUTTON_RIGHT = 4
        const val BUTTON_LEFT = 5
        const val BUTTON_UP = 6
        const val BUTTON_DOWN = 7
        const val BUTTON_R = 8
        const val BUTTON_L = 9
    }

    external fun nativeLoadGame(rom: ByteArray): Boolean
    external fun nativeRunFrame()
    external fun nativeCopyFrame(target: IntArray): Boolean
    external fun nativeReadAudio(target: ShortArray): Int
    external fun nativeGetAudioSampleRate(): Int
    external fun nativeGetFrameWidth(): Int
    external fun nativeGetFrameHeight(): Int
    external fun nativeSetButton(button: Int, pressed: Boolean)
    external fun nativeGetBatterySave(): ByteArray?
    external fun nativeLoadBatterySave(data: ByteArray): Boolean
    external fun nativeClose()
}

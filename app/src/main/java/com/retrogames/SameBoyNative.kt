package com.retrogames

/**
 * Fronteira JNI inicial para o núcleo SameBoy.
 *
 * A ROM deve ser lida pelo Storage Access Framework e entregue como bytes.
 * Esta classe não abre caminhos arbitrários nem modifica arquivos do usuário.
 */
class SameBoyNative {
    companion object {
        init {
            System.loadLibrary("retrogames_emulation")
        }
    }

    external fun nativeLoadGame(rom: ByteArray): Boolean
    external fun nativeRunFrame()
    external fun nativeGetFrame(): IntArray?
    external fun nativeCopyFrame(target: IntArray): Boolean
    external fun nativeGetFrameWidth(): Int
    external fun nativeGetFrameHeight(): Int
    external fun nativeSetButton(button: Int, pressed: Boolean)
    external fun nativeReadAudio(maxFrames: Int): ShortArray?
    external fun nativeGetBatterySave(): ByteArray?
    external fun nativeLoadBatterySave(data: ByteArray): Boolean
    external fun nativeClose()
}

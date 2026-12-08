package com.retrogames

/**
 * Garante uma única sessão nativa ativa por núcleo.
 *
 * Os bridges JNI SameBoy e mGBA mantêm estado global no processo; permitir
 * duas telas simultâneas do mesmo núcleo pode sobrescrever ou fechar a ROM
 * que está em execução. O proprietário precisa ser o mesmo objeto na liberação.
 */
object NativePlayerSessionCoordinator {
    private val owners = mutableMapOf<String, Any>()

    @Synchronized
    fun acquire(engineId: String, owner: Any): Boolean {
        require(engineId.isNotBlank()) { "O núcleo precisa de um identificador." }
        val current = owners[engineId]
        if (current != null) return current === owner
        owners[engineId] = owner
        return true
    }

    @Synchronized
    fun release(engineId: String, owner: Any) {
        if (owners[engineId] === owner) {
            owners.remove(engineId)
        }
    }

    @Synchronized
    fun isInUse(engineId: String): Boolean = owners.containsKey(engineId)

    @Synchronized
    fun clearForTests() {
        owners.clear()
    }
}

package com.retrogames

import android.os.Build

/**
 * Inventário central dos motores conhecidos pelo RetroGames.
 *
 * Este catálogo descreve o que existe no APK e o que ainda está em avaliação.
 * Um item "bundled" não é um pacote baixável; os motores nativos atuais são
 * compilados dentro da biblioteca do aplicativo. Nenhum binário remoto é aceito
 * sem manifesto assinado/verificável, checksum e revisão de licença.
 */
enum class CoreDelivery {
    BUNDLED_IN_APP,
    DOWNLOAD_NOT_APPROVED,
    BLOCKED_PENDING_LICENSE_REVIEW
}

data class CoreDescriptor(
    val id: String,
    val displayName: String,
    val license: String,
    val platforms: Set<RetroPlatform>,
    val supportedAbis: Set<String>,
    val delivery: CoreDelivery,
    val sourceRevision: String?,
    val notes: String
) {
    fun supportsDevice(abis: Set<String>): Boolean =
        supportedAbis.any { it in abis }

    /**
     * Um núcleo só aparece como disponível quando o binário está no APK,
     * a ABI é compatível e existe um motor registrado e pronto para executá-lo.
     * Estar listado no catálogo, isoladamente, nunca significa que é jogável.
     */
    fun isRuntimeAvailable(
        deviceAbis: Set<String>,
        registeredEngineIds: Set<String>,
        engineReady: Boolean
    ): Boolean =
        delivery == CoreDelivery.BUNDLED_IN_APP &&
            supportsDevice(deviceAbis) &&
            id in registeredEngineIds &&
            engineReady
}

data class CoreDiscoveryResult(
    val platform: RetroPlatform,
    val compatible: List<CoreDescriptor>,
    val unavailable: List<CoreDescriptor>,
    val registeredEngine: PlatformEngineStatus
)

/**
 * Catálogo conservador. Só motores já presentes no APK são considerados
 * disponíveis. Candidatos externos permanecem bloqueados até auditoria técnica
 * e de licença; não são baixados nem carregados dinamicamente.
 */
object AutomaticCoreCatalog {
    private val arm64 = setOf("arm64-v8a")

    private val entries = listOf(
        CoreDescriptor(
            id = "sameboy",
            displayName = "SameBoy",
            license = "MIT",
            platforms = setOf(RetroPlatform.GAME_BOY, RetroPlatform.GAME_BOY_COLOR),
            supportedAbis = arm64,
            delivery = CoreDelivery.BUNDLED_IN_APP,
            sourceRevision = "ea667ad79aa28409f034b1fd6da7304e1844750d",
            notes = "Código nativo incluído no APK; integração funcional ainda depende da validação completa."
        ),
        CoreDescriptor(
            id = "mgba",
            displayName = "mGBA",
            license = "MPL-2.0",
            platforms = setOf(RetroPlatform.GAME_BOY_ADVANCE),
            supportedAbis = arm64,
            delivery = CoreDelivery.BUNDLED_IN_APP,
            sourceRevision = "134f58970928c8459f628e931f8ce00e70c4912f",
            notes = "Código nativo incluído no APK; revisar obrigações MPL e validar execução/saves."
        ),
        CoreDescriptor(
            id = "dgen",
            displayName = "DGen",
            license = "Não confirmada no commit Android",
            platforms = setOf(RetroPlatform.MEGA_DRIVE),
            supportedAbis = arm64,
            delivery = CoreDelivery.DOWNLOAD_NOT_APPROVED,
            sourceRevision = null,
            notes = "Candidato de pesquisa; não instalar até confirmar licença, port Android e testes."
        ),
        CoreDescriptor(
            id = "smsplusgx",
            displayName = "SMS Plus GX",
            license = "GPL-2.0",
            platforms = setOf(RetroPlatform.MASTER_SYSTEM, RetroPlatform.GAME_GEAR),
            supportedAbis = arm64,
            delivery = CoreDelivery.BLOCKED_PENDING_LICENSE_REVIEW,
            sourceRevision = null,
            notes = "Bloqueado pela política de licença atual do aplicativo."
        ),
        CoreDescriptor(
            id = "melonds",
            displayName = "melonDS",
            license = "GPL-3.0-or-later",
            platforms = setOf(RetroPlatform.NINTENDO_DS),
            supportedAbis = arm64,
            delivery = CoreDelivery.BLOCKED_PENDING_LICENSE_REVIEW,
            sourceRevision = null,
            notes = "Bloqueado pela política de licença atual do aplicativo."
        )
    )

    fun all(): List<CoreDescriptor> = entries.toList()

    fun discover(
        context: android.content.Context,
        platform: RetroPlatform,
        deviceAbis: Set<String> = Build.SUPPORTED_ABIS?.toSet().orEmpty()
    ): CoreDiscoveryResult {
        val matching = entries.filter { platform in it.platforms }
        val engineStatus = InAppEngineRegistry.statusFor(context, platform)
        val registeredIds = engineStatus.engineId?.let(::setOf).orEmpty()
        val compatible = matching.filter { descriptor ->
            descriptor.isRuntimeAvailable(
                deviceAbis = deviceAbis,
                registeredEngineIds = registeredIds,
                engineReady = engineStatus.readiness.ready
            )
        }
        val unavailable = matching.filter { it !in compatible }
        return CoreDiscoveryResult(
            platform = platform,
            compatible = compatible,
            unavailable = unavailable,
            registeredEngine = engineStatus
        )
    }
}

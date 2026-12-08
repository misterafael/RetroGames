package com.retrogames

import android.content.Context
import android.net.Uri

/**
 * Catálogo de destino da emulação interna do RetroGames.
 *
 * A presença de um sistema neste catálogo NÃO significa que já exista um núcleo
 * instalado ou que todos os jogos sejam compatíveis. Um sistema só pode ser
 * executado quando um InAppEmulationEngine licenciado e testado for registrado.
 */
enum class RetroPlatform(
    val id: String,
    val displayName: String,
    val family: String,
    val extensions: Set<String> = emptySet()
) {
    ARCADE_MAME("arcade_mame", "Arcade / MAME", "Arcade", setOf("zip", "7z")),
    ARCADE_FBNEO("arcade_fbneo", "Arcade / FinalBurn Neo", "Arcade", setOf("zip", "7z")),

    ATARI_2600("atari_2600", "Atari 2600", "Atari", setOf("a26", "bin", "rom")),
    ATARI_5200("atari_5200", "Atari 5200", "Atari", setOf("a52", "bin", "rom")),
    ATARI_7800("atari_7800", "Atari 7800", "Atari", setOf("a78", "bin")),
    ATARI_LYNX("atari_lynx", "Atari Lynx", "Atari", setOf("lnx")),
    ATARI_JAGUAR("atari_jaguar", "Atari Jaguar", "Atari", setOf("j64", "jag", "rom")),

    NES("nes", "Nintendo Entertainment System", "Nintendo", setOf("nes", "fds")),
    SNES("snes", "Super Nintendo", "Nintendo", setOf("sfc", "smc")),
    GAME_BOY("game_boy", "Game Boy", "Nintendo", setOf("gb")),
    GAME_BOY_COLOR("game_boy_color", "Game Boy Color", "Nintendo", setOf("gbc")),
    GAME_BOY_ADVANCE("game_boy_advance", "Game Boy Advance", "Nintendo", setOf("gba")),
    NINTENDO_64("nintendo_64", "Nintendo 64", "Nintendo", setOf("n64", "z64", "v64")),
    NINTENDO_DS("nintendo_ds", "Nintendo DS", "Nintendo", setOf("nds")),
    NINTENDO_3DS("nintendo_3ds", "Nintendo 3DS", "Nintendo", setOf("3ds", "cia", "3dsx")),
    GAMECUBE("gamecube", "Nintendo GameCube", "Nintendo", setOf("iso", "gcm", "rvz", "ciso")),
    WII("wii", "Nintendo Wii", "Nintendo", setOf("iso", "wbfs", "rvz")),

    MASTER_SYSTEM("master_system", "Sega Master System", "Sega", setOf("sms")),
    GAME_GEAR("game_gear", "Sega Game Gear", "Sega", setOf("gg")),
    MEGA_DRIVE("mega_drive", "Sega Mega Drive / Genesis", "Sega", setOf("md", "gen", "bin")),
    SEGA_32X("sega_32x", "Sega 32X", "Sega", setOf("32x", "bin")),
    SEGA_CD("sega_cd", "Sega CD / Mega-CD", "Sega", setOf("cue", "iso", "chd")),
    SATURN("saturn", "Sega Saturn", "Sega", setOf("cue", "iso", "chd")),
    DREAMCAST("dreamcast", "Sega Dreamcast", "Sega", setOf("cdi", "gdi", "chd")),

    PLAYSTATION_1("playstation_1", "PlayStation 1", "Sony", setOf("cue", "iso", "chd", "pbp", "bin")),
    PLAYSTATION_2("playstation_2", "PlayStation 2", "Sony", setOf("iso", "chd", "cso", "bin")),
    PLAYSTATION_3("playstation_3", "PlayStation 3", "Sony", setOf("pkg", "iso", "rap")),
    PLAYSTATION_4("playstation_4", "PlayStation 4", "Sony", setOf("pkg")),
    PSP("psp", "PlayStation Portable", "Sony", setOf("iso", "cso", "pbp")),
    PS_VITA("ps_vita", "PlayStation Vita", "Sony", setOf("vpk")),

    XBOX("xbox", "Xbox", "Microsoft", setOf("iso", "xiso")),
    XBOX_360("xbox_360", "Xbox 360", "Microsoft", setOf("iso", "xex")),

    NEO_GEO("neo_geo", "Neo Geo", "Arcade", setOf("zip")),
    PC_ENGINE("pc_engine", "PC Engine / TurboGrafx-16", "Outros", setOf("pce", "cue", "chd")),
    WONDERSWAN("wonderswan", "WonderSwan", "Outros", setOf("ws")),
    WONDERSWAN_COLOR("wonderswan_color", "WonderSwan Color", "Outros", setOf("wsc")),
    MSX("msx", "MSX / MSX2", "Computadores", setOf("rom", "mx1", "mx2", "dsk")),
    COMMODORE_64("commodore_64", "Commodore 64", "Computadores", setOf("d64", "t64", "tap", "crt")),
    AMIGA("amiga", "Commodore Amiga", "Computadores", setOf("adf", "hdf", "lha")),
    DOS("dos", "MS-DOS / PC clássico", "Computadores", setOf("exe", "com", "bat", "img"));

    companion object {
        private val byId = entries.associateBy { it.id }

        fun fromId(id: String): RetroPlatform? = byId[id]

        fun matchingExtension(extension: String): List<RetroPlatform> {
            val normalized = extension.removePrefix(".").lowercase()
            return entries.filter { normalized in it.extensions }
        }
    }
}

/** Localizações persistentes já escolhidas pelo usuário no RetroGames. */
data class EmulationStorageLocations(
    val gameUri: Uri,
    val savesUri: Uri?,
    val coresUri: Uri?,
    val configurationsUri: Uri?,
    val auxiliaryFilesUri: Uri?
)

/** Pedido padronizado enviado pelo app a um motor interno. */
data class EmulationLaunchRequest(
    val context: Context,
    val platform: RetroPlatform,
    val gameUri: Uri,
    val fileName: String,
    val storage: EmulationStorageLocations
)

/** Estado de prontidão informado pelo motor; não confundir catálogo com suporte real. */
data class EngineReadiness(
    val ready: Boolean,
    val message: String
)

/**
 * Contrato para motores integrados. Cada implementação deve declarar sua licença,
 * plataformas reais, compatibilidade do aparelho e tratamento de saves/controles.
 */
interface InAppEmulationEngine {
    val engineId: String
    val licenseName: String
    val supportedPlatforms: Set<RetroPlatform>

    fun checkReadiness(context: Context): EngineReadiness

    suspend fun launch(request: EmulationLaunchRequest): EngineLaunchResult
}

sealed interface EngineLaunchResult {
    /** A tela Compose correspondente deve assumir a sessão de jogo. */
    data object RequiresPlayerRoute : EngineLaunchResult
    data object Started : EngineLaunchResult
    data class NotReady(val reason: String) : EngineLaunchResult
    data class Failed(val reason: String) : EngineLaunchResult
}

/**
 * Registro de motores internos. Nenhum motor é registrado automaticamente:
 * a integração só ocorre após revisão de licença e testes no Android.
 */
object InAppEngineRegistry {
    private val engines = linkedMapOf<String, InAppEmulationEngine>()

    @Synchronized
    fun register(engine: InAppEmulationEngine) {
        require(engine.engineId.isNotBlank()) { "O motor precisa de um identificador." }
        require(engine.licenseName.isNotBlank()) { "A licença do motor precisa ser declarada." }
        require(engine.supportedPlatforms.isNotEmpty()) {
            "O motor precisa declarar ao menos uma plataforma compatível."
        }

        val conflictingEngine = engines.values.firstOrNull { existing ->
            existing.engineId != engine.engineId &&
                existing.supportedPlatforms.any { it in engine.supportedPlatforms }
        }
        require(conflictingEngine == null) {
            "A plataforma já está vinculada ao motor ${conflictingEngine?.engineId}; " +
                "não é seguro escolher outro núcleo automaticamente."
        }

        // Substituir o mesmo ID continua permitido para atualização controlada.
        engines[engine.engineId] = engine
    }

    @Synchronized
    fun unregister(engineId: String) {
        engines.remove(engineId)
    }

    @Synchronized
    fun engineFor(platform: RetroPlatform): InAppEmulationEngine? =
        engines.values.firstOrNull { platform in it.supportedPlatforms }

    @Synchronized
    fun registeredEngines(): List<InAppEmulationEngine> = engines.values.toList()

    @Synchronized
    fun clearForTests() {
        engines.clear()
    }
}

/**
 * Resultado seguro da identificação de plataforma pelo arquivo.
 * Extensões compartilhadas (por exemplo .bin, .iso, .cue e .zip) nunca
 * escolhem um núcleo arbitrariamente: exigem seleção explícita do usuário.
 */
sealed interface RetroPlatformMatch {
    data class Identified(val platform: RetroPlatform) : RetroPlatformMatch
    data class NeedsSelection(val candidates: List<RetroPlatform>) : RetroPlatformMatch
    data object Unsupported : RetroPlatformMatch
}

object RetroPlatformResolver {
    fun resolve(
        fileName: String,
        selectedPlatformId: String? = null
    ): RetroPlatformMatch {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension.isBlank()) return RetroPlatformMatch.Unsupported

        val candidates = RetroPlatform.matchingExtension(extension)
        if (selectedPlatformId != null) {
            val selected = RetroPlatform.fromId(selectedPlatformId)
                ?: return RetroPlatformMatch.NeedsSelection(candidates)
            return if (selected in candidates) {
                RetroPlatformMatch.Identified(selected)
            } else {
                RetroPlatformMatch.NeedsSelection(candidates)
            }
        }

        return when (candidates.size) {
            0 -> RetroPlatformMatch.Unsupported
            1 -> RetroPlatformMatch.Identified(candidates.single())
            else -> RetroPlatformMatch.NeedsSelection(candidates)
        }
    }
}

/** Resumo consultável pela interface sem confundir catálogo com núcleo instalado. */
data class PlatformEngineStatus(
    val platform: RetroPlatform,
    val engineId: String?,
    val licenseName: String?,
    val readiness: EngineReadiness
)

fun InAppEngineRegistry.statusFor(
    context: Context,
    platform: RetroPlatform
): PlatformEngineStatus {
    val engine = engineFor(platform)
        ?: return PlatformEngineStatus(
            platform = platform,
            engineId = null,
            licenseName = null,
            readiness = EngineReadiness(
                ready = false,
                message = "Núcleo interno ainda não integrado."
            )
        )
    val readiness = runCatching { engine.checkReadiness(context) }
        .getOrElse {
            EngineReadiness(
                ready = false,
                message = it.message ?: "Não foi possível verificar o núcleo."
            )
        }
    return PlatformEngineStatus(
        platform = platform,
        engineId = engine.engineId,
        licenseName = engine.licenseName,
        readiness = readiness
    )
}


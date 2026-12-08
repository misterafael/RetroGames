package com.retrogames

import android.content.Context
import android.os.Build

/** Rotas dos motores que já possuem tela de execução integrada ao aplicativo. */
sealed interface InAppPlayerRoute {
    data object SameBoy : InAppPlayerRoute
    data object Gba : InAppPlayerRoute
    data class ChoosePlatform(val candidates: List<RetroPlatform>) : InAppPlayerRoute
    data class Unsupported(val platform: RetroPlatform?, val reason: String? = null) : InAppPlayerRoute
}

object InAppPlayerRouteResolver {
    /**
     * Resolve a rota somente depois de consultar o catálogo/runtime.
     * A extensão identifica o sistema, mas o catálogo também exige motor
     * registrado, pronto e compatível com a ABI do dispositivo.
     */
    fun resolve(
        context: Context,
        fileName: String,
        selectedPlatformId: String? = null,
        deviceAbis: Set<String> = Build.SUPPORTED_ABIS?.toSet().orEmpty()
    ): InAppPlayerRoute = when (
        val match = RetroPlatformResolver.resolve(fileName, selectedPlatformId)
    ) {
        is RetroPlatformMatch.Identified -> {
            val discovery = AutomaticCoreCatalog.discover(context, match.platform, deviceAbis)
            val readyCoreIds = discovery.compatible.map { it.id }.toSet()
            when {
                match.platform in setOf(RetroPlatform.GAME_BOY, RetroPlatform.GAME_BOY_COLOR) &&
                    "sameboy" in readyCoreIds -> InAppPlayerRoute.SameBoy
                match.platform == RetroPlatform.GAME_BOY_ADVANCE && "mgba" in readyCoreIds ->
                    InAppPlayerRoute.Gba
                else -> InAppPlayerRoute.Unsupported(
                    match.platform,
                    discovery.registeredEngine.readiness.message
                )
            }
        }
        is RetroPlatformMatch.NeedsSelection -> InAppPlayerRoute.ChoosePlatform(match.candidates)
        RetroPlatformMatch.Unsupported -> InAppPlayerRoute.Unsupported(null, "Formato de jogo não reconhecido.")
    }
}

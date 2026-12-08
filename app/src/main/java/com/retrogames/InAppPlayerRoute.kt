package com.retrogames

import android.content.Context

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
     * A extensão do arquivo identifica o sistema, mas não basta para declarar
     * o núcleo disponível: o catálogo exige motor registrado e pronto.
     */
    fun resolve(
        context: Context,
        fileName: String,
        selectedPlatformId: String? = null
    ): InAppPlayerRoute = when (
        val match = RetroPlatformResolver.resolve(fileName, selectedPlatformId)
    ) {
        is RetroPlatformMatch.Identified -> {
            val discovery = AutomaticCoreCatalog.discover(context, match.platform)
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

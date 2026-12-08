package com.retrogames

/** Rotas dos motores que já possuem tela de execução integrada ao aplicativo. */
sealed interface InAppPlayerRoute {
    data object SameBoy : InAppPlayerRoute
    data object Gba : InAppPlayerRoute
    data class ChoosePlatform(val candidates: List<RetroPlatform>) : InAppPlayerRoute
    data class Unsupported(val platform: RetroPlatform?) : InAppPlayerRoute
}

object InAppPlayerRouteResolver {
    fun resolve(fileName: String, selectedPlatformId: String? = null): InAppPlayerRoute =
        when (val match = RetroPlatformResolver.resolve(fileName, selectedPlatformId)) {
            is RetroPlatformMatch.Identified -> when (match.platform) {
                RetroPlatform.GAME_BOY, RetroPlatform.GAME_BOY_COLOR -> InAppPlayerRoute.SameBoy
                RetroPlatform.GAME_BOY_ADVANCE -> InAppPlayerRoute.Gba
                else -> InAppPlayerRoute.Unsupported(match.platform)
            }
            is RetroPlatformMatch.NeedsSelection -> InAppPlayerRoute.ChoosePlatform(match.candidates)
            RetroPlatformMatch.Unsupported -> InAppPlayerRoute.Unsupported(null)
        }
}

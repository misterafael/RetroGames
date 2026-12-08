package com.retrogames

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Registra somente os motores que possuem biblioteca nativa dentro deste APK.
 * A abertura da sessão continua nas telas Compose já existentes, evitando
 * criar uma segunda sessão JNI paralela ao player.
 */
object BuiltInEngineRegistration {
    private const val LIBRARY_NAME = "libretrogames_emulation.so"
    private val requiredAbi = setOf("arm64-v8a")

    @Synchronized
    fun register(context: Context) {
        InAppEngineRegistry.register(SameBoyInAppEngine())
        InAppEngineRegistry.register(MgbaInAppEngine())
    }

    private fun nativeLibraryReady(context: Context): EngineReadiness {
        val supported = Build.SUPPORTED_ABIS.toSet()
        if (requiredAbi.none { it in supported }) {
            return EngineReadiness(false, "Este APK requer um aparelho arm64-v8a.")
        }
        val library = File(context.applicationInfo.nativeLibraryDir, LIBRARY_NAME)
        if (!library.isFile || !library.canRead()) {
            return EngineReadiness(false, "Biblioteca nativa do RetroGames não encontrada no APK.")
        }
        return EngineReadiness(true, "Biblioteca nativa presente e ABI compatível.")
    }

    private class SameBoyInAppEngine : InAppEmulationEngine {
        override val engineId = "sameboy"
        override val licenseName = "MIT"
        override val supportedPlatforms = setOf(
            RetroPlatform.GAME_BOY,
            RetroPlatform.GAME_BOY_COLOR
        )

        override fun checkReadiness(context: Context): EngineReadiness {
            val library = nativeLibraryReady(context)
            if (!library.ready) return library
            return runCatching {
                SameBoyNative().nativeClose()
                EngineReadiness(true, "SameBoy JNI carregado; player Game Boy pronto para abrir.")
            }.getOrElse {
                EngineReadiness(false, "Falha ao carregar a interface JNI do SameBoy.")
            }
        }

        override suspend fun launch(request: EmulationLaunchRequest): EngineLaunchResult {
            if (request.platform !in supportedPlatforms) {
                return EngineLaunchResult.NotReady("SameBoy não atende à plataforma selecionada.")
            }
            val readiness = checkReadiness(request.context)
            return if (readiness.ready) EngineLaunchResult.RequiresPlayerRoute
            else EngineLaunchResult.NotReady(readiness.message)
        }
    }

    private class MgbaInAppEngine : InAppEmulationEngine {
        override val engineId = "mgba"
        override val licenseName = "MPL-2.0"
        override val supportedPlatforms = setOf(RetroPlatform.GAME_BOY_ADVANCE)

        override fun checkReadiness(context: Context): EngineReadiness {
            val library = nativeLibraryReady(context)
            if (!library.ready) return library
            return runCatching {
                GbaNative().nativeClose()
                EngineReadiness(true, "mGBA JNI carregado; player GBA pronto para abrir.")
            }.getOrElse {
                EngineReadiness(false, "Falha ao carregar a interface JNI do mGBA.")
            }
        }

        override suspend fun launch(request: EmulationLaunchRequest): EngineLaunchResult {
            if (request.platform !in supportedPlatforms) {
                return EngineLaunchResult.NotReady("mGBA não atende à plataforma selecionada.")
            }
            val readiness = checkReadiness(request.context)
            return if (readiness.ready) EngineLaunchResult.RequiresPlayerRoute
            else EngineLaunchResult.NotReady(readiness.message)
        }
    }
}

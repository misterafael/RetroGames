package com.retrogames

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Catálogo neutro de plataformas; o usuário informa o pacote do emulador que já possui. */
data class EmulatorPlatform(val key: String, val title: String, val description: String)

object EmulatorManager {
    val platforms = listOf(
        EmulatorPlatform("nes", "Nintendo / NES", "Jogos .nes e .fds"),
        EmulatorPlatform("snes", "Super Nintendo", "Jogos .sfc e .smc"),
        EmulatorPlatform("gameboy", "Game Boy / Color", "Jogos .gb e .gbc"),
        EmulatorPlatform("gba", "Game Boy Advance", "Jogos .gba"),
        EmulatorPlatform("megadrive", "Mega Drive", "Jogos .md e .gen"),
        EmulatorPlatform("n64", "Nintendo 64", "Jogos .n64, .z64 e .v64"),
        EmulatorPlatform("nds", "Nintendo DS", "Jogos .nds"),
        EmulatorPlatform("3ds", "Nintendo 3DS", "Jogos .3ds"),
        EmulatorPlatform("playstation", "PlayStation e discos", "Imagens .iso, .cue, .chd, .cso e .pbp"),
        EmulatorPlatform("arcade", "Arcade / Outros", "Outros formatos compatíveis")
    )

    private fun preferenceKey(platformKey: String) = "emulator_package_$platformKey"

    fun packageFor(context: Context, platformKey: String): String =
        context.getSharedPreferences("retrogames_emulators", Context.MODE_PRIVATE)
            .getString(preferenceKey(platformKey), "").orEmpty()

    fun savePackage(context: Context, platformKey: String, packageName: String) {
        context.getSharedPreferences("retrogames_emulators", Context.MODE_PRIVATE)
            .edit().putString(preferenceKey(platformKey), packageName.trim()).apply()
    }

    fun platformKeyFor(system: String): String = when (system) {
        "Nintendo / NES" -> "nes"
        "Super Nintendo" -> "snes"
        "Game Boy" -> "gameboy"
        "Game Boy Advance" -> "gba"
        "Mega Drive" -> "megadrive"
        "Nintendo 64" -> "n64"
        "Nintendo DS" -> "nds"
        "Nintendo 3DS" -> "3ds"
        "PlayStation e discos" -> "playstation"
        else -> "arcade"
    }

    fun openGame(context: Context, uri: Uri, fileName: String, system: String): Boolean {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val mime = when (extension) {
            "zip" -> "application/zip"
            "iso" -> "application/x-iso9660-image"
            else -> "application/octet-stream"
        }
        val baseIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val preferredPackage = packageFor(context, platformKeyFor(system))
        if (preferredPackage.isNotBlank()) {
            val targeted = Intent(baseIntent).setPackage(preferredPackage)
            try {
                context.startActivity(targeted)
                return true
            } catch (_: Exception) {
                // Preferência inválida ou aplicativo indisponível: abre o seletor padrão.
            }
        }
        return try {
            context.startActivity(Intent.createChooser(baseIntent, "Abrir $fileName com"))
            true
        } catch (_: Exception) {
            false
        }
    }
}

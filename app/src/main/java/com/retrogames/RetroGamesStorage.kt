package com.retrogames

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * Centraliza os locais escolhidos na configuração inicial.
 * Jogos e arquivos dos emuladores usam destinos independentes.
 */
object RetroGamesStorage {
    private const val PREFS = "retrogames_storage"
    private const val CORES_LOCATION = "core_location"
    private const val GAMES_LOCATION = "games_location"
    private const val INTERNAL = "internal"

    fun gamesTreeUri(context: Context): Uri? =
        storedTreeUri(context, GAMES_LOCATION)

    fun emulatorFilesTreeUri(context: Context): Uri? =
        storedTreeUri(context, CORES_LOCATION)

    fun internalGamesDirectory(context: Context): File? {
        if (storedLocation(context, GAMES_LOCATION) != INTERNAL) return null
        return File(context.filesDir, "games").apply { mkdirs() }
    }

    fun internalCoresDirectory(context: Context): File? {
        if (storedLocation(context, CORES_LOCATION) != INTERNAL) return null
        return File(context.filesDir, "emulator/cores").apply { mkdirs() }
    }

    fun internalConfigurationDirectory(context: Context): File? {
        if (storedLocation(context, CORES_LOCATION) != INTERNAL) return null
        return File(context.filesDir, "emulator/config").apply { mkdirs() }
    }

    private fun storedTreeUri(context: Context, key: String): Uri? {
        val value = storedLocation(context, key)
        return if (value.isNotBlank() && value != INTERNAL) Uri.parse(value) else null
    }

    private fun storedLocation(context: Context, key: String): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, "")
            .orEmpty()
}

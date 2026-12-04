package com.retrogames
import android.content.Context
import android.net.Uri
import java.io.File

/** Destinos independentes para jogos, saves, núcleos, emuladores e configurações. */
object RetroGamesStorage {
    private const val PREFS = "retrogames_storage"
    private const val INTERNAL = "internal"
    fun gamesTreeUri(context: Context): Uri? = storedTreeUri(context, "games_location")
    fun savesTreeUri(context: Context): Uri? = storedTreeUri(context, "saves_location")
    fun coresTreeUri(context: Context): Uri? = storedTreeUri(context, "core_location")
    fun emulatorsTreeUri(context: Context): Uri? = storedTreeUri(context, "emulators_location")
    fun configurationsTreeUri(context: Context): Uri? = storedTreeUri(context, "config_location")
    fun auxiliaryFilesTreeUri(context: Context): Uri? = storedTreeUri(context, "auxiliary_location")
    fun internalGamesDirectory(context: Context): File? = internalDirectory(context, "games_location", "games")
    fun internalSavesDirectory(context: Context): File? = internalDirectory(context, "saves_location", "saves")
    fun internalCoresDirectory(context: Context): File? = internalDirectory(context, "core_location", "emulator/cores")
    fun internalEmulatorsDirectory(context: Context): File? = internalDirectory(context, "emulators_location", "emulators")
    fun internalConfigurationsDirectory(context: Context): File? = internalDirectory(context, "config_location", "emulator/config")
    fun internalAuxiliaryFilesDirectory(context: Context): File? = internalDirectory(context, "auxiliary_location", "auxiliary")
    private fun internalDirectory(context: Context, key: String, path: String): File? {
        if (storedLocation(context, key) != INTERNAL) return null
        return File(context.filesDir, path).apply { mkdirs() }
    }
    private fun storedTreeUri(context: Context, key: String): Uri? {
        val value = storedLocation(context, key)
        return if (value.isNotBlank() && value != INTERNAL) Uri.parse(value) else null
    }
    private fun storedLocation(context: Context, key: String): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "").orEmpty()
}

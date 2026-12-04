package com.retrogames
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StoredFile(val name: String, val sizeBytes: Long, val source: String, val uri: Uri)

/** Destinos independentes para cada categoria de arquivo do RetroGames. */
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
    /** Lista arquivos do destino escolhido, em memória interna ou pasta SAF. */
    fun listFiles(context: Context, key: String, maxDepth: Int = 5): List<StoredFile> {
        val result = mutableListOf<StoredFile>()
        val internalPath = when (key) {
            "games_location" -> "games"
            "saves_location" -> "saves"
            "core_location" -> "emulator/cores"
            "emulators_location" -> "emulators"
            "config_location" -> "emulator/config"
            "auxiliary_location" -> "auxiliary"
            else -> return emptyList()
        }
        internalDirectory(context, key, internalPath)?.walkTopDown()
            ?.maxDepth(maxDepth + 1)?.filter { file -> file.isFile && (key != "saves_location" || !file.relativeTo(File(context.filesDir, internalPath)).path.startsWith("Backups" + File.separator)) }
            ?.forEach { file -> runCatching { FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file) }.getOrNull()?.let { result += StoredFile(file.name, file.length(), "Memória interna", it) } }
        storedTreeUri(context, key)?.let { uri ->
            val root = DocumentFile.fromTreeUri(context, uri)
            fun scan(folder: DocumentFile, depth: Int) {
                if (depth > maxDepth) return
                folder.listFiles().forEach { file ->
                    if (file.isDirectory) {
                        if (key != "saves_location" || file.name != "Backups") scan(file, depth + 1)
                    } else file.name?.let { result += StoredFile(it, file.length(), "Pasta selecionada", file.uri) }
                }
            }
            if (root != null && root.isDirectory) runCatching { scan(root, 0) }
        }
        return result.sortedBy { it.name.lowercase() }
    }
    /** Cria uma cópia de segurança dos saves no próprio destino configurado. */
    fun createSavesBackup(context: Context): Int {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var copied = 0
        val internal = internalSavesDirectory(context)
        if (internal != null) {
            val backupRoot = File(internal, "Backups/$stamp")
            internal.walkTopDown().filter { it.isFile && !it.relativeTo(internal).path.startsWith("Backups${File.separator}") }.forEach { source ->
                val relative = source.relativeTo(internal)
                val target = File(backupRoot, relative.path)
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                copied++
            }
        }
        storedTreeUri(context, "saves_location")?.let { treeUri ->
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root != null && root.isDirectory) {
                val backupRoot = root.findFile("Backups")?.takeIf { it.isDirectory } ?: root.createDirectory("Backups")
                val targetRoot = backupRoot?.createDirectory(stamp)
                if (targetRoot != null) {
                    fun copyFolder(source: DocumentFile, target: DocumentFile) {
                        source.listFiles().forEach { item ->
                            if (item.name == "Backups") return@forEach
                            if (item.isDirectory) {
                                val child = item.name?.let { target.createDirectory(it) }
                                if (child != null) copyFolder(item, child)
                            } else if (item.isFile) {
                                val name = item.name ?: return@forEach
                                val output = target.createFile("application/octet-stream", name) ?: return@forEach
                                val success = runCatching {
                                    context.contentResolver.openInputStream(item.uri)?.use { input ->
                                        context.contentResolver.openOutputStream(output.uri)?.use { out -> input.copyTo(out) }
                                    } ?: error("Não foi possível abrir o arquivo")
                                }.isSuccess
                                if (success) copied++ else output.delete()
                            }
                        }
                    }
                    runCatching { copyFolder(root, targetRoot) }
                }
            }
        }
        return copied
    }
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

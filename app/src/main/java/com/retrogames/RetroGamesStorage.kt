package com.retrogames

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StoredFile(val name: String, val sizeBytes: Long, val source: String, val uri: Uri)

/** Um único dispositivo de destino, organizado em subpastas criadas automaticamente. */
object RetroGamesStorage {
    private const val PREFS = "retrogames_storage"
    private const val INTERNAL = "internal"
    private const val VOLUME_PREFIX = "volume:"
    private const val ROOT_FOLDER = "RetroGames"

    private val folders = linkedMapOf(
        "games_location" to "Jogos",
        "saves_location" to "Saves",
        "emulators_location" to "Emuladores",
        "core_location" to "Nucleos",
        "config_location" to "Configuracoes",
        "auxiliary_location" to "Arquivos auxiliares"
    )

    /**
     * Cria e valida toda a estrutura antes de considerar o armazenamento configurado.
     * Retorna false se qualquer pasta não puder ser criada ou acessada.
     */
    fun initialize(context: Context): Boolean = runCatching {
        if (isDirectStorage(selectedLocation(context))) {
            folders.keys.forEach { key ->
                val directory = internalDirectory(context, key)
                    ?: error("Não foi possível criar a pasta ${folders[key]}.")
                check(directory.isDirectory) { "A pasta ${folders[key]} não foi criada." }
            }
        } else {
            val selected = selectedLocation(context)
            check(selected.isNotBlank()) { "Nenhum armazenamento foi selecionado." }
            val treeUri = Uri.parse(selected)
            val hasWritePermission = context.contentResolver.persistedUriPermissions.any {
                it.uri == treeUri && it.isWritePermission
            }
            check(hasWritePermission) { "A autorização de gravação do armazenamento não foi concedida." }
            folders.keys.forEach { key ->
                val directory = categoryDirectory(context, key)
                    ?: error("Não foi possível criar a pasta ${folders[key]} no armazenamento escolhido.")
                check(directory.isDirectory) {
                    "A pasta ${folders[key]} não pôde ser confirmada."
                }
            }
        }
        true
    }.getOrDefault(false)

    fun gamesTreeUri(context: Context): Uri? = storedTreeUri(context, "games_location")
    fun savesTreeUri(context: Context): Uri? = storedTreeUri(context, "saves_location")
    fun coresTreeUri(context: Context): Uri? = storedTreeUri(context, "core_location")
    fun emulatorsTreeUri(context: Context): Uri? = storedTreeUri(context, "emulators_location")
    fun configurationsTreeUri(context: Context): Uri? = storedTreeUri(context, "config_location")
    fun auxiliaryFilesTreeUri(context: Context): Uri? = storedTreeUri(context, "auxiliary_location")

    fun internalGamesDirectory(context: Context): File? = internalDirectory(context, "games_location")
    fun internalSavesDirectory(context: Context): File? = internalDirectory(context, "saves_location")
    fun internalCoresDirectory(context: Context): File? = internalDirectory(context, "core_location")
    fun internalEmulatorsDirectory(context: Context): File? = internalDirectory(context, "emulators_location")
    fun internalConfigurationsDirectory(context: Context): File? = internalDirectory(context, "config_location")
    fun internalAuxiliaryFilesDirectory(context: Context): File? = internalDirectory(context, "auxiliary_location")

    /** Importa uma partida selecionada pelo usuário diretamente para a pasta Saves. */
    fun importSave(context: Context, sourceUri: Uri): String? {
        val name = queryDisplayName(context, sourceUri) ?: return null
        val extension = name.substringAfterLast('.', "").lowercase()
        val allowed = setOf("sav", "srm", "state", "state1", "state2", "mcr", "mcd", "eep", "fla", "nv")
        if (extension !in allowed) return null
        return runCatching {
            if (isDirectStorage(selectedLocation(context))) {
                val directory = internalDirectory(context, "saves_location") ?: return null
                val target = uniqueFile(directory, name)
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: return null
                target.name
            } else {
                val folder = categoryDirectory(context, "saves_location") ?: return null
                val targetName = uniqueDocumentName(folder, name)
                val target = folder.createFile("application/octet-stream", targetName) ?: return null
                val copied = runCatching {
                    context.contentResolver.openInputStream(sourceUri)?.use { input ->
                        context.contentResolver.openOutputStream(target.uri)?.use { output -> input.copyTo(output) }
                    } ?: error("Não foi possível ler o arquivo de partida")
                }.isSuccess
                if (copied) targetName else { target.delete(); null }
            }
        }.getOrNull()
    }

    /** Importa um arquivo selecionado pelo usuário diretamente para a pasta Jogos, sem criar subpastas. */
    fun importGame(context: Context, sourceUri: Uri): String? {
        val destinationName = queryDisplayName(context, sourceUri) ?: return null
        val selected = selectedLocation(context)
        return runCatching {
            if (isDirectStorage(selected)) {
                val directory = internalDirectory(context, "games_location") ?: return null
                val target = uniqueFile(directory, destinationName)
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: return null
                target.name
            } else {
                val folder = categoryDirectory(context, "games_location") ?: return null
                val name = uniqueDocumentName(folder, destinationName)
                val mime = context.contentResolver.getType(sourceUri) ?: "application/octet-stream"
                val target = folder.createFile(mime, name) ?: return null
                val copied = runCatching {
                    context.contentResolver.openInputStream(sourceUri)?.use { input ->
                        context.contentResolver.openOutputStream(target.uri)?.use { output -> input.copyTo(output) }
                    } ?: error("Não foi possível ler o arquivo")
                }.isSuccess
                if (copied) name else { target.delete(); null }
            }
        }.getOrNull()
    }

    /** Importa recursivamente os jogos de uma pasta escolhida, achatando tudo na pasta Jogos. */
    fun importGamesFromTree(context: Context, sourceTreeUri: Uri): Int {
        val sourceRoot = DocumentFile.fromTreeUri(context, sourceTreeUri) ?: return 0
        if (!sourceRoot.isDirectory) return 0

        val selected = selectedLocation(context)
        val externalRoot = if (selected.isNotBlank() && !isDirectStorage(selected)) {
            DocumentFile.fromTreeUri(context, Uri.parse(selected))
        } else null
        val appRoot = externalRoot?.findFile(ROOT_FOLDER)?.takeIf { it.isDirectory }
        val gamesFolder = appRoot?.findFile("Jogos")?.takeIf { it.isDirectory }
        if (sourceRoot.uri == appRoot?.uri || sourceRoot.uri == gamesFolder?.uri) return 0

        val supported = setOf(
            "zip", "7z", "rar", "iso", "cue", "chd", "nes", "fds", "sfc", "smc",
            "gba", "gbc", "gb", "md", "gen", "bin", "rom", "n64", "z64", "v64",
            "nds", "3ds", "cso", "pbp"
        )
        val sourceFiles = mutableListOf<DocumentFile>()
        fun collect(folder: DocumentFile) {
            if (folder.uri == appRoot?.uri || folder.uri == gamesFolder?.uri) return
            folder.listFiles().forEach { child ->
                if (child.isDirectory) collect(child)
                else if (child.isFile && child.name?.substringAfterLast('.', "")?.lowercase()?.let { it in supported } == true) {
                    sourceFiles += child
                }
            }
        }
        runCatching { collect(sourceRoot) }.getOrElse { return 0 }

        var copied = 0
        sourceFiles.forEach { source ->
            val name = source.name ?: return@forEach
            runCatching {
                if (isDirectStorage(selected)) {
                    val destination = internalDirectory(context, "games_location") ?: return@forEach
                    val target = uniqueFile(destination, name)
                    val success = runCatching {
                        context.contentResolver.openInputStream(source.uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Não foi possível ler o arquivo")
                    }.isSuccess
                    if (success) copied++ else target.delete()
                } else {
                    val destination = categoryDirectory(context, "games_location") ?: return@forEach
                    val targetName = uniqueDocumentName(destination, name)
                    val mime = source.type ?: "application/octet-stream"
                    val target = destination.createFile(mime, targetName) ?: return@forEach
                    val success = runCatching {
                        context.contentResolver.openInputStream(source.uri)?.use { input ->
                            context.contentResolver.openOutputStream(target.uri)?.use { output -> input.copyTo(output) }
                        } ?: error("Não foi possível ler o arquivo")
                    }.isSuccess
                    if (success) copied++ else target.delete()
                }
            }
        }
        return copied
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun uniqueFile(folder: File, originalName: String): File {
        var candidate = File(folder, originalName)
        if (!candidate.exists()) return candidate
        val base = originalName.substringBeforeLast('.', originalName)
        val extension = originalName.substringAfterLast('.', "")
        var index = 2
        do {
            candidate = File(folder, if (extension.isBlank()) "$base ($index)" else "$base ($index).$extension")
            index++
        } while (candidate.exists())
        return candidate
    }

    private fun uniqueDocumentName(folder: DocumentFile, originalName: String): String {
        if (folder.findFile(originalName) == null) return originalName
        val base = originalName.substringBeforeLast('.', originalName)
        val extension = originalName.substringAfterLast('.', "")
        var index = 2
        var candidate: String
        do {
            candidate = if (extension.isBlank()) "$base ($index)" else "$base ($index).$extension"
            index++
        } while (folder.findFile(candidate) != null)
        return candidate
    }

    fun listFiles(context: Context, key: String, maxDepth: Int = 5): List<StoredFile> = runCatching {
        val result = mutableListOf<StoredFile>()
        // Um URI SAF revogado ou um provedor USB/SD instável não pode derrubar a tela inicial.
        runCatching { internalDirectory(context, key) }.getOrNull()?.let { dir ->
            runCatching {
                dir.walkTopDown().maxDepth(maxDepth + 1)
                    .filter { file ->
                        file.isFile && !(key == "saves_location" &&
                            file.relativeTo(dir).path.startsWith("Backups" + File.separator))
                    }
                    .forEach { file ->
                        runCatching {
                            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                        }.getOrNull()?.let {
                            result += StoredFile(file.name, file.length(), "Memória interna", it)
                        }
                    }
            }
        }
        runCatching { categoryDirectory(context, key) }.getOrNull()?.let { root ->
            runCatching {
                fun scan(folder: DocumentFile, depth: Int) {
                    if (depth > maxDepth) return
                    folder.listFiles().forEach { file ->
                        if (file.isDirectory) {
                            if (key != "saves_location" || file.name != "Backups") scan(file, depth + 1)
                        } else {
                            file.name?.let { result += StoredFile(it, file.length(), "Armazenamento escolhido", file.uri) }
                        }
                    }
                }
                if (root.isDirectory) scan(root, 0)
            }
        }
        result.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun createSavesBackup(context: Context): Int {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var copied = 0
        internalDirectory(context, "saves_location")?.let { dir ->
            val backupRoot = File(dir, "Backups/$stamp")
            dir.walkTopDown().filter {
                it.isFile && !it.relativeTo(dir).path.startsWith("Backups" + File.separator)
            }.forEach { source ->
                val target = File(backupRoot, source.relativeTo(dir).path)
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                copied++
            }
        }
        categoryDirectory(context, "saves_location")?.let { root ->
            if (root.isDirectory) {
                val backups = root.findFile("Backups")?.takeIf { it.isDirectory } ?: root.createDirectory("Backups")
                val targetRoot = backups?.createDirectory(stamp)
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

    private fun selectedLocation(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("games_location", "").orEmpty()

    private fun isDirectStorage(location: String): Boolean =
        location == INTERNAL || location.startsWith(VOLUME_PREFIX)

    private fun internalDirectory(context: Context, key: String): File? {
        val selected = selectedLocation(context)
        val storageRoot = when {
            selected == INTERNAL -> Environment.getExternalStorageDirectory()
            selected.startsWith(VOLUME_PREFIX) -> File(selected.removePrefix(VOLUME_PREFIX))
            else -> return null
        }
        val folder = folders[key] ?: return null
        return File(File(storageRoot, ROOT_FOLDER), folder).apply { mkdirs() }
    }

    /**
     * Reutiliza uma pasta existente ou cria uma nova. Confere o resultado consultando
     * novamente o provedor SAF, pois alguns dispositivos retornam null na criação.
     */
    /**
     * Cria diretórios SAF e confirma a criação consultando novamente o provedor.
     * Alguns provedores USB/SD retornam um DocumentFile incompleto após createDirectory;
     * por isso também consultamos os filhos diretamente pelo DocumentsContract.
     */
    private fun ensureDirectory(context: Context, parent: DocumentFile, name: String): DocumentFile? {
        fun findVerified(): DocumentFile? = runCatching {
            val parentId = DocumentsContract.getDocumentId(parent.uri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(parent.uri, parentId)
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null, null, null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameCol) == name &&
                        cursor.getString(mimeCol) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val childTree = DocumentsContract.buildTreeDocumentUri(parent.uri.authority!!, cursor.getString(idCol))
                        return@runCatching DocumentFile.fromTreeUri(context, childTree)?.takeIf { it.isDirectory }
                    }
                }
                null
            }
        }.getOrNull()

        val existing = runCatching { parent.findFile(name) }.getOrNull()
        if (existing?.isDirectory == true) return existing

        val created = runCatching { parent.createDirectory(name) }.getOrNull()
        if (created?.isDirectory == true) return created

        // Fallback direto para provedores que não implementam corretamente DocumentFile.createDirectory.
        runCatching {
            DocumentsContract.createDocument(
                context.contentResolver,
                parent.uri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                name
            )
        }
        return findVerified() ?: runCatching { parent.findFile(name) }.getOrNull()?.takeIf { it.isDirectory }
    }

    private fun categoryDirectory(context: Context, key: String): DocumentFile? {
        val selected = selectedLocation(context)
        if (selected.isBlank() || isDirectStorage(selected)) return null
        val folder = folders[key] ?: return null
        val chosenRoot = DocumentFile.fromTreeUri(context, Uri.parse(selected)) ?: return null
        if (!chosenRoot.isDirectory) return null
        val appRoot = ensureDirectory(context, chosenRoot, ROOT_FOLDER) ?: return null
        return ensureDirectory(context, appRoot, folder)
    }

    private fun storedTreeUri(context: Context, key: String): Uri? {
        return categoryDirectory(context, key)?.uri
    }
}

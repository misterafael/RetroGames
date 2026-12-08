package com.retrogames

import android.content.Context
import android.net.Uri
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
     * Cria e valida toda a estrutura no destino escolhido. Retorna false se
     * qualquer pasta não puder ser criada; nunca apaga nem move arquivos existentes.
     */
    fun initialize(context: Context): Boolean {
        return runCatching {
            val selected = selectedLocation(context)
            if (selected == INTERNAL) {
                val root = File(context.filesDir, ROOT_FOLDER)
                if (!root.exists() && !root.mkdirs()) return false
                if (!root.isDirectory) return false
                folders.values.all { name ->
                    val directory = File(root, name)
                    (directory.isDirectory || directory.mkdirs()) && directory.isDirectory
                }
            } else {
                if (selected.isBlank()) return false
                val chosenRoot = DocumentFile.fromTreeUri(context, Uri.parse(selected))
                    ?: return false
                if (!chosenRoot.isDirectory) return false
                val appRoot = if (chosenRoot.name == ROOT_FOLDER) {
                    chosenRoot
                } else {
                    chosenRoot.findFile(ROOT_FOLDER)?.takeIf { it.isDirectory }
                        ?: chosenRoot.createDirectory(ROOT_FOLDER)
                        ?: return false
                }
                appRoot.isDirectory && folders.values.all { name ->
                    val directory = appRoot.findFile(name)?.takeIf { it.isDirectory }
                        ?: appRoot.createDirectory(name)
                    directory != null && directory.isDirectory
                }
            }
        }.getOrDefault(false)
    }

    fun gamesTreeUri(context: Context): Uri? = storedTreeUri(context, "games_location")
    fun savesTreeUri(context: Context): Uri? = storedTreeUri(context, "saves_location")
    fun coresTreeUri(context: Context): Uri? = storedTreeUri(context, "core_location")
    fun emulatorsTreeUri(context: Context): Uri? = storedTreeUri(context, "emulators_location")
    fun emulatorsDirectory(context: Context): DocumentFile? = categoryDirectory(context, "emulators_location")
    fun configurationsTreeUri(context: Context): Uri? = storedTreeUri(context, "config_location")
    fun auxiliaryFilesTreeUri(context: Context): Uri? = storedTreeUri(context, "auxiliary_location")

    fun internalGamesDirectory(context: Context): File? = internalDirectory(context, "games_location")
    fun internalSavesDirectory(context: Context): File? = internalDirectory(context, "saves_location")
    fun internalCoresDirectory(context: Context): File? = internalDirectory(context, "core_location")
    fun internalEmulatorsDirectory(context: Context): File? = internalDirectory(context, "emulators_location")
    fun internalConfigurationsDirectory(context: Context): File? = internalDirectory(context, "config_location")
    fun internalAuxiliaryFilesDirectory(context: Context): File? = internalDirectory(context, "auxiliary_location")

    /**
     * Persiste um pacote de núcleo com metadados e hash validados.
     * Esta função NÃO autentica o publicador nem baixa o arquivo. Só deve ser
     * chamada depois da verificação criptográfica de um manifesto confiável.
     * Não extrai nem carrega o binário; falta um loader nativo compatível.
     */
    fun storeCorePackage(
        context: Context,
        manifest: CorePackageManifest,
        source: java.io.InputStream
    ): CorePackageStoreResult {
        val validation = CorePackagePolicy.validateManifest(
            manifest,
            android.os.Build.SUPPORTED_ABIS.toSet()
        )
        if (validation !is CorePackageValidation.Valid) {
            return CorePackageStoreResult.Rejected(
                (validation as CorePackageValidation.Rejected).reason
            )
        }

        val safeId = manifest.coreId
        val safeVersion = manifest.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val fileName = "${safeId}-${safeVersion}-${manifest.sha256.lowercase()}.zip"
        val maxBytes = 256L * 1024L * 1024L

        return runCatching {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            var total = 0L

            fun copyAndVerify(output: java.io.OutputStream) {
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes || total > manifest.sizeBytes) {
                        throw IllegalStateException("O pacote excede o tamanho declarado.")
                    }
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                output.flush()
                if (total != manifest.sizeBytes) {
                    throw IllegalStateException("O tamanho do pacote não corresponde ao manifesto.")
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(manifest.sha256, ignoreCase = true)) {
                    throw IllegalStateException("A verificação SHA-256 do pacote falhou.")
                }
            }

            if (selectedLocation(context) == INTERNAL) {
                val directory = internalDirectory(context, "emulators_location")
                    ?: return@runCatching CorePackageStoreResult.Failed("Pasta de emuladores indisponível.")
                val target = File(directory, fileName)
                if (target.exists()) return@runCatching CorePackageStoreResult.AlreadyStored(target.name)
                val temporary = File(directory, "$fileName.part")
                try {
                    temporary.outputStream().use(::copyAndVerify)
                    if (!temporary.renameTo(target)) {
                        throw IllegalStateException("Não foi possível concluir a gravação do pacote.")
                    }
                    CorePackageStoreResult.Stored(target.name, target.length())
                } finally {
                    if (temporary.exists()) temporary.delete()
                }
            } else {
                val directory = categoryDirectory(context, "emulators_location")
                    ?: return@runCatching CorePackageStoreResult.Failed("Pasta de emuladores indisponível.")
                if (directory.findFile(fileName) != null) {
                    return@runCatching CorePackageStoreResult.AlreadyStored(fileName)
                }
                val temporary = directory.createFile("application/zip", "$fileName.part")
                    ?: return@runCatching CorePackageStoreResult.Failed("Não foi possível criar o arquivo temporário.")
                var renamed = false
                try {
                    val output = context.contentResolver.openOutputStream(temporary.uri)
                        ?: throw IllegalStateException("Não foi possível gravar o pacote.")
                    output.use(::copyAndVerify)
                    if (!temporary.renameTo(fileName)) {
                        throw IllegalStateException("Não foi possível finalizar o pacote no armazenamento escolhido.")
                    }
                    renamed = true
                    val stored = directory.findFile(fileName)
                        ?: throw IllegalStateException("O pacote final não foi localizado.")
                    CorePackageStoreResult.Stored(fileName, stored.length())
                } finally {
                    if (!renamed) temporary.delete()
                }
            }
        }.getOrElse {
            CorePackageStoreResult.Failed(it.message ?: "Falha ao armazenar o pacote.")
        }
    }

    /**
     * Baixa somente arquivos do catálogo Homebrew Hub, por HTTPS, sem sobrescrever
     * arquivos existentes e mantendo o destino de armazenamento escolhido pelo usuário.
     */
    fun downloadGame(context: Context, sourceUrl: String, originalName: String): String? {
        val parsed = runCatching { java.net.URL(sourceUrl) }.getOrNull() ?: return null
        if (parsed.protocol != "https" || parsed.host != "hh3.gbdev.io" || parsed.port !in setOf(-1, 443)) return null
        val safeName = originalName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
        val extension = safeName.substringAfterLast('.', "").lowercase()
        if (safeName.isBlank() || extension !in setOf("gb", "gbc", "gba")) return null

        val maxBytes = 128L * 1024L * 1024L
        return runCatching {
            val connection = (parsed.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 60000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RetroGames-Android")
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) return null
                // O arquivo deve continuar vindo do domínio oficial do catálogo,
                // mesmo quando o servidor responder com redirecionamento.
                if (connection.url.protocol != "https" || connection.url.host != "hh3.gbdev.io") return null
                if (connection.contentLengthLong > maxBytes) return null

                fun copyBounded(output: java.io.OutputStream): Long {
                    var total = 0L
                    val buffer = ByteArray(32 * 1024)
                    connection.inputStream.use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > maxBytes) throw IllegalStateException("Arquivo excede o limite permitido")
                            output.write(buffer, 0, count)
                        }
                    }
                    output.flush()
                    if (total == 0L) throw IllegalStateException("Arquivo vazio")
                    return total
                }

                if (selectedLocation(context) == INTERNAL) {
                    val directory = internalDirectory(context, "games_location") ?: return null
                    val target = uniqueFile(directory, safeName)
                    val copied = runCatching {
                        target.outputStream().use { output -> copyBounded(output) }
                    }.isSuccess
                    if (copied && target.length() in 1..maxBytes) target.name else { target.delete(); null }
                } else {
                    val folder = categoryDirectory(context, "games_location") ?: return null
                    val targetName = uniqueDocumentName(folder, safeName)
                    val target = folder.createFile("application/octet-stream", targetName) ?: return null
                    val copied = runCatching {
                        context.contentResolver.openOutputStream(target.uri)?.use { output -> copyBounded(output) }
                            ?: error("Não foi possível gravar o arquivo")
                    }.isSuccess
                    if (copied && target.length() in 1..maxBytes) targetName else { target.delete(); null }
                }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    /** Nome estável por ROM: saves de jogos diferentes nunca colidem, mesmo com títulos iguais. */
    private fun sameBoySaveFileName(gameName: String, romBytes: ByteArray): String {
        val base = gameName.substringBeforeLast('.', gameName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "GameBoy" }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(romBytes)
            .take(8)
            .joinToString("") { "%02x".format(it) }
        return "SameBoy_${base}_${digest}.sav"
    }

    /** Lê somente o save associado à ROM exata; não procura nem altera outros arquivos. */
    fun readSameBoySave(context: Context, gameName: String, romBytes: ByteArray): ByteArray? {
        if (romBytes.isEmpty()) return null
        val name = sameBoySaveFileName(gameName, romBytes)
        val maxBytes = 2L * 1024L * 1024L
        return runCatching {
            val input = if (selectedLocation(context) == INTERNAL) {
                val file = internalDirectory(context, "saves_location")?.let { File(it, name) }
                if (file == null || !file.isFile || file.length() !in 1..maxBytes) return null
                file.inputStream()
            } else {
                val file = categoryDirectory(context, "saves_location")?.findFile(name)
                    ?: return null
                if (!file.isFile || file.length() !in 1..maxBytes) return null
                context.contentResolver.openInputStream(file.uri) ?: return null
            }
            input.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    /** Grava o save da ROM exata na pasta Saves escolhida, sem tocar nos demais saves. */
    fun writeSameBoySave(
        context: Context,
        gameName: String,
        romBytes: ByteArray,
        saveBytes: ByteArray
    ): Boolean {
        if (romBytes.isEmpty() || saveBytes.isEmpty() || saveBytes.size > 2 * 1024 * 1024) return false
        val name = sameBoySaveFileName(gameName, romBytes)
        return runCatching {
            if (selectedLocation(context) == INTERNAL) {
                val directory = internalDirectory(context, "saves_location") ?: return false
                val target = File(directory, name)
                val temporary = File(directory, "$name.tmp")
                temporary.outputStream().use { it.write(saveBytes) }
                if (!temporary.renameTo(target)) {
                    temporary.inputStream().use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                    temporary.delete()
                }
                target.isFile && target.length() == saveBytes.size.toLong()
            } else {
                val directory = categoryDirectory(context, "saves_location") ?: return false
                val target = directory.findFile(name)
                    ?: directory.createFile("application/octet-stream", name)
                    ?: return false
                context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(saveBytes) }
                    ?: return false
                target.length() == saveBytes.size.toLong()
            }
        }.getOrDefault(false)
    }

    /** Nome exclusivo por hash da ROM para o save interno do Game Boy Advance. */
    private fun gbaSaveFileName(gameName: String, romBytes: ByteArray): String {
        val base = gameName.substringBeforeLast('.', gameName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').take(48).ifBlank { "GameBoyAdvance" }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(romBytes).take(8).joinToString("") { "%02x".format(it) }
        return "GBA_${base}_${digest}.sav"
    }

    /** Recupera somente o save da ROM GBA exata, respeitando o destino de armazenamento escolhido. */
    fun readGbaSave(context: Context, gameName: String, romBytes: ByteArray): ByteArray? {
        if (romBytes.isEmpty()) return null
        val name = gbaSaveFileName(gameName, romBytes)
        val maxBytes = 1024L * 1024L
        return runCatching {
            val input = if (selectedLocation(context) == INTERNAL) {
                val file = internalDirectory(context, "saves_location")?.let { File(it, name) }
                if (file == null || !file.isFile || file.length() !in 1..maxBytes) return null
                file.inputStream()
            } else {
                val file = categoryDirectory(context, "saves_location")?.findFile(name) ?: return null
                if (!file.isFile || file.length() !in 1..maxBytes) return null
                context.contentResolver.openInputStream(file.uri) ?: return null
            }
            input.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    /** Atualiza o save GBA da ROM exata sem sobrescrever saves de outros jogos. */
    fun writeGbaSave(context: Context, gameName: String, romBytes: ByteArray, saveBytes: ByteArray): Boolean {
        if (romBytes.isEmpty() || saveBytes.isEmpty() || saveBytes.size > 1024 * 1024) return false
        val name = gbaSaveFileName(gameName, romBytes)
        return runCatching {
            if (selectedLocation(context) == INTERNAL) {
                val directory = internalDirectory(context, "saves_location") ?: return false
                val target = File(directory, name)
                val temporary = File(directory, "$name.tmp")
                temporary.outputStream().use { it.write(saveBytes) }
                if (!temporary.renameTo(target)) {
                    temporary.inputStream().use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                    temporary.delete()
                }
                target.isFile && target.length() == saveBytes.size.toLong()
            } else {
                val directory = categoryDirectory(context, "saves_location") ?: return false
                val target = directory.findFile(name)
                    ?: directory.createFile("application/octet-stream", name) ?: return false
                context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(saveBytes) }
                    ?: return false
                target.length() == saveBytes.size.toLong()
            }
        }.getOrDefault(false)
    }

    /** Importa uma partida selecionada pelo usuário diretamente para a pasta Saves. */
    fun importSave(context: Context, sourceUri: Uri): String? {
        val name = queryDisplayName(context, sourceUri) ?: return null
        val extension = name.substringAfterLast('.', "").lowercase()
        val allowed = setOf("sav", "srm", "state", "state1", "state2", "mcr", "mcd", "eep", "fla", "nv")
        if (extension !in allowed) return null
        return runCatching {
            if (selectedLocation(context) == INTERNAL) {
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
            if (selected == INTERNAL) {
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
        val externalRoot = if (selected.isNotBlank() && selected != INTERNAL) {
            DocumentFile.fromTreeUri(context, Uri.parse(selected))
        } else null
        val appRoot = externalRoot?.findFile(ROOT_FOLDER)?.takeIf { it.isDirectory }
        val gamesFolder = appRoot?.findFile("Jogos")?.takeIf { it.isDirectory }
        if (sourceRoot.uri == appRoot?.uri || sourceRoot.uri == gamesFolder?.uri) return 0

        val supported = setOf(
            "zip", "7z", "rar", "iso", "cue", "chd", "bin", "rom",
            "nes", "fds", "sfc", "smc", "gb", "gbc", "gba", "n64", "z64", "v64",
            "nds", "3ds", "3dsx", "gcm", "rvz", "ciso", "wbfs",
            "sms", "gg", "md", "gen", "32x", "cdi", "gdi",
            "a26", "a52", "a78", "lnx", "j64", "jag",
            "cso", "pbp", "vpk", "pkg", "rap", "xiso", "xex",
            "pce", "ws", "wsc", "mx1", "mx2", "dsk", "d64", "t64", "tap", "crt", "adf", "hdf", "lha",
            "exe", "com", "bat", "img"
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
                if (selected == INTERNAL) {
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

    fun listFiles(context: Context, key: String, maxDepth: Int = 5): List<StoredFile> {
        val result = mutableListOf<StoredFile>()
        internalDirectory(context, key)?.let { dir ->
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
        categoryDirectory(context, key)?.let { root ->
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
            if (root.isDirectory) runCatching { scan(root, 0) }
        }
        return result.sortedBy { it.name.lowercase() }
    }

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

    private fun internalDirectory(context: Context, key: String): File? {
        if (selectedLocation(context) != INTERNAL) return null
        val folder = folders[key] ?: return null
        return File(File(context.filesDir, ROOT_FOLDER), folder).apply { mkdirs() }
    }

    private fun categoryDirectory(context: Context, key: String): DocumentFile? {
        val selected = selectedLocation(context)
        if (selected.isBlank() || selected == INTERNAL) return null
        val folder = folders[key] ?: return null
        val chosenRoot = DocumentFile.fromTreeUri(context, Uri.parse(selected)) ?: return null
        if (!chosenRoot.isDirectory) return null
        val appRoot = chosenRoot.findFile(ROOT_FOLDER)?.takeIf { it.isDirectory }
            ?: chosenRoot.createDirectory(ROOT_FOLDER)
        return appRoot?.findFile(folder)?.takeIf { it.isDirectory }
            ?: appRoot?.createDirectory(folder)
    }

    private fun storedTreeUri(context: Context, key: String): Uri? {
        val selected = selectedLocation(context)
        if (selected.isBlank() || selected == INTERNAL) return null
        val folder = folders[key] ?: return null
        val chosenRoot = DocumentFile.fromTreeUri(context, Uri.parse(selected)) ?: return null
        if (!chosenRoot.isDirectory) return null
        val appRoot = chosenRoot.findFile(ROOT_FOLDER)?.takeIf { it.isDirectory }
            ?: chosenRoot.createDirectory(ROOT_FOLDER)
        val category = appRoot?.findFile(folder)?.takeIf { it.isDirectory }
            ?: appRoot?.createDirectory(folder)
        return category?.uri
    }
}

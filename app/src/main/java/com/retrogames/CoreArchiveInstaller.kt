package com.retrogames

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Extrai um pacote de núcleo validado para uma pasta de staging e só então
 * publica a pasta final por rename. Não carrega nem executa bibliotecas nativas.
 *
 * Requer manifesto autenticado pelo catálogo antes de ser chamado. No momento,
 * a descoberta remota continua desativada enquanto endpoint/chave confiáveis
 * não forem configurados.
 */
sealed interface CoreArchiveInstallResult {
    data class Installed(val directory: File, val files: Int) : CoreArchiveInstallResult
    data class InstalledSaf(val directoryUri: String, val files: Int) : CoreArchiveInstallResult
    data class Rejected(val reason: String) : CoreArchiveInstallResult
    data object AlreadyInstalled : CoreArchiveInstallResult
    data class Failed(val reason: String) : CoreArchiveInstallResult
}

object CoreArchiveInstaller {
    fun install(
        context: Context,
        archive: File,
        manifest: CorePackageManifest
    ): CoreArchiveInstallResult {
        val validation = CorePackagePolicy.validateManifest(
            manifest,
            android.os.Build.SUPPORTED_ABIS.toSet()
        )
        if (validation !is CorePackageValidation.Valid) {
            return CoreArchiveInstallResult.Rejected(
                (validation as CorePackageValidation.Rejected).reason
            )
        }
        if (!archive.isFile || archive.length() != manifest.sizeBytes ||
            !matchesSha256(archive, manifest.sha256)
        ) {
            return CoreArchiveInstallResult.Rejected("O arquivo não corresponde ao manifesto autenticado.")
        }

        val base = RetroGamesStorage.internalEmulatorsDirectory(context)
            ?: return CoreArchiveInstallResult.Failed("O destino externo ainda precisa de suporte seguro a staging SAF.")
        val safeId = manifest.coreId
        val safeVersion = manifest.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(base, "$safeId-$safeVersion")
        val stagingRoot = File(base, ".staging")
        val staging = File(stagingRoot, "$safeId-$safeVersion-${System.nanoTime()}")

        return try {
            if ((!base.isDirectory && !base.mkdirs()) ||
                (!stagingRoot.isDirectory && !stagingRoot.mkdirs())
            ) return CoreArchiveInstallResult.Failed("Não foi possível preparar a pasta de instalação.")
            if (target.exists()) return CoreArchiveInstallResult.AlreadyInstalled
            if (!staging.mkdir()) return CoreArchiveInstallResult.Failed("Não foi possível criar a pasta temporária.")

            val inspected = FileInputStream(archive).use(CoreArchivePolicy::inspect)
            if (inspected !is CoreArchiveInspection.Accepted) {
                return CoreArchiveInstallResult.Rejected(
                    (inspected as CoreArchiveInspection.Rejected).reason
                )
            }

            var extractedFiles = 0
            var expanded = 0L
            ZipInputStream(FileInputStream(archive)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val normalized = normalize(entry.name, entry.isDirectory)
                        ?: throw IllegalStateException("Caminho inseguro no pacote.")
                    val output = File(staging, normalized)
                    val canonicalRoot = staging.canonicalFile
                    val canonicalOutput = output.canonicalFile
                    if (canonicalOutput != canonicalRoot &&
                        !canonicalOutput.path.startsWith(canonicalRoot.path + File.separator)
                    ) throw IllegalStateException("O pacote tentou sair da pasta temporária.")

                    if (entry.isDirectory) {
                        if (!output.isDirectory && !output.mkdirs()) {
                            throw IllegalStateException("Não foi possível criar uma pasta do núcleo.")
                        }
                    } else {
                        val parent = output.parentFile
                            ?: throw IllegalStateException("Arquivo sem pasta de destino.")
                        if (!parent.isDirectory && !parent.mkdirs()) {
                            throw IllegalStateException("Não foi possível criar a pasta do arquivo.")
                        }
                        if (!output.createNewFile()) {
                            throw IllegalStateException("O pacote contém arquivo duplicado.")
                        }
                        output.outputStream().use { sink ->
                            val buffer = ByteArray(8192)
                            var entryBytes = 0L
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                entryBytes += count
                                expanded += count
                                if (entryBytes > CoreArchivePolicy.MAX_ENTRY_BYTES ||
                                    expanded > CoreArchivePolicy.MAX_TOTAL_EXPANDED_BYTES
                                ) throw IllegalStateException("O pacote excede o limite de extração.")
                                sink.write(buffer, 0, count)
                            }
                        }
                        if (entry.size >= 0 && output.length() != entry.size) {
                            throw IllegalStateException("O tamanho extraído não confere.")
                        }
                        extractedFiles++
                    }
                    zip.closeEntry()
                }
            }
            if (extractedFiles == 0) throw IllegalStateException("O pacote não contém arquivos.")
            if (!staging.renameTo(target)) {
                throw IllegalStateException("Não foi possível publicar a instalação.")
            }
            CoreArchiveInstallResult.Installed(target, extractedFiles)
        } catch (error: Exception) {
            CoreArchiveInstallResult.Failed(error.message ?: "Falha ao instalar o pacote.")
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }


    /**
     * Instala um pacote já armazenado em Emuladores, preservando o destino SAF
     * selecionado pelo usuário. A instalação fica em staging e só é publicada
     * após a extração completa. Nenhum binário é carregado ou executado.
     */
    fun installStored(
        context: Context,
        archiveName: String,
        manifest: CorePackageManifest
    ): CoreArchiveInstallResult {
        val validation = CorePackagePolicy.validateManifest(
            manifest,
            android.os.Build.SUPPORTED_ABIS.toSet()
        )
        if (validation !is CorePackageValidation.Valid) {
            return CoreArchiveInstallResult.Rejected(
                (validation as CorePackageValidation.Rejected).reason
            )
        }
        if (archiveName != "${manifest.coreId}-${manifest.version.replace(Regex("[^A-Za-z0-9._-]"), "_")}-${manifest.sha256.lowercase()}.zip") {
            return CoreArchiveInstallResult.Rejected("Nome do pacote não corresponde ao manifesto.")
        }

        val folder = RetroGamesStorage.emulatorsDirectory(context)
        if (folder == null) {
            val file = RetroGamesStorage.internalEmulatorsDirectory(context)?.let { File(it, archiveName) }
                ?: return CoreArchiveInstallResult.Failed("Pasta de emuladores indisponível.")
            return install(context, file, manifest)
        }

        val archive = folder.findFile(archiveName)
            ?: return CoreArchiveInstallResult.Failed("Pacote não encontrado na pasta escolhida.")
        if (!archive.isFile || archive.length() != manifest.sizeBytes) {
            return CoreArchiveInstallResult.Rejected("Tamanho do pacote não corresponde ao manifesto.")
        }
        val resolver = context.contentResolver
        val inputForHash = resolver.openInputStream(archive.uri)
            ?: return CoreArchiveInstallResult.Failed("Não foi possível ler o pacote.")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val hashOk = runCatching {
            inputForHash.use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
                .equals(manifest.sha256, ignoreCase = true)
        }.getOrDefault(false)
        if (!hashOk) return CoreArchiveInstallResult.Rejected("A verificação SHA-256 do pacote falhou.")

        val inspectionInput = resolver.openInputStream(archive.uri)
            ?: return CoreArchiveInstallResult.Failed("Não foi possível inspecionar o pacote.")
        val inspection = CoreArchivePolicy.inspect(inspectionInput)
        if (inspection !is CoreArchiveInspection.Accepted) {
            return CoreArchiveInstallResult.Rejected(
                (inspection as CoreArchiveInspection.Rejected).reason
            )
        }

        val safeVersion = manifest.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val finalName = "${manifest.coreId}-${safeVersion}"
        if (folder.findFile(finalName) != null) {
            return CoreArchiveInstallResult.Rejected("Esta versão do núcleo já está instalada.")
        }
        val stagingName = ".staging-${finalName}-${System.nanoTime()}"
        val staging = folder.createDirectory(stagingName)
            ?: return CoreArchiveInstallResult.Failed("Não foi possível criar a pasta temporária.")

        var installationPublished = false
        return try {
            var countFiles = 0
            var expanded = 0L
            val zipInput = resolver.openInputStream(archive.uri)
                ?: throw IllegalStateException("Não foi possível abrir o pacote.")
            java.util.zip.ZipInputStream(zipInput).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val normalized = normalize(entry.name, entry.isDirectory)
                        ?: throw IllegalStateException("Caminho inseguro no pacote.")
                    val parts = normalized.split('/')
                    var parent = staging
                    for (part in parts.dropLast(if (entry.isDirectory) 0 else 1)) {
                        parent = parent.findFile(part)?.takeIf { it.isDirectory }
                            ?: parent.createDirectory(part)
                            ?: throw IllegalStateException("Não foi possível criar uma pasta.")
                    }
                    if (entry.isDirectory) {
                        if (parent.findFile(parts.last()) == null &&
                            parent.createDirectory(parts.last()) == null
                        ) throw IllegalStateException("Não foi possível criar uma pasta.")
                    } else {
                        val name = parts.last()
                        if (parent.findFile(name) != null) {
                            throw IllegalStateException("O pacote contém arquivo duplicado.")
                        }
                        val outputFile = parent.createFile("application/octet-stream", name)
                            ?: throw IllegalStateException("Não foi possível criar um arquivo.")
                        val output = resolver.openOutputStream(outputFile.uri)
                            ?: throw IllegalStateException("Não foi possível gravar um arquivo.")
                        output.use { sink ->
                            val buffer = ByteArray(8192)
                            var entryBytes = 0L
                            while (true) {
                                val n = zip.read(buffer)
                                if (n < 0) break
                                entryBytes += n
                                expanded += n
                                if (entryBytes > CoreArchivePolicy.MAX_ENTRY_BYTES ||
                                    expanded > CoreArchivePolicy.MAX_TOTAL_EXPANDED_BYTES
                                ) throw IllegalStateException("O pacote excede o limite de extração.")
                                sink.write(buffer, 0, n)
                            }
                            sink.flush()
                            if (entry.size >= 0 && entryBytes != entry.size) {
                                throw IllegalStateException("O tamanho extraído não confere.")
                            }
                        }
                        countFiles++
                    }
                    zip.closeEntry()
                }
            }
            if (countFiles == 0) throw IllegalStateException("O pacote não contém arquivos.")
            val published = publishSafDirectory(context, folder, staging, finalName)
                ?: throw IllegalStateException("Não foi possível publicar a instalação no armazenamento escolhido.")
            installationPublished = true
            CoreArchiveInstallResult.InstalledSaf(published.uri.toString(), countFiles)
        } catch (error: Exception) {
            CoreArchiveInstallResult.Failed(error.message ?: "Falha ao instalar o pacote.")
        } finally {
            // Após renameTo, alguns DocumentProvider atualizam o URI do objeto
            // staging para o diretório final. Nunca apagar esse objeto em sucesso.
            if (!installationPublished) deleteSafTree(staging)
        }
    }

    /**
     * Alguns DocumentProvider não suportam renameTo de diretórios. Tenta o rename
     * atômico primeiro; se não estiver disponível, copia a árvore validada para
     * uma pasta final nova e só a considera instalada após conferir a contagem
     * e o tamanho de todos os arquivos.
     */
    private fun publishSafDirectory(
        context: Context,
        parent: androidx.documentfile.provider.DocumentFile,
        staging: androidx.documentfile.provider.DocumentFile,
        finalName: String
    ): androidx.documentfile.provider.DocumentFile? {
        if (parent.findFile(finalName) != null) return null
        if (staging.renameTo(finalName)) {
            // DocumentFile.renameTo pode atualizar a URI do próprio objeto
            // staging sem que findFile(finalName) consiga reencontrá-lo de
            // imediato em alguns DocumentProvider. Reutilizar o objeto
            // renomeado evita tratar uma publicação concluída como falha e,
            // principalmente, evita que o finally tente apagar o destino.
            return staging.takeIf { it.isDirectory }
                ?: parent.findFile(finalName)?.takeIf { it.isDirectory }
        }

        val destination = parent.createDirectory(finalName) ?: return null
        return try {
            var copiedFiles = 0
            fun copyTree(source: androidx.documentfile.provider.DocumentFile, target: androidx.documentfile.provider.DocumentFile) {
                source.listFiles().forEach { child ->
                    val name = child.name ?: error("Item sem nome durante a publicação.")
                    if (child.isDirectory) {
                        val targetDir = target.createDirectory(name)
                            ?: error("Não foi possível publicar uma subpasta.")
                        copyTree(child, targetDir)
                    } else if (child.isFile) {
                        val targetFile = target.createFile("application/octet-stream", name)
                            ?: error("Não foi possível publicar um arquivo.")
                        val expectedDigest = digestDocument(context, child)
                            ?: error("Não foi possível verificar o arquivo temporário.")
                        val input = context.contentResolver.openInputStream(child.uri)
                            ?: error("Não foi possível ler um arquivo temporário.")
                        val output = context.contentResolver.openOutputStream(targetFile.uri)
                            ?: error("Não foi possível gravar um arquivo publicado.")
                        input.use { sourceStream ->
                            output.use { targetStream -> sourceStream.copyTo(targetStream) }
                        }
                        val actualDigest = digestDocument(context, targetFile)
                            ?: error("Não foi possível verificar o arquivo publicado.")
                        if (actualDigest != expectedDigest || targetFile.length() != child.length()) {
                            error("A verificação SHA-256 do arquivo publicado falhou.")
                        }
                        copiedFiles++
                    }
                }
            }
            copyTree(staging, destination)
            if (copiedFiles == 0) error("A instalação publicada está vazia.")
            // Confere a árvore inteira, não apenas os arquivos que o loop conseguiu copiar.
            // Isso também detecta itens ignorados por DocumentProviders inconsistentes,
            // subpastas ausentes e arquivos extras no destino.
            if (!sameSafTree(context, staging, destination)) {
                error("A verificação da estrutura publicada falhou.")
            }
            destination
        } catch (_: Exception) {
            deleteSafTree(destination)
            null
        }
    }

    private fun sameSafTree(
        context: Context,
        source: androidx.documentfile.provider.DocumentFile,
        target: androidx.documentfile.provider.DocumentFile
    ): Boolean = runCatching {
        if (!source.isDirectory || !target.isDirectory) return@runCatching false
        val sourceChildren = source.listFiles()
        val targetChildren = target.listFiles()
        val sourceByName = sourceChildren.associateBy { it.name ?: return@runCatching false }
        val targetByName = targetChildren.associateBy { it.name ?: return@runCatching false }
        if (sourceByName.size != sourceChildren.size ||
            targetByName.size != targetChildren.size ||
            sourceByName.keys != targetByName.keys
        ) return@runCatching false

        sourceByName.forEach { (name, sourceChild) ->
            val targetChild = targetByName[name] ?: return@runCatching false
            when {
                sourceChild.isDirectory && targetChild.isDirectory -> {
                    if (!sameSafTree(context, sourceChild, targetChild)) return@runCatching false
                }
                sourceChild.isFile && targetChild.isFile -> {
                    if (sourceChild.length() != targetChild.length()) return@runCatching false
                    val sourceDigest = digestDocument(context, sourceChild) ?: return@runCatching false
                    val targetDigest = digestDocument(context, targetChild) ?: return@runCatching false
                    if (sourceDigest != targetDigest) return@runCatching false
                }
                else -> return@runCatching false
            }
        }
        true
    }.getOrDefault(false)

    private fun digestDocument(
        context: Context,
        document: androidx.documentfile.provider.DocumentFile
    ): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(document.uri)
            ?: error("Não foi possível abrir o arquivo para verificação.")
        input.use { stream ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun deleteSafTree(document: androidx.documentfile.provider.DocumentFile) {
        runCatching {
            if (document.isDirectory) document.listFiles().forEach(::deleteSafTree)
            document.delete()
        }
    }

    private fun matchesSha256(file: File, expected: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expected, ignoreCase = true)
    }

    private fun normalize(path: String, directory: Boolean): String? {
        val value = if (directory) path.trimEnd('/') else path
        if (value.isBlank() || value.length > 512 || value.startsWith('/') ||
            value.startsWith("\\") || value.contains("\\") || value.contains('\u0000')
        ) return null
        val parts = value.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
        if (parts.firstOrNull()?.contains(':') == true) return null
        return parts.joinToString("/")
    }
}

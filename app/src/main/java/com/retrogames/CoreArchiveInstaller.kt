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
    data class Rejected(val reason: String) : CoreArchiveInstallResult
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
            if (target.exists()) return CoreArchiveInstallResult.Rejected("Esta versão do núcleo já está instalada.")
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
        if (value.isBlank() || value.length > 512 || value.startsWith('/') ||
            value.startsWith("\\") || value.contains("\\") || value.contains('\u0000')
        ) return null
        ) return null
        val parts = value.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
        if (parts.firstOrNull()?.contains(':') == true) return null
        return parts.joinToString("/")
    }
}

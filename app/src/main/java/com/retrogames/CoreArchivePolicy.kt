package com.retrogames

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Inspeciona pacotes ZIP sem extrair nem executar conteúdo.
 * A inspeção reduz riscos de path traversal e arquivos-bomba antes de qualquer
 * etapa futura de instalação. Um arquivo aprovado aqui ainda NÃO é carregável.
 */
data class CoreArchiveEntry(
    val path: String,
    val sizeBytes: Long,
    val directory: Boolean
)

sealed interface CoreArchiveInspection {
    data class Accepted(val entries: List<CoreArchiveEntry>, val expandedBytes: Long) : CoreArchiveInspection
    data class Rejected(val reason: String) : CoreArchiveInspection
}

object CoreArchivePolicy {
    const val MAX_ENTRIES = 1024
    const val MAX_ENTRY_BYTES = 256L * 1024L * 1024L
    const val MAX_TOTAL_EXPANDED_BYTES = 512L * 1024L * 1024L

    fun inspect(source: InputStream): CoreArchiveInspection {
        val entries = mutableListOf<CoreArchiveEntry>()
        val seen = hashSetOf<String>()
        var total = 0L
        var fileCount = 0

        return try {
            ZipInputStream(source).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entries.size >= MAX_ENTRIES) {
                        return CoreArchiveInspection.Rejected("O pacote contém entradas demais.")
                    }

                    val normalized = normalizePath(if (entry.isDirectory) entry.name.trimEnd('/') else entry.name)
                        ?: return CoreArchiveInspection.Rejected("O pacote contém caminho inválido ou tentativa de sair da pasta.")
                    if (!seen.add(normalized)) {
                        return CoreArchiveInspection.Rejected("O pacote contém caminhos duplicados.")
                    }

                    var entryBytes = 0L
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        entryBytes += count
                        total += count
                        if (entryBytes > MAX_ENTRY_BYTES || total > MAX_TOTAL_EXPANDED_BYTES) {
                            return CoreArchiveInspection.Rejected("O conteúdo descompactado excede o limite permitido.")
                        }
                    }

                    if (entry.size >= 0L && entry.size != entryBytes) {
                        return CoreArchiveInspection.Rejected("O tamanho de uma entrada ZIP não confere.")
                    }
                    if (!entry.isDirectory) fileCount++
                    entries += CoreArchiveEntry(normalized, entryBytes, entry.isDirectory)
                    zip.closeEntry()
                }
            }
            if (fileCount == 0) {
                CoreArchiveInspection.Rejected("O pacote não contém arquivos.")
            } else {
                CoreArchiveInspection.Accepted(entries, total)
            }
        } catch (_: Exception) {
            CoreArchiveInspection.Rejected("O pacote ZIP está corrompido ou não pode ser lido.")
        }
    }

    private fun normalizePath(raw: String): String? {
        if (raw.isBlank() || raw.length > 512 || raw.startsWith('/') || raw.startsWith('\\')) return null
        if (raw.contains('\\') || raw.contains('\u0000')) return null
        val parts = raw.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return null
        if (parts.firstOrNull()?.contains(':') == true) return null
        return parts.joinToString("/")
    }
}

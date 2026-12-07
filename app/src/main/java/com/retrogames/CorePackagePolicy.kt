package com.retrogames

import java.net.URL
import java.security.MessageDigest

/**
 * Metadados mínimos exigidos antes que um pacote de núcleo possa ser aceito.
 *
 * Esta política não faz download nem carrega bibliotecas. Ela valida a
 * procedência declarada e a integridade do arquivo depois que uma fonte
 * confiável fornecer um manifesto autenticado. SHA-256 sozinho não autentica
 * o publicador; a assinatura do manifesto ainda é requisito para ativar o
 * instalador remoto.
 */
data class CorePackageManifest(
    val coreId: String,
    val version: String,
    val platformIds: Set<String>,
    val abi: String,
    val license: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long
)

sealed interface CorePackageValidation {
    data object Valid : CorePackageValidation
    data class Rejected(val reason: String) : CorePackageValidation
}


sealed interface CorePackageStoreResult {
    data class Stored(val fileName: String, val sizeBytes: Long) : CorePackageStoreResult
    data class AlreadyStored(val fileName: String) : CorePackageStoreResult
    data class Rejected(val reason: String) : CorePackageStoreResult
    data class Failed(val reason: String) : CorePackageStoreResult
}

object CorePackagePolicy {
    private const val MAX_PACKAGE_BYTES = 256L * 1024L * 1024L
    private val idPattern = Regex("^[a-z0-9][a-z0-9._-]{1,63}$")
    private val versionPattern = Regex("^[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}$")
    private val shaPattern = Regex("^[a-fA-F0-9]{64}$")
    private val allowedLicenses = setOf("MIT", "BSD-2-Clause", "BSD-3-Clause")

    fun validateManifest(
        manifest: CorePackageManifest,
        deviceAbis: Set<String>
    ): CorePackageValidation {
        if (!idPattern.matches(manifest.coreId)) return reject("Identificador do núcleo inválido.")
        if (!versionPattern.matches(manifest.version)) return reject("Versão do núcleo inválida.")
        if (manifest.platformIds.isEmpty() || manifest.platformIds.any { RetroPlatform.fromId(it) == null }) {
            return reject("O manifesto contém plataforma desconhecida.")
        }
        if (manifest.abi !in deviceAbis) return reject("O pacote não é compatível com a arquitetura deste aparelho.")
        if (manifest.license !in allowedLicenses) return reject("Licença ainda não aprovada para distribuição no aplicativo.")
        if (!shaPattern.matches(manifest.sha256)) return reject("Checksum SHA-256 ausente ou inválido.")
        if (manifest.sizeBytes !in 1..MAX_PACKAGE_BYTES) return reject("Tamanho do pacote fora do limite permitido.")

        val url = runCatching { URL(manifest.downloadUrl) }.getOrNull()
            ?: return reject("Endereço de download inválido.")
        if (url.protocol != "https" || url.host.isBlank() || url.userInfo != null ||
            url.port !in setOf(-1, 443)
        ) return reject("O pacote precisa ser servido por HTTPS em uma porta padrão.")
        return CorePackageValidation.Valid
    }

    fun verifySha256(fileBytes: ByteArray, expectedSha256: String): Boolean {
        if (!shaPattern.matches(expectedSha256)) return false
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(fileBytes)
            .joinToString("") { "%02x".format(it) }
        return actual.equals(expectedSha256, ignoreCase = true)
    }

    private fun reject(reason: String) = CorePackageValidation.Rejected(reason)
}

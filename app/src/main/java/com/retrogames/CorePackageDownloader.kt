package com.retrogames

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads only packages referenced by an authenticated catalog.
 * The catalog signature authenticates the manifest; SHA-256 and the exact
 * declared length are checked again while RetroGamesStorage writes atomically.
 */
object CorePackageDownloader {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000

    fun downloadAndStore(
        context: Context,
        manifest: CorePackageManifest,
        allowedHosts: Set<String>,
        connectionFactory: (URL) -> HttpURLConnection = { url ->
            url.openConnection() as? HttpURLConnection
                ?: throw IllegalStateException("Tipo de conexão não suportado.")
        }
    ): CorePackageStoreResult {
        val manifestValidation = CorePackagePolicy.validateManifest(
            manifest,
            android.os.Build.SUPPORTED_ABIS.toSet()
        )
        if (manifestValidation is CorePackageValidation.Rejected) {
            return CorePackageStoreResult.Rejected(manifestValidation.reason)
        }

        val url = runCatching { URL(manifest.downloadUrl) }.getOrNull()
            ?: return CorePackageStoreResult.Rejected("Endereço do pacote inválido.")
        if (!isAllowedDownloadUrl(url, allowedHosts)) {
            return CorePackageStoreResult.Rejected("Origem do pacote não autorizada.")
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = connectionFactory(url)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.setRequestProperty("User-Agent", "RetroGames-Android")

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                return if (status >= 500 || status == 429) {
                    CorePackageStoreResult.Failed("Servidor de pacotes temporariamente indisponível (HTTP $status).")
                } else {
                    CorePackageStoreResult.Rejected("Servidor de pacotes recusou o download (HTTP $status).")
                }
            }
            if (!isAllowedDownloadUrl(connection.url, allowedHosts)) {
                return CorePackageStoreResult.Rejected("O servidor redirecionou para uma origem não autorizada.")
            }
            val contentEncoding = connection.getHeaderField("Content-Encoding")
            if (!contentEncoding.isNullOrBlank() && !contentEncoding.equals("identity", ignoreCase = true)) {
                return CorePackageStoreResult.Rejected("Codificação de transferência não permitida.")
            }
            val contentLength = connection.getHeaderFieldLong("Content-Length", -1L)
            if (contentLength >= 0L && contentLength != manifest.sizeBytes) {
                return CorePackageStoreResult.Rejected("O tamanho informado pelo servidor não corresponde ao manifesto.")
            }

            connection.inputStream.use { input ->
                RetroGamesStorage.storeCorePackage(context, manifest, input)
            }
        } catch (_: Exception) {
            CorePackageStoreResult.Failed("Falha temporária durante o download do núcleo.")
        } finally {
            connection?.disconnect()
        }
    }

    internal fun isAllowedDownloadUrl(url: URL, allowedHosts: Set<String>): Boolean {
        if (allowedHosts.isEmpty()) return false
        if (!url.protocol.equals("https", ignoreCase = true)) return false
        if (url.host.isBlank() || url.userInfo != null) return false
        if (url.port !in setOf(-1, 443) || url.ref != null) return false
        return allowedHosts.any { it.equals(url.host, ignoreCase = true) }
    }
}

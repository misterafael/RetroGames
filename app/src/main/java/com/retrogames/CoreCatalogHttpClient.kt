package com.retrogames

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import org.bouncycastle.util.encoders.Base64

sealed interface CoreCatalogFetchResult {
    data class Verified(val payload: ByteArray, val catalogVersion: Long, val expiresAtEpochSeconds: Long) : CoreCatalogFetchResult
    data class Rejected(val reason: String) : CoreCatalogFetchResult
}

/**
 * Synchronous, bounded catalog fetcher. Call from a background thread.
 * It accepts only a caller-approved HTTPS host and never follows redirects.
 * The returned payload is authenticated but is not yet parsed or installed.
 */
class CoreCatalogHttpClient(
    private val allowedHosts: Set<String>,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 15_000,
    private val connectionFactory: (URL) -> HttpURLConnection = { url ->
        url.openConnection() as? HttpURLConnection
            ?: throw IllegalStateException("Tipo de conexão não suportado.")
    }
) {
    companion object {
        private const val MAX_ENVELOPE_BYTES = 2 * 1024 * 1024
        private const val MAX_PAYLOAD_BYTES = 1024 * 1024
    }

    fun fetch(endpoint: String): CoreCatalogFetchResult {
        if (!CoreCatalogEndpointPolicy.validate(endpoint, allowedHosts)) {
            return CoreCatalogFetchResult.Rejected("Origem do catálogo não autorizada.")
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = connectionFactory(URL(endpoint))
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs.coerceIn(1_000, 30_000)
            connection.readTimeout = readTimeoutMs.coerceIn(1_000, 30_000)
            connection.useCaches = false
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-cache")

            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                return CoreCatalogFetchResult.Rejected("Servidor do catálogo respondeu HTTP $status.")
            }
            val contentLength = connection.getHeaderFieldLong("Content-Length", -1L)
            if (contentLength > MAX_ENVELOPE_BYTES) {
                return CoreCatalogFetchResult.Rejected("Envelope do catálogo excede o limite permitido.")
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_ENVELOPE_BYTES) {
                        return CoreCatalogFetchResult.Rejected("Envelope do catálogo excede o limite permitido.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }

            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val payloadValue = json.opt("payloadBase64") as? String
                ?: return CoreCatalogFetchResult.Rejected("Envelope do catálogo malformado.")
            val signatureValue = json.opt("signatureBase64") as? String
                ?: return CoreCatalogFetchResult.Rejected("Envelope do catálogo malformado.")
            val keyIdValue = json.opt("keyId") as? String
                ?: return CoreCatalogFetchResult.Rejected("Envelope do catálogo malformado.")
            val versionValue = json.opt("catalogVersion") as? Number
                ?: return CoreCatalogFetchResult.Rejected("Envelope do catálogo malformado.")
            val expiryValue = json.opt("expiresAtEpochSeconds") as? Number
                ?: return CoreCatalogFetchResult.Rejected("Envelope do catálogo malformado.")
            val payload = Base64.decode(payloadValue)
            if (payload.isEmpty() || payload.size > MAX_PAYLOAD_BYTES) {
                return CoreCatalogFetchResult.Rejected("Conteúdo do catálogo vazio ou acima do limite.")
            }
            val envelope = SignedCoreCatalogEnvelope(
                payload = payload,
                signatureBase64 = signatureValue,
                keyId = keyIdValue,
                catalogVersion = versionValue.toLong(),
                expiresAtEpochSeconds = expiryValue.toLong()
            )
            if (!CoreCatalogSignatureVerifier.verifyEnvelope(envelope)) {
                return CoreCatalogFetchResult.Rejected("Assinatura ou validade do catálogo inválida.")
            }
            CoreCatalogFetchResult.Verified(payload, envelope.catalogVersion, envelope.expiresAtEpochSeconds)
        } catch (_: Exception) {
            CoreCatalogFetchResult.Rejected("Não foi possível obter ou validar o catálogo.")
        } finally {
            connection?.disconnect()
        }
    }
}

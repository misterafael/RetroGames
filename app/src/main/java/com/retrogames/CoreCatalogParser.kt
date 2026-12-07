package com.retrogames

import org.json.JSONArray
import org.json.JSONObject

data class ParsedCoreCatalog(
    val catalogVersion: Long,
    val packages: List<CorePackageManifest>
)

sealed interface CoreCatalogParseResult {
    data class Parsed(val catalog: ParsedCoreCatalog) : CoreCatalogParseResult
    data class Rejected(val reason: String) : CoreCatalogParseResult
}

/**
 * Strict parser for the exact payload bytes authenticated by Ed25519.
 * Parsing never downloads, extracts, stores, or loads a core.
 */
object CoreCatalogParser {
    private const val MAX_PACKAGES = 256
    private const val MAX_PLATFORM_IDS = 32
    private const val MAX_PAYLOAD_BYTES = 1024 * 1024

    fun parse(
        payload: ByteArray,
        expectedCatalogVersion: Long,
        deviceAbis: Set<String>
    ): CoreCatalogParseResult {
        if (payload.isEmpty() || payload.size > MAX_PAYLOAD_BYTES || expectedCatalogVersion <= 0L) {
            return reject("Conteúdo do catálogo inválido.")
        }

        return try {
            val root = JSONObject(String(payload, Charsets.UTF_8))
            if (!hasOnlyKeys(root, setOf("schemaVersion", "catalogVersion", "packages"))) {
                return reject("O catálogo contém campos desconhecidos.")
            }
            if (root.optLong("schemaVersion", -1L) != 1L) {
                return reject("Versão do formato do catálogo não suportada.")
            }
            if (root.optLong("catalogVersion", -1L) != expectedCatalogVersion) {
                return reject("A versão interna do catálogo não corresponde ao envelope assinado.")
            }

            val array = root.optJSONArray("packages")
                ?: return reject("Lista de pacotes ausente ou inválida.")
            if (array.length() > MAX_PACKAGES) return reject("O catálogo contém pacotes demais.")

            val packages = ArrayList<CorePackageManifest>(array.length())
            val ids = HashSet<String>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index)
                    ?: return reject("Entrada de pacote inválida.")
                if (!hasOnlyKeys(item, setOf(
                    "coreId", "version", "platformIds", "abi", "license",
                    "downloadUrl", "sha256", "sizeBytes"
                ))) return reject("Manifesto contém campos desconhecidos.")

                val coreId = requiredString(item, "coreId", 64) ?: return reject("Identificador do núcleo ausente ou inválido.")
                val version = requiredString(item, "version", 64) ?: return reject("Versão do núcleo ausente ou inválida.")
                val abi = requiredString(item, "abi", 32) ?: return reject("ABI ausente ou inválida.")
                val license = requiredString(item, "license", 64) ?: return reject("Licença ausente ou inválida.")
                val downloadUrl = requiredString(item, "downloadUrl", 2048) ?: return reject("Endereço de download ausente ou inválido.")
                val sha256 = requiredString(item, "sha256", 64) ?: return reject("SHA-256 ausente ou inválido.")
                val size = item.opt("sizeBytes") as? Number
                    ?: return reject("Tamanho do pacote ausente ou inválido.")
                val sizeDouble = size.toDouble()
                if (!sizeDouble.isFinite() || sizeDouble % 1.0 != 0.0 ||
                    sizeDouble < 1.0 || sizeDouble > Int.MAX_VALUE.toDouble() * 1024.0
                ) return reject("Tamanho do pacote fora do limite.")

                val platformArray = item.optJSONArray("platformIds")
                    ?: return reject("Plataformas ausentes ou inválidas.")
                if (platformArray.length() !in 1..MAX_PLATFORM_IDS) {
                    return reject("Quantidade de plataformas inválida.")
                }
                val platforms = LinkedHashSet<String>()
                for (platformIndex in 0 until platformArray.length()) {
                    val platform = platformArray.optString(platformIndex, "")
                    if (platform.isBlank() || platform.length > 64 || !platforms.add(platform)) {
                        return reject("Plataforma vazia, duplicada ou inválida.")
                    }
                }

                if (!ids.add(coreId)) return reject("O catálogo repete um identificador de núcleo.")
                val manifest = CorePackageManifest(
                    coreId = coreId,
                    version = version,
                    platformIds = platforms,
                    abi = abi,
                    license = license,
                    downloadUrl = downloadUrl,
                    sha256 = sha256,
                    sizeBytes = sizeDouble.toLong()
                )
                if (CorePackagePolicy.validateManifest(manifest, deviceAbis) !is CorePackageValidation.Valid) {
                    return reject("O manifesto de um núcleo não passou pela política de segurança.")
                }
                packages += manifest
            }

            CoreCatalogParseResult.Parsed(ParsedCoreCatalog(expectedCatalogVersion, packages))
        } catch (_: Exception) {
            reject("Não foi possível interpretar o catálogo.")
        }
    }

    private fun requiredString(json: JSONObject, key: String, maxLength: Int): String? {
        val value = json.opt(key) as? String ?: return null
        return value.takeIf { it.isNotBlank() && it.length <= maxLength }
    }

    private fun hasOnlyKeys(json: JSONObject, allowed: Set<String>): Boolean {
        val keys = json.keys()
        while (keys.hasNext()) if (keys.next() !in allowed) return false
        return true
    }

    private fun reject(reason: String) = CoreCatalogParseResult.Rejected(reason)
}

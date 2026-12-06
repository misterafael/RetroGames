package com.retrogames

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class CatalogGame(
    val title: String,
    val slug: String,
    val filename: String,
    val downloadUrl: String
)

object GameCatalog {
    private val allowedExtensions = setOf("gb", "gbc", "gba")

    private fun licenseAllowsDownload(value: String): Boolean {
        val license = value.trim().lowercase()
        if (license.isBlank()) return false
        return listOf(
            "mit", "bsd", "apache", "gpl", "lgpl", "mpl", "zlib",
            "public domain", "cc0", "cc-by", "isc", "unlicense"
        ).any { license.contains(it) }
    }

    /**
     * Pesquisa apenas no catálogo integrado de homebrew com licença permissiva.
     * A pesquisa avançada amplia a página consultada, mas a interface sempre
     * recebe no máximo quatro resultados, sem abrir navegador ou sites externos.
     */
    fun search(query: String, advanced: Boolean = false): List<CatalogGame> {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return emptyList()
        val encoded = Uri.encode(normalizedQuery)
        val pageElements = if (advanced) 40 else 10
        val connection = (URL("https://hh3.gbdev.io/api/search?title=$encoded&page=0&page_elements=$pageElements")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "RetroGames-Android")
        }
        return try {
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val entries = findEntriesArray(root) ?: return emptyList()
            buildList {
                for (index in 0 until entries.length()) {
                    val entry = entries.optJSONObject(index) ?: continue
                    val title = entry.optString("title").trim()
                    val slug = entry.optString("slug").trim()
                    val license = entry.optString("license")
                    val type = entry.optString("typetag").lowercase()
                    if (title.isBlank() || slug.isBlank() || !licenseAllowsDownload(license)) continue
                    if (type !in setOf("game", "homebrew", "demo")) continue
                    val files = entry.optJSONArray("files") ?: continue
                    val file = selectPlayableFile(files) ?: continue
                    val filename = file.optString("filename").trim()
                    val extension = filename.substringAfterLast('.', "").lowercase()
                    if (filename.isBlank() || extension !in allowedExtensions) continue
                    add(
                        CatalogGame(
                            title = title,
                            slug = slug,
                            filename = filename,
                            downloadUrl = "https://hh3.gbdev.io/api/entry/$slug/${Uri.encode(filename)}"
                        )
                    )
                }
            }
                .distinctBy { it.slug }
                .sortedWith(
                    compareBy<CatalogGame> { !it.title.equals(normalizedQuery, ignoreCase = true) }
                        .thenBy { !it.title.startsWith(normalizedQuery, ignoreCase = true) }
                        .thenBy { it.title.lowercase() }
                )
                .take(4)
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun findEntriesArray(root: JSONObject): JSONArray? {
        listOf("entries", "data", "items", "results").forEach { key ->
            root.optJSONArray(key)?.let { return it }
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            val array = root.optJSONArray(keys.next()) ?: continue
            if (array.length() == 0 || array.optJSONObject(0)?.has("slug") == true) return array
        }
        return null
    }

    private fun selectPlayableFile(files: JSONArray): JSONObject? {
        var fallback: JSONObject? = null
        for (index in 0 until files.length()) {
            val file = files.optJSONObject(index) ?: continue
            if (!file.optBoolean("playable", false)) continue
            if (file.optBoolean("default", false)) return file
            if (fallback == null) fallback = file
        }
        return fallback
    }
}

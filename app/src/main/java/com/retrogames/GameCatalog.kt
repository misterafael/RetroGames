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

    fun search(query: String): List<CatalogGame> {
        if (query.isBlank()) return emptyList()
        val encoded = Uri.encode(query.trim())
        val found = linkedMapOf<String, CatalogGame>()

        // O catálogo limita cada página a dez itens. Percorremos páginas seguintes
        // quando os primeiros resultados não possuem arquivo jogável/licença aberta.
        for (page in 0..4) {
            val connection = (URL("https://hh3.gbdev.io/api/search?title=$encoded&page=$page&page_elements=10")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 15000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "RetroGames-Android")
            }
            try {
                if (connection.responseCode !in 200..299) break
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val entries = findEntriesArray(root) ?: break
                if (entries.length() == 0) break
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
                    val encodedPath = filename.split('/').joinToString("/") { Uri.encode(it) }
                    val encodedSlug = Uri.encode(slug)
                    found.putIfAbsent(
                        slug,
                        CatalogGame(
                            title = title,
                            slug = slug,
                            filename = filename.substringAfterLast('/'),
                            downloadUrl = "https://hh3.gbdev.io/api/entry/" + encodedSlug + "/" + encodedPath
                        )
                    )
                    if (found.size >= 4) break
                }
                if (found.size >= 4) break
            } catch (_: Exception) {
                break
            } finally {
                connection.disconnect()
            }
        }
        return found.values.toList()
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

package com.retrogames

import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

private data class AvailableUpdate(
    val versionCode: Long,
    val versionName: String,
    val notes: String,
    val downloadUrl: String
)

@Composable
fun AppUpdateChecker(startDownloadOnOpen: Boolean = false, effectiveChannel: String? = null) {
    val context = LocalContext.current
    LaunchedEffect(effectiveChannel) {
        val channel = effectiveChannel ?: return@LaunchedEffect
        val update = withContext(Dispatchers.IO) {
            fetchAvailableUpdate(context.packageName, context.packageManager, channel)
        } ?: return@LaunchedEffect
        // A recusa apenas fecha a notificação atual. Não é persistida:
        // ao abrir o app novamente, a versão ainda pendente é oferecida outra vez.
        showUpdateAvailableNotification(
            context = context,
            versionName = update.versionName,
            versionCode = update.versionCode,
            downloadUrl = update.downloadUrl,
            notes = update.notes
        )
    }
}

private fun fetchAvailableUpdate(
    packageName: String,
    packageManager: PackageManager,
    effectiveChannel: String
): AvailableUpdate? {
    val connection = URL("https://api.github.com/repos/misterafael/RetroGames/releases?per_page=30")
        .openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        val wantsTest = effectiveChannel == "test"
        var selected: org.json.JSONObject? = null
        var selectedCode = -1L
        for (index in 0 until releases.length()) {
            val candidate = releases.optJSONObject(index) ?: continue
            if (candidate.optBoolean("draft", true) ||
                candidate.optBoolean("prerelease", false) != wantsTest) continue
            val code = candidate.optString("tag_name").removePrefix("v").toLongOrNull() ?: continue
            if (code > selectedCode) {
                selected = candidate
                selectedCode = code
            }
        }
        val release = selected ?: return null
        val currentCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo(packageName, 0).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
        }
        if (selectedCode <= currentCode) return null
        val assets = release.optJSONArray("assets") ?: return null
        var downloadUrl: String? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://github.com/")) {
                downloadUrl = url
                break
            }
        }
        val safeUrl = downloadUrl ?: return null
        AvailableUpdate(
            versionCode = selectedCode,
            versionName = release.optString("name").removePrefix("RetroGames ").ifBlank { release.optString("tag_name") },
            notes = release.optString("body").take(1000),
            downloadUrl = safeUrl
        )
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

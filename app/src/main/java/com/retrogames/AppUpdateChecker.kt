package com.retrogames

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(true) }
    var downloading by remember { mutableStateOf(false) }
    var dismissed by remember { mutableStateOf(false) }

    LaunchedEffect(effectiveChannel) {
        if (effectiveChannel == null) {
            checking = false
            return@LaunchedEffect
        }
        update = withContext(Dispatchers.IO) {
            fetchAvailableUpdate(context.packageName, context.packageManager, effectiveChannel)
        }
        checking = false
        val available = update
        if (startDownloadOnOpen && available != null) {
            downloading = true
            val result = withContext(Dispatchers.IO) { downloadUpdate(available.downloadUrl, context.cacheDir) }
            result.onSuccess {
                downloadedApk = it
                message = ""
            }.onFailure {
                message = "Não foi possível baixar a atualização. Verifique a conexão e tente novamente."
            }
            downloading = false
        }
    }

    val currentUpdate = update
    if (currentUpdate != null && !dismissed) {
        AlertDialog(
            onDismissRequest = { if (!downloading) dismissed = true },
            title = { Text(if (downloadedApk == null) "Atualização disponível" else "Atualização pronta") },
            text = {
                Text(
                    when {
                        downloading -> "Baixando RetroGames — aguarde..."
                        downloadedApk != null -> "A versão ${currentUpdate.versionName} foi baixada. Toque em Instalar para continuar."
                        message.isNotBlank() -> message
                        else -> "A versão ${currentUpdate.versionName} está disponível. Seus jogos e partidas salvas serão mantidos durante a atualização.\n\n${currentUpdate.notes}".trim()
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !downloading,
                    onClick = {
                        val apk = downloadedApk
                        if (apk != null) {
                            val canInstall = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                                context.packageManager.canRequestPackageInstalls()
                            if (!canInstall) {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                                message = "Autorize o RetroGames a instalar atualizações nas configurações. Depois volte e toque em Instalar novamente."
                            } else {
                                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
                                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/vnd.android.package-archive")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(installIntent)
                            }
                        } else {
                            downloading = true
                            message = ""
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    downloadUpdate(currentUpdate.downloadUrl, context.cacheDir)
                                }
                                result.onSuccess {
                                    downloadedApk = it
                                    message = ""
                                }.onFailure {
                                    message = "Não foi possível baixar a atualização. Verifique a conexão e tente novamente."
                                }
                                downloading = false
                            }
                        }
                    }
                ) { Text(if (downloadedApk != null) "Instalar" else "Atualizar agora") }
            },
            dismissButton = {
                TextButton(enabled = !downloading, onClick = { dismissed = true }) {
                    Text(if (downloadedApk != null) "Fechar" else "Mais tarde")
                }
            }
        )
    }
}

private fun fetchAvailableUpdate(packageName: String, packageManager: android.content.pm.PackageManager, effectiveChannel: String): AvailableUpdate? {
    val connection = (URL("https://api.github.com/repos/misterafael/RetroGames/releases?per_page=20").openConnection() as HttpURLConnection)
    return try {
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        val wantsTest = effectiveChannel == "test"
        var json: JSONObject? = null
        for (index in 0 until releases.length()) {
            val candidate = releases.optJSONObject(index) ?: continue
            if (!candidate.optBoolean("draft", true) && candidate.optBoolean("prerelease", false) == wantsTest) {
                json = candidate
                break
            }
        }
        val release = json ?: return null
        val tag = release.optString("tag_name")
        val releaseCode = tag.removePrefix("v").toLongOrNull() ?: return null
        val currentCode = if (Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo(packageName, 0).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionCode.toLong()
        }
        if (releaseCode <= currentCode) return null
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
            versionCode = releaseCode,
            versionName = release.optString("name").ifBlank { tag },
            notes = release.optString("body").take(1200).ifBlank { "Melhorias e correções." },
            downloadUrl = safeUrl
        )
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

private fun downloadUpdate(downloadUrl: String, cacheDir: File): Result<File> = runCatching {
    require(downloadUrl.startsWith("https://github.com/")) { "URL de atualização inválida" }
    val directory = File(cacheDir, "updates").apply { mkdirs() }
    val destination = File(directory, "RetroGames-update.apk")
    val temporary = File(directory, "RetroGames-update.apk.part")
    val connection = (URL(downloadUrl).openConnection() as HttpURLConnection)
    try {
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept", "application/octet-stream")
        check(connection.responseCode == HttpURLConnection.HTTP_OK) { "Falha HTTP ao baixar APK" }
        val length = connection.contentLengthLong
        check(length <= 300L * 1024L * 1024L) { "APK excede o limite permitido" }
        connection.inputStream.use { input ->
            temporary.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= 300L * 1024L * 1024L) { "APK excede o limite permitido" }
                    output.write(buffer, 0, count)
                }
            }
        }
        check(temporary.length() > 0L) { "Arquivo APK vazio" }
        if (destination.exists()) destination.delete()
        check(temporary.renameTo(destination)) { "Não foi possível finalizar o APK" }
        destination
    } finally {
        connection.disconnect()
        temporary.delete()
    }
}

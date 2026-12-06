package com.retrogames

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun RetroGamesUpdateBanner(version: String, downloadUrl: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    val prefs = remember { context.getSharedPreferences("retrogames_updates", Context.MODE_PRIVATE) }
    var downloadId by remember { mutableStateOf<Long?>(prefs.getLong("active_download_id", -1L).takeIf { it > 0L }) }
    var progress by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var apkFile by remember { mutableStateOf<File?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun enqueueDownload() {
        if (downloadId != null || !downloadUrl.startsWith("https://")) return
        runCatching {
            val target = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "RetroGames-update.apk")
            target.parentFile?.mkdirs()
            if (target.exists()) target.delete()
            val request = DownloadManager.Request(Uri.parse(downloadUrl))
                .setTitle("Atualização do RetroGames")
                .setDescription("Baixando a nova versão")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "RetroGames-update.apk")
            val id = manager.enqueue(request)
            prefs.edit().putLong("active_download_id", id).putBoolean("start_download_when_ready", false).apply()
            progress = 0
            errorText = null
            statusText = "Preparando download…"
            downloadId = id
        }.onFailure { errorText = "Não foi possível iniciar o download: " + it.message }
    }

    LaunchedEffect(version, downloadUrl) {
        if (prefs.getBoolean("start_download_when_ready", false)) enqueueDownload()
    }

    fun openInstaller(file: File) {
        check(file.exists() && file.length() > 0L) { "Arquivo APK não encontrado." }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val file = apkFile
        if (file != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls())) {
            runCatching { openInstaller(file) }.onFailure { errorText = "Não foi possível abrir a instalação: ${it.message}" }
        }
    }

    LaunchedEffect(downloadId) {
        val id = downloadId ?: return@LaunchedEffect
        while (true) {
            var finished = false
            val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            cursor?.use {
                if (it.moveToFirst()) {
                    val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val totalColumn = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val doneColumn = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val total = if (totalColumn >= 0) it.getLong(totalColumn) else -1L
                    val done = if (doneColumn >= 0) it.getLong(doneColumn) else 0L
                    progress = if (total > 0L) ((done * 100L) / total).toInt().coerceIn(0, 100) else 0
                    when (status) {
                        DownloadManager.STATUS_PENDING -> statusText = "Preparando download…"
                        DownloadManager.STATUS_RUNNING -> statusText = "Baixando RetroGames…"
                        DownloadManager.STATUS_PAUSED -> statusText = "Download pausado pela conexão…"
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "RetroGames-update.apk")
                            if (file.exists() && file.length() > 0L) {
                                apkFile = file
                                progress = 100
                                statusText = "Download concluído. Abrindo instalação…"
                                prefs.edit().remove("active_download_id").apply()
                                downloadId = null
                                finished = true
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                                    statusText = "Autorize a instalação do RetroGames. Depois volte ao aplicativo."
                                    installPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                                } else {
                                    runCatching { openInstaller(file) }.onFailure { errorText = "Não foi possível abrir a instalação: ${it.message}" }
                                }
                            } else {
                                errorText = "O download terminou, mas o APK não foi localizado."
                                prefs.edit().remove("active_download_id").apply()
                                downloadId = null
                                finished = true
                            }
                        }
                        DownloadManager.STATUS_FAILED -> {
                            val reasonColumn = it.getColumnIndex(DownloadManager.COLUMN_REASON)
                            val reason = if (reasonColumn >= 0) it.getInt(reasonColumn) else 0
                            errorText = "Falha no download (código $reason). Toque em Baixar para tentar novamente."
                            prefs.edit().remove("active_download_id").apply()
                            downloadId = null
                            finished = true
                        }
                    }
                } else {
                    errorText = "O download não foi encontrado. Tente novamente."
                    prefs.edit().remove("active_download_id").apply()
                    downloadId = null
                    finished = true
                }
            }
            if (finished) break
            delay(500)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF263B38)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Nova versão disponível", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("RetroGames $version", color = Color(0xFFB8C0D4), fontSize = 12.sp)
                }
                if (downloadId == null && apkFile == null) {
                    TextButton(onClick = onDismiss) { Text("Depois", color = Color.White) }
                }
            }
            if (downloadId != null) {
                Text(statusText ?: "Preparando download…", color = Color.White, fontSize = 12.sp)
                LinearProgressIndicator(progress = progress / 100f, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Text("$progress%", color = Color(0xFFB8C0D4), fontSize = 11.sp)
            } else if (apkFile == null) {
                Button(
                    enabled = downloadUrl.startsWith("https://") || downloadUrl.startsWith("http://"),
                    onClick = { enqueueDownload() }
                ) { Text("Baixar atualização") }
            } else {
                Text(statusText ?: "Download concluído.", color = Color.White, fontSize = 12.sp)
                Button(onClick = {
                    val file = apkFile
                    if (file != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                        installPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                    } else if (file != null) runCatching { openInstaller(file) }
                        .onFailure { errorText = "Não foi possível abrir a instalação: ${it.message}" }
                }) { Text("Instalar atualização") }
            }
            if (!errorText.isNullOrBlank()) {
                Text(errorText!!, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

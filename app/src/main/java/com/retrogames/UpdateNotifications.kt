package com.retrogames

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val UPDATE_CHANNEL_ID = "retrogames_updates"
private const val ACTION_DOWNLOAD = "com.retrogames.UPDATE_DOWNLOAD"
private const val ACTION_DECLINE = "com.retrogames.UPDATE_DECLINE"
private const val ACTION_INSTALL = "com.retrogames.UPDATE_INSTALL"
private const val EXTRA_URL = "download_url"
private const val EXTRA_VERSION = "version_name"
private const val EXTRA_CODE = "version_code"

internal fun showUpdateAvailableNotification(
    context: Context,
    versionName: String,
    versionCode: Long,
    downloadUrl: String,
    notes: String = ""
) {
    ensureUpdateNotificationChannel(context)
    val notificationId = updateNotificationId(versionCode)
    val downloadIntent = Intent(context, UpdateNotificationActionReceiver::class.java).apply {
        action = ACTION_DOWNLOAD
        putExtra(EXTRA_URL, downloadUrl)
        putExtra(EXTRA_VERSION, versionName)
        putExtra(EXTRA_CODE, versionCode)
    }
    val declineIntent = Intent(context, UpdateNotificationActionReceiver::class.java).apply {
        action = ACTION_DECLINE
        putExtra(EXTRA_CODE, versionCode)
    }
    val downloadPending = android.app.PendingIntent.getBroadcast(
        context, notificationId * 10 + 1, downloadIntent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
    )
    val declinePending = android.app.PendingIntent.getBroadcast(
        context, notificationId * 10 + 2, declineIntent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
    )
    val detail = notes.take(300).ifBlank { "Toque em Baixar quando quiser instalar a atualização." }
    val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("RetroGames $versionName disponível")
        .setContentText(detail)
        .setStyle(NotificationCompat.BigTextStyle().bigText("$detail\nA versão atual continuará instalada até você concluir a atualização."))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(false)
        .addAction(android.R.drawable.stat_sys_download, "Baixar", downloadPending)
        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Não baixar", declinePending)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(notificationId, notification) }
}

private fun ensureUpdateNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
            UPDATE_CHANNEL_ID, "Atualizações do RetroGames", NotificationManager.IMPORTANCE_HIGH
        ).apply { description = "Avisos e progresso das atualizações do RetroGames" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}

private fun updateNotificationId(versionCode: Long): Int =
    (versionCode % (Int.MAX_VALUE - 1000)).toInt().coerceAtLeast(1)

class UpdateNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val versionCode = intent.getLongExtra(EXTRA_CODE, 0L)
        val notificationId = updateNotificationId(versionCode)
        when (intent.action) {
            ACTION_DECLINE -> {
                // Não grava recusa permanente: a próxima abertura consulta e oferece novamente.
                NotificationManagerCompat.from(context).cancel(notificationId)
            }
            ACTION_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return
                val version = intent.getStringExtra(EXTRA_VERSION) ?: "atualização"
                if (!url.startsWith("https://github.com/")) return
                val request = OneTimeWorkRequestBuilder<UpdateApkDownloadWorker>()
                    .setInputData(Data.Builder()
                        .putString(EXTRA_URL, url)
                        .putString(EXTRA_VERSION, version)
                        .putLong(EXTRA_CODE, versionCode)
                        .build())
                    .build()
                WorkManager.getInstance(context).enqueue(request)
                NotificationManagerCompat.from(context).cancel(notificationId)
            }
            ACTION_INSTALL -> {
                val path = intent.getStringExtra("apk_path") ?: return
                val apk = File(path)
                if (!apk.isFile) return
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(install) }
            }
        }
    }
}

class UpdateApkDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(EXTRA_URL) ?: return@withContext Result.failure()
        val version = inputData.getString(EXTRA_VERSION) ?: "nova versão"
        val code = inputData.getLong(EXTRA_CODE, 0L)
        if (!url.startsWith("https://github.com/")) return@withContext Result.failure()
        val id = updateNotificationId(code)
        ensureUpdateNotificationChannel(applicationContext)
        val manager = NotificationManagerCompat.from(applicationContext)
        val builder = NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Baixando RetroGames $version")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
        try {
            manager.notify(id, builder.build())
            val directory = File(applicationContext.cacheDir, "updates").apply { mkdirs() }
            val apk = File(directory, "RetroGames-$code.apk")
            val temporary = File(directory, "RetroGames-$code.apk.part")
            val connection = (URL(url).openConnection() as HttpURLConnection)
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("Accept", "application/octet-stream")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }
                val length = connection.contentLengthLong
                require(length in 1L..(300L * 1024L * 1024L)) { "Tamanho de APK inválido" }
                var total = 0L
                connection.inputStream.use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= 300L * 1024L * 1024L) { "APK excede o limite" }
                            output.write(buffer, 0, count)
                            val percent = ((total * 100) / length).toInt().coerceIn(0, 100)
                            builder.setProgress(100, percent, false)
                                .setContentText("$percent%")
                            manager.notify(id, builder.build())
                        }
                    }
                }
                require(temporary.length() == length) { "Download incompleto" }
                if (apk.exists()) apk.delete()
                check(temporary.renameTo(apk)) { "Não foi possível finalizar o APK" }
            } finally {
                connection.disconnect()
                temporary.delete()
            }
            val installIntent = Intent(applicationContext, UpdateNotificationActionReceiver::class.java).apply {
                action = ACTION_INSTALL
                putExtra("apk_path", apk.absolutePath)
                putExtra(EXTRA_CODE, code)
            }
            val installPending = android.app.PendingIntent.getBroadcast(
                applicationContext, id * 10 + 3, installIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            manager.notify(id, NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("RetroGames $version pronto")
                .setContentText("Download concluído. Toque em Instalar.")
                .setAutoCancel(false)
                .addAction(android.R.drawable.stat_sys_download_done, "Instalar", installPending)
                .build())
            Result.success()
        } catch (_: Exception) {
            manager.notify(id, NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("Falha ao baixar RetroGames")
                .setContentText("Abra o aplicativo para tentar novamente.")
                .setAutoCancel(true)
                .build())
            Result.retry()
        }
    }
}

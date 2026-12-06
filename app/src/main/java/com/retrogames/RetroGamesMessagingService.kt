package com.retrogames

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class RetroGamesMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: "Nova atualização do RetroGames"
        val body = message.notification?.body ?: message.data["body"] ?: "Uma nova versão está disponível."
        // Guarda os dados para a faixa aparecer dentro do app, mesmo se ele já estiver aberto.
        getSharedPreferences("retrogames_updates", MODE_PRIVATE).edit()
            .putString("pending_version", message.data["version"].orEmpty())
            .putString("pending_download_url", message.data["download_url"].orEmpty())
            .putString("pending_release_url", message.data["release_url"].orEmpty())
            .apply()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "OPEN_RETROGAMES_UPDATE"
            putExtra("update_version", message.data["version"].orEmpty())
            putExtra("update_download_url", message.data["download_url"].orEmpty())
            putExtra("update_release_url", message.data["release_url"].orEmpty())
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openPendingIntent = PendingIntent.getActivity(this, 7102, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val downloadIntent = Intent(this, MainActivity::class.java).apply {
            action = "START_RETROGAMES_DOWNLOAD"
            putExtra("update_version", message.data["version"].orEmpty())
            putExtra("update_download_url", message.data["download_url"].orEmpty())
            putExtra("update_release_url", message.data["release_url"].orEmpty())
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val downloadPendingIntent = PendingIntent.getActivity(this, 7103, downloadIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Atualizações do RetroGames", NotificationManager.IMPORTANCE_HIGH).apply { description = "Avisos de novas versões do RetroGames" })
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.stat_sys_download, "Baixar", downloadPendingIntent).build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
    }
    companion object { private const val CHANNEL_ID = "retrogames_updates"; private const val NOTIFICATION_ID = 7102 }
}
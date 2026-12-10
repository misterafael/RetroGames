package com.retrogames

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class RetroGamesMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val channel = data["channel"] ?: return
        val installedChannel = runCatching { resolveInstalledReleaseChannel(applicationContext) }.getOrNull()
        if (installedChannel != channel) return

        val downloadUrl = data["download_url"] ?: return
        val tag = data["version"] ?: return
        val versionCode = tag.removePrefix("v").toLongOrNull() ?: return
        val versionName = data["version_name"] ?: tag
        val notes = data["body"] ?: "Uma nova versão está disponível."
        showUpdateAvailableNotification(
            context = this,
            versionName = versionName,
            versionCode = versionCode,
            downloadUrl = downloadUrl,
            notes = notes
        )
    }
}

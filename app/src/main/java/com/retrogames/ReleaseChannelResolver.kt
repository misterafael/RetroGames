package com.retrogames

import android.content.Context
import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * The signed APK is first released to beta. After the owner promotes that same
 * GitHub Release, this lookup changes the installed APK to the public channel
 * without rebuilding it. If a signed build cannot be verified online, fail
 * closed: do not expose beta administration or subscribe to update topics.
 */
fun resolveInstalledReleaseChannel(context: Context): String? {
    if (BuildConfig.BUILD_TYPE == "debug") return BuildConfig.UPDATE_CHANNEL

    val versionCode = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    } catch (_: Exception) {
        return null
    }

    val connection = try {
        URL("https://api.github.com/repos/misterafael/RetroGames/releases/tags/v$versionCode")
            .openConnection() as HttpURLConnection
    } catch (_: Exception) {
        return null
    }

    return try {
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        if (release.optString("tag_name") != "v$versionCode") return null
        if (release.optBoolean("prerelease", false)) "test" else "public"
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

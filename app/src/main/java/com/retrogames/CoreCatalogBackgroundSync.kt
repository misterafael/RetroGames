package com.retrogames

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Schedules low-frequency catalog discovery only after trust configuration exists. */
object CoreCatalogBackgroundSync {
    private const val UNIQUE_WORK_NAME = "retrogames_signed_core_catalog_sync"

    fun scheduleIfConfigured(context: Context): Boolean {
        if (!CoreCatalogRuntimeConfig.isReady()) return false

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<CoreCatalogSyncWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        return true
    }
}

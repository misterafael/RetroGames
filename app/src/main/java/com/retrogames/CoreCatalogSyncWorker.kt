package com.retrogames

import android.content.Context
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Discovers signed manifests and downloads approved packages on an unmetered network. */
class CoreCatalogSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {
    override fun doWork(): Result {
        if (!CoreCatalogRuntimeConfig.isReady()) return Result.success()

        val client = CoreCatalogHttpClient(
            allowedHosts = CoreCatalogRuntimeConfig.ALLOWED_HOSTS
        )
        val discovery = CoreCatalogDiscovery(
            fetchCatalog = client::fetch,
            deviceAbis = Build.SUPPORTED_ABIS.toSet()
        )

        return when (val result = discovery.discover(CoreCatalogRuntimeConfig.ENDPOINT)) {
            is CoreCatalogDiscoveryResult.Available -> {
                for (manifest in result.catalog.packages) {
                    val stored = CorePackageDownloader.downloadAndStore(
                        context = applicationContext,
                        manifest = manifest,
                        allowedHosts = CoreCatalogRuntimeConfig.ALLOWED_HOSTS
                    )
                    val archiveName = when (stored) {
                        is CorePackageStoreResult.Stored -> stored.fileName
                        is CorePackageStoreResult.AlreadyStored -> stored.fileName
                        is CorePackageStoreResult.Rejected -> return Result.failure()
                        is CorePackageStoreResult.Failed -> return Result.retry()
                    }

                    when (CoreArchiveInstaller.installStored(
                        context = applicationContext,
                        archiveName = archiveName,
                        manifest = manifest
                    )) {
                        is CoreArchiveInstallResult.Installed,
                        is CoreArchiveInstallResult.InstalledSaf,
                        CoreArchiveInstallResult.AlreadyInstalled -> Unit
                        is CoreArchiveInstallResult.Rejected -> return Result.failure()
                        is CoreArchiveInstallResult.Failed -> return Result.retry()
                    }
                }
                applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_CATALOG_VERSION, result.catalog.catalogVersion)
                    .putLong(KEY_LAST_SUCCESS_EPOCH_SECONDS, System.currentTimeMillis() / 1_000L)
                    .apply()
                Result.success()
            }
            is CoreCatalogDiscoveryResult.Rejected -> Result.success()
        }
    }

    companion object {
        const val PREFERENCES = "retrogames_core_catalog"
        const val KEY_LAST_CATALOG_VERSION = "last_catalog_version"
        const val KEY_LAST_SUCCESS_EPOCH_SECONDS = "last_success_epoch_seconds"
    }
}

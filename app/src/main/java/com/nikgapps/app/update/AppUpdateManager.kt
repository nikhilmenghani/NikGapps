package com.nikgapps.app.update

import android.content.Context
import android.os.Environment
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nikgapps.app.utils.NotificationUtility
import com.nikgapps.app.utils.network.VersionFetcher
import com.nikgapps.app.utils.worker.DownloadWorker
import com.nikgapps.dumps.getCurrentVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

object AppUpdateManager {
    private const val PERIODIC_WORK = "nikgapps_periodic_update_check"
    private const val STARTUP_WORK = "nikgapps_startup_update_check"
    private const val DOWNLOAD_WORK = "nikgapps_app_update_download"
    private val downloadLock = Mutex()
    private val updateVersion = Regex("[0-9]+(?:\\.[0-9]+){1,2}")

    fun scheduleChecks(context: Context, intervalHours: Int) {
        val workManager = WorkManager.getInstance(context)
        if (intervalHours <= 0) {
            workManager.cancelUniqueWork(PERIODIC_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            intervalHours.toLong(), TimeUnit.HOURS
        ).setConstraints(networkConstraints()).build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request
        )
    }

    fun checkOnAppStart(context: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
            .setConstraints(networkConstraints()).build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            STARTUP_WORK, ExistingWorkPolicy.KEEP, request
        )
    }

    suspend fun enqueueDownload(context: Context, version: String, url: String): UUID = downloadLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val manager = WorkManager.getInstance(context)
                val existing = manager.getWorkInfosForUniqueWork(DOWNLOAD_WORK).get()
                existing.firstOrNull { !it.state.isFinished }?.let { return@withContext it.id }
                existing.firstOrNull { it.isReadyUpdate(version) }?.let {
                    NotificationUtility.showUpdateReady(context, version)
                    return@withContext it.id
                }

                val request = OneTimeWorkRequestBuilder<DownloadWorker>().setInputData(
                    workDataOf(
                        DownloadWorker.DOWNLOAD_URL_KEY to url,
                        DownloadWorker.DEST_FILE_PATH_KEY to downloadedApk(context, version).absolutePath,
                        DownloadWorker.DOWNLOAD_TYPE_KEY to DownloadWorker.DOWNLOAD_TYPE_APK,
                        DownloadWorker.VERSION_KEY to version
                    )
                ).setConstraints(networkConstraints()).addTag(versionTag(version)).build()
                NotificationUtility.showUpdateProgress(context, version, "Waiting to download…")
                manager.enqueueUniqueWork(DOWNLOAD_WORK, ExistingWorkPolicy.KEEP, request).result.get()
                request.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                NotificationUtility.showUpdateFailed(context, version)
                throw error
            }
        }
    }

    suspend fun announceUpdate(context: Context, version: String) = downloadLock.withLock {
        withContext(Dispatchers.IO) {
            val existing = WorkManager.getInstance(context).getWorkInfosForUniqueWork(DOWNLOAD_WORK).get()
            when {
                existing.any { !it.state.isFinished } -> Unit
                existing.any { it.isReadyUpdate(version) } -> NotificationUtility.showUpdateReady(context, version)
                existing.any { it.state == WorkInfo.State.FAILED && versionTag(version) in it.tags } ->
                    NotificationUtility.showUpdateFailed(context, version)
                else -> NotificationUtility.showUpdateAvailable(context, version)
            }
        }
    }

    internal suspend fun downloadFromNotification(context: Context, version: String) {
        if (!isValidVersion(version) || !VersionFetcher.isNewer(version, getCurrentVersion(context))) return
        try {
            enqueueDownload(context, version, VersionFetcher.downloadUrl(version))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { /* enqueueDownload has already posted the retry action. */ }
    }

    internal fun isValidVersion(version: String) = updateVersion.matches(version)

    fun downloadedApk(context: Context, version: String): File {
        require(isValidVersion(version)) { "Invalid update version" }
        val directory = checkNotNull(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS))
        return File(directory, "NikGapps-v$version.apk")
    }

    private fun versionTag(version: String) = "$DOWNLOAD_WORK:$version"

    private fun WorkInfo.isReadyUpdate(version: String) = state == WorkInfo.State.SUCCEEDED &&
        versionTag(version) in tags && outputData.getString(DownloadWorker.OUTPUT_APK_PATH_KEY)?.let { File(it).isFile } == true

    private fun networkConstraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED).build()
}

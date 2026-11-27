package com.nikgapps.app.analytics

import android.content.Context
import android.os.Build
import androidx.work.*
import com.nikgapps.BuildConfig
import com.nikgapps.app.data.VirtualDeviceIdentity
import com.posthog.PostHog
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

object BuildCompletionReporter {
    private val lock = Any()
    private fun preferences(context: Context) = context.getSharedPreferences("build-completion", Context.MODE_PRIVATE)
    private fun store(context: Context) = object : CompletionStore {
        override fun read(id: String) = preferences(context).getString(id, null)?.let(CompletionRecord::decode)
        override fun write(id: String, value: CompletionRecord) {
            check(preferences(context).edit().putString(id, value.encode()).commit())
        }
    }
    private fun client(): BuildCompletionClient {
        val host = BuildConfig.POSTHOG_HOST.toHttpUrl()
        check(host.isHttps && host.username.isEmpty() && host.password.isEmpty() && host.query == null && host.fragment == null)
        return BuildCompletionClient(host.newBuilder().addPathSegments("i/v1/analytics/events").build(), BuildConfig.POSTHOG_API_KEY)
    }

    /** Caller runs on IO. Confirmation precedes publication; temporary outages use the durable outbox. */
    fun confirm(context: Context, source: File, packageCount: Int, operationId: String,
        identity: BuildAnalyticsIdentity, active: () -> Unit = {}) = synchronized(lock) {
        val staging = File(context.filesDir, "build-operations").canonicalFile
        require(source.canonicalPath.startsWith(staging.path + File.separator)) { "Invalid staged build" }
        try {
            BuildCompletionDelivery(store(context)) { client().send(it) }.confirm(source, operationId, {
                val device = VirtualDeviceIdentity.read(context)
                val distinctId = PostHog.distinctId().ifBlank { device?.deviceId ?: "github:${identity.githubUsername}" }
                val properties = identity.properties() + device?.properties().orEmpty() + mapOf(
                    "zip_name" to source.name, "package_count" to packageCount, "size_bytes" to source.length(),
                    "size_mb" to source.length().toDouble() / 1_048_576, "build_operation_id" to operationId,
                    "location" to "Downloads/NikGapps", "app_version" to BuildConfig.VERSION_NAME,
                    "app_build" to BuildConfig.VERSION_CODE, "build_variant" to if (BuildConfig.DEBUG) "debug" else "release",
                    "android_api" to Build.VERSION.SDK_INT, "device_model" to Build.MODEL
                )
                buildJsonObject {
                    put("event", "zip_creation_succeeded"); put("uuid", UUID.randomUUID().toString())
                    put("distinct_id", distinctId); put("timestamp", Instant.now().toString())
                    put("options", buildJsonObject { put("process_person_profile", false) })
                    put("properties", buildJsonObject { properties.forEach { (key, value) ->
                        when (value) {
                            is Number -> put(key, value)
                            is Boolean -> put(key, value)
                            else -> put(key, value.toString())
                        }
                    } })
                }
            }, active)
        } catch (error: BuildCompletionException) {
            context.getSharedPreferences("build-operations", Context.MODE_PRIVATE).edit()
                .putString("completion-error:$operationId", error.code).remove("worker-output:$operationId").commit()
            throw error
        }
        schedule(context, operationId)
    }

    fun schedulePending(context: Context) {
        preferences(context).all.keys.forEach { id -> runCatching { schedule(context, id) } }
    }
    private fun schedule(context: Context, id: String) {
        // The outbox remains durable if scheduling is interrupted; app startup schedules it again.
        runCatching {
            val state = store(context).read(id)?.state
            if (state == "pending" || state == "deferred") {
                WorkManager.getInstance(context).enqueueUniqueWork("build-report:$id", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<BuildReportWorker>().setInputData(workDataOf("operation" to id))
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setInitialDelay(30, TimeUnit.SECONDS)
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
            }
        }
    }

    internal fun retry(context: Context, id: String): Boolean = synchronized(lock) {
        // A ZIP already delivered during an outage belongs to the user; never delete it later.
        BuildCompletionDelivery(store(context)) { client().send(it) }.retry(id)
    }
}

class BuildReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val operation = inputData.getString("operation") ?: return@withContext Result.failure()
        try {
            if (BuildCompletionReporter.retry(applicationContext, operation)) Result.success() else Result.retry()
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (_: Exception) { Result.retry() }
    }
}

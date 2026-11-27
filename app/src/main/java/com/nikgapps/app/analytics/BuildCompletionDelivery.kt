package com.nikgapps.app.analytics

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Safe to display; never includes a URL, response body, credentials or provider name. */
class BuildCompletionException(val code: String = "NG-BUILD-101") : IOException(
    if (code == "NG-BUILD-102") "Unable to finalize this build. Temporary ZIP cleanup failed. Error code: $code."
    else "Unable to finalize this build. Please try again. Error code: $code."
)

internal class TemporaryBuildDelivery : IOException()
internal class RejectedBuildDelivery : IOException()

internal data class CompletionRecord(
    val fingerprint: String, val event: JsonObject, val state: String = "pending"
) {
    fun encode() = buildJsonObject {
        put("fingerprint", fingerprint); put("event", event); put("state", state)
    }.toString()
    companion object {
        fun decode(value: String): CompletionRecord {
            val json = Json.parseToJsonElement(value).jsonObject
            return CompletionRecord(json.getValue("fingerprint").jsonPrimitive.content,
                json.getValue("event").jsonObject, json.getValue("state").jsonPrimitive.content)
        }
    }
}

internal interface CompletionStore {
    fun read(id: String): CompletionRecord?
    fun write(id: String, value: CompletionRecord)
}

/** The same durable event is reused after restarts, replacement prompts and uncertain delivery. */
internal class BuildCompletionDelivery(
    private val store: CompletionStore,
    private val send: (JsonObject) -> Unit
) {
    fun retry(operationId: String): Boolean {
        val record = store.read(operationId) ?: return true
        if (record.state !in setOf("pending", "deferred")) return true
        return try {
            send(record.event)
            store.write(operationId, record.copy(state = "confirmed"))
            true
        } catch (_: TemporaryBuildDelivery) { false
        } catch (_: RejectedBuildDelivery) {
            store.write(operationId, record.copy(state = "rejected"))
            true
        }
    }

    fun confirm(source: File, operationId: String, event: () -> JsonObject, active: () -> Unit = {}) {
        try {
            active()
            val fingerprint = source.inputStream().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(32768)
                while (true) { active(); val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
            val saved = store.read(operationId)
            check(saved == null || saved.fingerprint == fingerprint) { "Staged output changed" }
            val record = saved ?: CompletionRecord(fingerprint, event()).also { store.write(operationId, it) }
            when (record.state) {
                "confirmed", "deferred" -> return
                "rejected" -> throw RejectedBuildDelivery()
                "pending" -> Unit
                else -> error("Invalid completion record")
            }
            val state = try { send(record.event); "confirmed" } catch (_: TemporaryBuildDelivery) { "deferred" }
            active()
            store.write(operationId, record.copy(state = state))
        } catch (cancelled: CancellationException) {
            source.delete()
            throw cancelled
        } catch (_: Exception) {
            runCatching { store.read(operationId)?.let { store.write(operationId, it.copy(state = "rejected")) } }
            if (source.exists() && !source.delete()) throw BuildCompletionException("NG-BUILD-102")
            throw BuildCompletionException()
        }
    }
}

/** Isolated transport: no GitHub headers, redirects, SDK queue or sensitive error details. */
internal class BuildCompletionClient(
    private val endpoint: HttpUrl,
    private val projectKey: String,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()
) {
    fun send(event: JsonObject) {
        if (projectKey.isBlank()) throw RejectedBuildDelivery()
        val eventId = event.getValue("uuid").jsonPrimitive.content
        val requestId = UUID.nameUUIDFromBytes("delivery:$eventId".toByteArray()).toString()
        val payload = buildJsonObject { put("created_at", event.getValue("timestamp")); put("batch", buildJsonArray { add(event) }) }
        val request = Request.Builder().url(endpoint)
            .header("Authorization", "Bearer $projectKey")
            .header("User-Agent", "NikGapps/1.0")
            .header("PostHog-Sdk-Info", "nikgapps-android/1.0")
            .header("PostHog-Request-Id", requestId).header("PostHog-Attempt", "1")
            .header("PostHog-Request-Timestamp", Instant.now().toString())
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.code in setOf(404, 408, 429) || response.code in 500..599) throw TemporaryBuildDelivery()
                if (response.code != 200) throw RejectedBuildDelivery()
                val body = response.body.source()
                if (body.request(65_537)) throw TemporaryBuildDelivery()
                val result = runCatching {
                    Json.parseToJsonElement(body.readUtf8()).jsonObject["results"]?.jsonObject
                        ?.get(eventId)?.jsonObject?.get("result")?.jsonPrimitive?.content
                }.getOrNull()
                when (result) {
                    "ok", "warning" -> return
                    "drop" -> throw RejectedBuildDelivery()
                    // Missing/malformed acknowledgments are uncertain, not evidence of rejection.
                    else -> throw TemporaryBuildDelivery()
                }
            }
        } catch (error: RejectedBuildDelivery) { throw error
        } catch (_: IOException) { throw TemporaryBuildDelivery() }
    }
}

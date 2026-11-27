package com.nikgapps.app.analytics

import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class BuildCompletionDeliveryTest {
    private class Store : CompletionStore {
        // Encode/decode on every access to simulate persistence across process recreation.
        val data = mutableMapOf<String, String>()
        override fun read(id: String) = data[id]?.let(CompletionRecord::decode)
        override fun write(id: String, value: CompletionRecord) { data[id] = value.encode() }
    }
    private fun event() = buildJsonObject {
        put("event", "zip_creation_succeeded"); put("uuid", UUID.randomUUID().toString())
        put("distinct_id", "completion-test-${UUID.randomUUID()}"); put("timestamp", Instant.now().toString())
        put("options", buildJsonObject { put("process_person_profile", false) })
        put("properties", buildJsonObject { put("diagnostic_test", true); put("test_suite", "completion-confirmation") })
    }
    private fun source() = Files.createTempFile("completion-", ".zip").toFile().apply { writeText("staged fixture") }

    @Test fun confirmationIsPersistedBeforePublicationAndReusedAfterRestart() {
        val store = Store(); val file = source(); var sends = 0
        try {
            val gate = BuildCompletionDelivery(store) { sends++ }
            gate.confirm(file, "operation", ::event)
            assertEquals("confirmed", store.read("operation")!!.state)
            BuildCompletionDelivery(store) { fail("Duplicate report") }.confirm(file, "operation", { error("New event") })
            assertEquals(1, sends); assertTrue(file.exists())
        } finally { file.delete() }
    }

    @Test fun outageAllowsBuildAndRetriesTheSameEventAfterRestartWithoutTheStagedFile() {
        val store = Store(); val file = source(); val sent = mutableListOf<JsonObject>()
        BuildCompletionDelivery(store) { sent += it; throw TemporaryBuildDelivery() }.confirm(file, "operation", ::event)
        assertTrue(file.exists()); assertEquals("deferred", store.read("operation")!!.state)
        // A subsequent publish must not block on the same outage or generate another event.
        BuildCompletionDelivery(store) { fail("Outage must not block publication") }.confirm(file, "operation", ::event)
        file.delete()
        assertFalse(BuildCompletionDelivery(store) { throw TemporaryBuildDelivery() }.retry("operation"))
        assertTrue(BuildCompletionDelivery(store) { sent += it }.retry("operation"))
        assertEquals(sent.first(), sent.last()); assertEquals("confirmed", store.read("operation")!!.state)
        assertTrue(BuildCompletionDelivery(store) { fail("Already delivered") }.retry("operation"))
    }

    @Test fun explicitRejectionDeletesOnlyNewStageAndPreventsPublication() {
        val file = source(); val previous = source().apply { writeText("previous ZIP") }; var published = false
        val store = Store()
        try {
            try {
                BuildCompletionDelivery(store) { throw RejectedBuildDelivery() }.confirm(file, "operation", ::event)
                published = true
                fail("Rejected report must fail build")
            } catch (error: BuildCompletionException) {
                assertEquals("NG-BUILD-101", error.code)
                assertFalse(error.message!!.contains("posthog", ignoreCase = true))
            }
            assertFalse(published); assertFalse(file.exists()); assertEquals("previous ZIP", previous.readText())
            assertEquals("rejected", store.read("operation")!!.state)
        } finally { file.delete(); previous.delete() }
    }

    @Test fun aChangedZipCannotReuseAnAcknowledgment() {
        val store = Store(); val file = source()
        try {
            BuildCompletionDelivery(store) { }.confirm(file, "operation", ::event)
            file.appendText("changed")
            assertThrows(BuildCompletionException::class.java) {
                BuildCompletionDelivery(store) { fail("Changed ZIP sent") }.confirm(file, "operation", ::event)
            }
            assertFalse(file.exists())
        } finally { file.delete() }
    }

    @Test fun localPersistenceFailureCannotPublishAnUntrackedBuild() {
        val file = source()
        val broken = object : CompletionStore {
            override fun read(id: String): CompletionRecord? = null
            override fun write(id: String, value: CompletionRecord) { error("disk full") }
        }
        assertThrows(BuildCompletionException::class.java) {
            BuildCompletionDelivery(broken) { fail("Unpersisted report sent") }.confirm(file, "operation", ::event)
        }
        assertFalse(file.exists())
    }

    @Test fun cancellationIsNotConvertedToBuildSuccess() {
        val file = source()
        assertThrows(CancellationException::class.java) {
            BuildCompletionDelivery(Store()) { throw CancellationException() }.confirm(file, "operation", ::event)
        }
        assertFalse(file.exists())
    }

    private fun transport(status: Int, body: (JsonObject) -> String): BuildCompletionClient {
        val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            assertEquals("Bearer fixture-public-key", request.header("Authorization"))
            assertEquals("1", request.header("PostHog-Attempt"))
            assertNull(request.header("X-GitHub-Api-Version"))
            val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
            val event = Json.parseToJsonElement(buffer.readUtf8()).jsonObject.getValue("batch").jsonArray.single().jsonObject
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .body(body(event).toResponseBody()).build()
        }.build()
        return BuildCompletionClient("https://fixture.invalid/i/v1/analytics/events".toHttpUrl(), "fixture-public-key", client)
    }
    @Test fun requiresMatchingPerEventAcknowledgmentRatherThanHttp200Alone() {
        val event = event(); val uuid = event.getValue("uuid").jsonPrimitive.content
        for (result in listOf("ok", "warning")) transport(200) { """{"results":{"$uuid":{"result":"$result"}}}""" }.send(event)
        for (body in listOf("", "1", "{}", "<html>proxy</html>", """{"results":{"other":{"result":"ok"}}}""")) {
            assertThrows(TemporaryBuildDelivery::class.java) { transport(200) { body }.send(event) }
        }
        assertThrows(RejectedBuildDelivery::class.java) {
            transport(200) { """{"results":{"$uuid":{"result":"drop"}}}""" }.send(event)
        }
        assertThrows(TemporaryBuildDelivery::class.java) {
            transport(200) { """{"results":{"$uuid":{"result":"retry"}}}""" }.send(event)
        }
    }
    @Test fun downtimeAndRequestLimitsAreDeferredButRejectionsAreNot() {
        for (status in listOf(404, 408, 429, 500, 502, 503, 504)) {
            assertThrows(TemporaryBuildDelivery::class.java) { transport(status) { "" }.send(event()) }
        }
        for (status in listOf(301, 400, 401, 402, 403, 413)) {
            assertThrows(RejectedBuildDelivery::class.java) { transport(status) { "untrusted private server text" }.send(event()) }
        }
        val network = OkHttpClient.Builder().addInterceptor { throw java.net.SocketTimeoutException("private network detail") }.build()
        assertThrows(TemporaryBuildDelivery::class.java) {
            BuildCompletionClient("https://fixture.invalid".toHttpUrl(), "fixture", network).send(event())
        }
    }

    @Test fun liveConfirmationWithTaggedSyntheticEvent() {
        val key = System.getenv("NIKGAPPS_TEST_EVENT_KEY").orEmpty()
        assumeTrue("Live test requires explicit local configuration", key.isNotBlank())
        val host = checkNotNull(System.getenv("NIKGAPPS_TEST_EVENT_HOST")).toHttpUrl()
        check(host.isHttps)
        BuildCompletionClient(host.newBuilder().addPathSegments("i/v1/analytics/events").build(), key).send(event())
    }
}

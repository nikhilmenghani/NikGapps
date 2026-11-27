package com.nikgapps

import android.content.Context
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nikgapps.app.analytics.*
import com.nikgapps.app.data.BuildQuotaRepository
import com.nikgapps.app.registry.ZipPublisher
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BuildCompletionInstrumentedTest {
    @Test fun productionReporterPersistsCustomErrorAndRemovesResumableStageOnRejection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.nikgapps.review.debug" && BuildConfig.POSTHOG_API_KEY.isBlank())
        val directory = File(context.filesDir, "build-operations/rejection-test-${UUID.randomUUID()}").apply { mkdirs() }
        val source = File(directory, "fixture.zip").apply { writeText("staged bytes") }
        val operation = UUID.randomUUID().toString()
        val preferences = context.getSharedPreferences("build-operations", Context.MODE_PRIVATE)
        preferences.edit().putString("worker-output:$operation", source.absolutePath).commit()
        try {
            try {
                BuildCompletionReporter.confirm(context, source, 1, operation, BuildAnalyticsIdentity("synthetic-test"))
                fail("Missing configuration must not claim confirmed delivery")
            } catch (error: BuildCompletionException) {
                assertEquals("NG-BUILD-101", error.code)
                assertFalse(error.message!!.contains("posthog", ignoreCase = true))
            }
            assertFalse(source.exists())
            assertNull(preferences.getString("worker-output:$operation", null))
            assertEquals("NG-BUILD-101", preferences.getString("completion-error:$operation", null))
        } finally {
            preferences.edit().remove("worker-output:$operation").remove("completion-error:$operation").commit()
            context.getSharedPreferences("build-completion", Context.MODE_PRIVATE).edit().remove(operation).commit()
            directory.deleteRecursively()
        }
    }

    @Test fun realDownloadsPublicationConfirmsDefersAndRejectsWithoutDestroyingPreviousZip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.nikgapps.review.debug") { "Disposable review app required" }
        val directory = File(context.filesDir, "build-operations/completion-test-${UUID.randomUUID()}").apply { mkdirs() }
        val source = File(directory, "completion-test-${UUID.randomUUID()}.zip")
        val prefs = context.getSharedPreferences("completion-fixture", Context.MODE_PRIVATE)
        val operations = context.getSharedPreferences("build-operations", Context.MODE_PRIVATE)
        context.getSharedPreferences("build_quota", Context.MODE_PRIVATE).edit().clear().commit()
        val storage = object : CompletionStore {
            override fun read(id: String) = prefs.getString(id, null)?.let(CompletionRecord::decode)
            override fun write(id: String, value: CompletionRecord) { check(prefs.edit().putString(id, value.encode()).commit()) }
        }
        fun event() = buildJsonObject {
            put("uuid", UUID.randomUUID().toString()); put("event", "zip_creation_succeeded")
            put("timestamp", Instant.now().toString()); put("distinct_id", "synthetic-test")
        }
        fun archive(value: String) { ZipOutputStream(source.outputStream()).use {
            it.putNextEntry(ZipEntry("fixture")); it.write(value.toByteArray()); it.closeEntry()
        } }
        fun identity(id: String) { check(operations.edit().putString("verified-username:$id", "synthetic-test").commit()) }
        fun publisher(send: (JsonObject) -> Unit) = ZipPublisher(context, confirmCompletion = { file, _, id, _, active ->
            BuildCompletionDelivery(storage, send).confirm(file, id, ::event, active)
        })
        fun rows(): List<android.net.Uri> = context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf("_id"), "_display_name=?", arrayOf(source.name), null)!!.use { cursor ->
            buildList { while (cursor.moveToNext()) add(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0))) }
        }
        fun value(): String {
            val copy = File(directory, "verify.zip")
            context.contentResolver.openInputStream(rows().single())!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
            return java.util.zip.ZipFile(copy).use { zip -> zip.getInputStream(zip.getEntry("fixture")).reader().readText() }
        }
        val ids = (1..3).map { UUID.randomUUID().toString() }
        try {
            ids.forEach(::identity)
            archive("original")
            var acceptedBeforeVisible = false
            val before = BuildQuotaRepository(context).status().successfulBuilds
            publisher { assertTrue(rows().isEmpty()); acceptedBeforeVisible = true }.publish(source, 1, operationId = ids[0])
            assertTrue(acceptedBeforeVisible); assertEquals("original", value())
            assertEquals(before + 1, BuildQuotaRepository(context).status().successfulBuilds)
            assertEquals("confirmed", storage.read(ids[0])!!.state)

            archive("rejected replacement")
            val count = BuildQuotaRepository(context).status().successfulBuilds
            try {
                publisher { throw RejectedBuildDelivery() }.publish(source, 1, ZipPublisher.ConflictResolution.REPLACE, ids[1])
                fail("Explicit rejection published a ZIP")
            } catch (error: BuildCompletionException) { assertEquals("NG-BUILD-101", error.code) }
            assertFalse(source.exists()); assertEquals("original", value())
            assertEquals(count, BuildQuotaRepository(context).status().successfulBuilds)
            assertNull(operations.getString("publication:${ids[1]}", null))

            archive("outage replacement")
            publisher { throw TemporaryBuildDelivery() }.publish(source, 1, ZipPublisher.ConflictResolution.REPLACE, ids[2])
            assertEquals("outage replacement", value()); assertEquals("deferred", storage.read(ids[2])!!.state)
            val savedEvent = storage.read(ids[2])!!.event
            source.delete()
            assertTrue(BuildCompletionDelivery(storage) { assertEquals(savedEvent, it) }.retry(ids[2]))
            assertEquals("confirmed", storage.read(ids[2])!!.state)
            assertEquals("outage replacement", value())
            println("Completion publication verified: acknowledged before visibility; rejection removes stage/preserves old ZIP/quota; outage publishes and replays identical report")
        } finally {
            rows().forEach { context.contentResolver.delete(it, null, null) }
            // This directory was created by this test beneath the disposable app's files directory.
            directory.deleteRecursively()
            prefs.edit().clear().commit()
            context.getSharedPreferences("build_quota", Context.MODE_PRIVATE).edit().clear().commit()
            val edit = operations.edit()
            ids.forEach { id -> edit.remove("verified-username:$id").remove("publication:$id") }; edit.commit()
        }
    }
}

package com.aim.mobilebackup.worker

import android.Manifest
import android.app.Application
import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.aim.mobilebackup.data.crypto.AndroidKeystoreSecretCipher
import com.aim.mobilebackup.data.crypto.AtRestSecretCodec
import com.aim.mobilebackup.data.crypto.JvmAesGcmSecretCipher
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.testutil.FakeHandsetTelephonyProvider
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupWorkerRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var provider: FakeHandsetTelephonyProvider
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(SyncConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        File(app.filesDir, SyncConfigStore.STATE_DIR_NAME).deleteRecursively()

        AndroidKeystoreSecretCipher.setTestCodecOverride(
            AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())
        )
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALL_LOG
        )

        val wmConfig = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .setWorkerFactory(LegacyCompatWorkerFactory())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, wmConfig)

        provider = FakeHandsetTelephonyProvider.install(tempFolder.newFolder("worker_blobs"))
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        AndroidKeystoreSecretCipher.setTestCodecOverride(null)
        try {
            server.shutdown()
        } catch (_: Exception) {
            // Ignored
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun happyPath_verifiedTwoPhaseSha256AckAdvancesWatermarksAndRearmsInstantContentUriWatcher() = runTest {
        val uploadsReceived = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/api/v1/delta" && request.method == "POST") {
                    uploadsReceived.incrementAndGet()
                    val payloadBytes = request.body.readByteArray()
                    val actualSha = sha256Hex(payloadBytes)
                    val bundleId = request.getHeader("X-AIM-Bundle-ID").orEmpty()
                    val deviceId = request.getHeader("X-AIM-Device-ID").orEmpty()
                    val headerSha = request.getHeader("X-AIM-SHA256").orEmpty()
                    assertEquals("Expected SHA-256 header to match uploaded ZIP bytes", actualSha, headerSha)
                    assertEquals("Bearer sovereign-worker-token", request.getHeader("Authorization"))
                    assertEquals("dev-phone", deviceId)
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """{"status":"accepted","bundle_id":"$bundleId","device_id":"$deviceId","sha256":"$actualSha","bytes_received":${payloadBytes.size}}"""
                        )
                }
                return MockResponse().setResponseCode(404)
            }
        }

        val configStore = SyncConfigStore(app)
        configStore.saveConfig(
            DeltaSyncConfig(
                serverUrl = server.url("/").toString(),
                authToken = "sovereign-worker-token",
                deviceId = "dev-phone",
                includeTalkerAudio = false,
                instantSyncEnabled = true,
                instantSyncDebounceSeconds = 15L
            )
        )

        provider.seedSms(
            address = "+15551234",
            dateMs = 1_767_050_000_000L,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            body = "Worker boundary test SMS"
        )
        provider.seedCall(
            number = "+15551234",
            dateMs = 1_767_050_010_000L,
            durationSec = 60L,
            type = CallLog.Calls.INCOMING_TYPE
        )

        val worker = TestListenableWorkerBuilder<BackupWorker>(app)
            .setInputData(
                workDataOf(
                    WorkManagerHelper.KEY_SYNC_TRIGGER to WorkManagerHelper.TRIGGER_INSTANT,
                    WorkManagerHelper.KEY_IS_CONTENT_URI_WATCHER to true,
                    WorkManagerHelper.KEY_CHAIN_DEPTH to 0
                )
            )
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(1, uploadsReceived.get())

        val watermarks = configStore.createWatermarkStore().readWatermarks()
        assertEquals(1_767_050_000_000L, watermarks.lastSmsTsMs)
        assertEquals(1_767_050_010_000L, watermarks.lastCallTsMs)
        assertEquals(0, provider.deleteCallCount)

        // Verify ContentUriTrigger watcher was automatically re-armed in WorkManager
        val watcherInfos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(WorkManagerHelper.INSTANT_SYNC_WORK_NAME)
            .get()
        assertTrue(
            "Expected instant ContentUriTrigger watcher to be re-armed as ENQUEUED",
            watcherInfos.any { it.state == WorkInfo.State.ENQUEUED }
        )
    }

    @Test
    fun multiBatchCatchUp_capsAtThreeBatchesPerSliceAndEnqueuesContinuationDrainWorker() = runTest {
        val uploadsReceived = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val payloadBytes = request.body.readByteArray()
                val actualSha = sha256Hex(payloadBytes)
                val bundleId = request.getHeader("X-AIM-Bundle-ID").orEmpty()
                val deviceId = request.getHeader("X-AIM-Device-ID").orEmpty()
                uploadsReceived.incrementAndGet()
                return MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"status":"accepted","bundle_id":"$bundleId","device_id":"$deviceId","sha256":"$actualSha","bytes_received":${payloadBytes.size}}"""
                    )
            }
        }

        // Seed 5 MMS rows with 16 KB binary attachments while maxMmsMediaBatchBytes = 10 KB -> 1 MMS per batch.
        // Background worker slice budget is 3 batches -> 3 uploaded in slice #0 + continuation worker enqueued!
        val blob16k = ByteArray(16_384) { (it and 0xFF).toByte() }
        for (i in 1..5) {
            val mid = provider.seedMms(
                rawDate = 1_767_100_000L + (i * 600L), // spaced 10 min apart (> 5 min overlap buffer)
                addresses = listOf("+1555999$i")
            )
            provider.seedMmsPart(
                mid = mid,
                contentType = "image/jpeg",
                name = "img_$i.jpg",
                binaryPayload = blob16k,
                seq = 0
            )
        }

        val configStore = SyncConfigStore(app)
        configStore.saveConfig(
            DeltaSyncConfig(
                serverUrl = server.url("/").toString(),
                authToken = "slice-drain-token",
                deviceId = "dev-phone",
                includeMmsMedia = true,
                includeTalkerAudio = false,
                maxMmsMediaBatchBytes = 10_000L
            )
        )

        val worker = TestListenableWorkerBuilder<BackupWorker>(app)
            .setInputData(
                workDataOf(
                    WorkManagerHelper.KEY_SYNC_TRIGGER to WorkManagerHelper.TRIGGER_SCHEDULED,
                    WorkManagerHelper.KEY_CHAIN_DEPTH to 0
                )
            )
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(
            "Background worker MUST stop cleanly at BACKGROUND_MAX_BATCHES_PER_SLICE (3)",
            ContinuationDrainPolicy.BACKGROUND_MAX_BATCHES_PER_SLICE,
            uploadsReceived.get()
        )

        val continuationInfos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(WorkManagerHelper.CONTINUATION_DRAIN_WORK_NAME)
            .get()
        assertTrue(
            "Expected self-chained continuation drain work to be ENQUEUED for remaining MMS backlog",
            continuationInfos.any { it.state == WorkInfo.State.ENQUEUED }
        )
    }

    @Test
    fun failureTransitions_http503RetriesUntilInstantCapHttp401FailsImmediatelyAndNeverAdvancesWatermarks() = runTest {
        val configStore = SyncConfigStore(app)
        configStore.saveConfig(
            DeltaSyncConfig(
                serverUrl = server.url("/").toString(),
                authToken = "token-under-test",
                deviceId = "dev-phone",
                includeTalkerAudio = false,
                instantSyncEnabled = true
            )
        )
        provider.seedSms(
            address = "+15557777",
            dateMs = 1_767_200_000_000L,
            body = "Must never advance watermark without HTTP 200 SHA-256 ACK"
        )

        // 1. Scheduled sync receiving HTTP 503 -> Result.retry(), watermark stays 0L
        server.enqueue(MockResponse().setResponseCode(503).setBody("Service Unavailable"))
        val scheduledRetryWorker = TestListenableWorkerBuilder<BackupWorker>(app)
            .setInputData(workDataOf(WorkManagerHelper.KEY_SYNC_TRIGGER to WorkManagerHelper.TRIGGER_SCHEDULED))
            .setRunAttemptCount(0)
            .build()
        assertEquals(ListenableWorker.Result.retry(), scheduledRetryWorker.doWork())
        assertEquals(0L, configStore.createWatermarkStore().readWatermarks().lastSmsTsMs)

        // 2. Instant trigger receiving HTTP 503 at runAttemptCount = 3 -> caps retry loop with Result.failure() & re-arms watcher
        server.enqueue(MockResponse().setResponseCode(503).setBody("Still Offline"))
        val instantCappedWorker = TestListenableWorkerBuilder<BackupWorker>(app)
            .setInputData(
                workDataOf(
                    WorkManagerHelper.KEY_SYNC_TRIGGER to WorkManagerHelper.TRIGGER_INSTANT,
                    WorkManagerHelper.KEY_IS_CONTENT_URI_WATCHER to true
                )
            )
            .setRunAttemptCount(3)
            .build()
        assertEquals(ListenableWorker.Result.failure(), instantCappedWorker.doWork())
        assertEquals(0L, configStore.createWatermarkStore().readWatermarks().lastSmsTsMs)

        // 3. HTTP 401 Unauthorized -> non-retryable Result.failure() immediately on attempt 0
        server.enqueue(MockResponse().setResponseCode(401).setBody("Invalid Bearer token"))
        val authFailedWorker = TestListenableWorkerBuilder<BackupWorker>(app)
            .setInputData(workDataOf(WorkManagerHelper.KEY_SYNC_TRIGGER to WorkManagerHelper.TRIGGER_SCHEDULED))
            .setRunAttemptCount(0)
            .build()
        assertEquals(ListenableWorker.Result.failure(), authFailedWorker.doWork())
        assertEquals(0L, configStore.createWatermarkStore().readWatermarks().lastSmsTsMs)
        assertEquals(0, provider.deleteCallCount)
    }
}

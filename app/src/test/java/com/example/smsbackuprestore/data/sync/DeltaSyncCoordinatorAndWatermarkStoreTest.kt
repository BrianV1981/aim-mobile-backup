package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.archiver.AudioPayloadItem
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.extraction.DiscoveredAudioFile
import com.example.smsbackuprestore.data.extraction.TalkerAcrDiffPlanner
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.state.WatermarkStore
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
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
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class DeltaSyncCoordinatorAndWatermarkStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun twoPhaseAck_advancesWatermarksAndAudioManifest_onlyOnValidMatchingSha256() = runTest {
        val stateDir = tempFolder.newFolder("state_ok")
        val stagingDir = tempFolder.newFolder("staging_ok")
        val store = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(store, DeltaBundleBuilder(), AimCalendarSyncEngine())

        // Server echoes verified SHA-256 of the actual uploaded ZIP body
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val bundleId = request.getHeader("X-AIM-Bundle-ID") ?: ""
                val deviceId = request.getHeader("X-AIM-Device-ID") ?: ""
                val bodyBytes = request.body.readByteArray()
                val actualSha = MessageDigest.getInstance("SHA-256")
                    .digest(bodyBytes)
                    .joinToString("") { "%02x".format(it) }
                return MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "status": "accepted",
                      "bundle_id": "$bundleId",
                      "device_id": "$deviceId",
                      "sha256": "$actualSha",
                      "bytes_received": ${bodyBytes.size},
                      "duplicate": false,
                      "received_at": "2026-12-26T12:00:05Z"
                    }
                    """.trimIndent()
                )
            }
        }

        val audioFiles = listOf(
            DiscoveredAudioFile("call1.amr", "audio/TalkerACR/All/call1.amr", 500L, 1000L, "c1"),
            DiscoveredAudioFile("call2.amr", "audio/TalkerACR/All/call2.amr", 500L, 2000L, "c2"),
            DiscoveredAudioFile("call3.amr", "audio/TalkerACR/All/call3.amr", 500L, 3000L, "c3")
        )

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone",
            maxAudioBatchBytes = 1_100L // Forces 2 batches: [call1, call2] then [call3]
        )

        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_750_400_000L, 1, "hi", 1, 0L, 0)) },
            extractMms = { flowOf(MmsMessage("9", "+1555", 1_766_750_390_000L, 1, 1, 0L, 0)) },
            extractCalls = { flowOf(CallLogEntry("+1555", 1_766_749_800_000L, 45L, 1, 1)) },
            openMmsPartStream = { null },
            planAudioBatch = { cfg, manifest ->
                val plan = TalkerAcrDiffPlanner.planNextBatch(
                    discoveredFiles = audioFiles,
                    syncedManifest = manifest,
                    maxBatchBytes = cfg.maxAudioBatchBytes
                )
                val items = plan.selected.map {
                    AudioPayloadItem(
                        relativePath = it.relativePath,
                        sizeBytes = it.sizeBytes,
                        lastModifiedMs = it.lastModifiedMs,
                        openAudioStream = { ByteArrayInputStream(ByteArray(it.sizeBytes.toInt()) { 7 }) }
                    )
                }
                plan to items
            }
        )

        assertTrue(outcome is DeltaSyncRunOutcome.Synced)
        val synced = outcome as DeltaSyncRunOutcome.Synced
        assertEquals(2, synced.batchesSent)
        assertEquals(0, synced.remainingAudioFiles)
        assertEquals(3, synced.totalCounts.audio)

        val persistedWatermarks = store.readWatermarks()
        assertEquals(1_766_750_400_000L, persistedWatermarks.lastSmsTsMs)
        assertEquals(1_766_750_390L, persistedWatermarks.lastMmsTsSec)
        assertEquals(1_766_749_800_000L, persistedWatermarks.lastCallTsMs)

        val persistedAudio = store.readSyncedAudioManifest()
        assertEquals(3, persistedAudio.entries.size)
        assertEquals("Staging temp ZIPs must be cleaned up", 0, stagingDir.listFiles()?.size ?: 0)
    }

    @Test
    fun twoPhaseAck_mismatchedSha256OrHttp500_neverAdvancesWatermarks() = runTest {
        val stateDir = tempFolder.newFolder("state_fail")
        val stagingDir = tempFolder.newFolder("staging_fail")
        val store = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(store, DeltaBundleBuilder(), AimCalendarSyncEngine())

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone"
        )

        // Case 1: HTTP 200 with WRONG sha256
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":"accepted","bundle_id":"delta_dev-phone_x","device_id":"dev-phone","sha256":"${"f".repeat(64)}","bytes_received":10,"duplicate":false,"received_at":"2026-12-26T12:00:05Z"}"""
            )
        )
        val mismatchOutcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_750_400_000L, 1, "hi", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest ->
                TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList()
            }
        )
        assertTrue(mismatchOutcome is DeltaSyncRunOutcome.Failed)
        assertEquals(0L, store.readWatermarks().lastSmsTsMs)
        assertEquals(0, stagingDir.listFiles()?.size ?: 0)

        // Case 2: HTTP 500
        server.enqueue(MockResponse().setResponseCode(500).setBody("disk full"))
        val error500Outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_750_400_000L, 1, "hi", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest ->
                TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList()
            }
        )
        assertTrue(error500Outcome is DeltaSyncRunOutcome.Failed)
        assertTrue((error500Outcome as DeltaSyncRunOutcome.Failed).retryable)
        assertEquals(0L, store.readWatermarks().lastSmsTsMs)
        assertEquals(0, stagingDir.listFiles()?.size ?: 0)
    }
}

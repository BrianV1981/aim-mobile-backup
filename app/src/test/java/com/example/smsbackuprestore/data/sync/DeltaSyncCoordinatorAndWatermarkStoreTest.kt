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

    @Test
    fun mmsMediaByteBudget_chunksLargeHistoryAcrossSequentialAckedBatches() = runTest {
        val stateDir = tempFolder.newFolder("state_mms_chunk")
        val stagingDir = tempFolder.newFolder("staging_mms_chunk")
        val store = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(store, DeltaBundleBuilder(), AimCalendarSyncEngine())

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val bundleId = request.getHeader("X-AIM-Bundle-ID") ?: ""
                val deviceId = request.getHeader("X-AIM-Device-ID") ?: ""
                val bodyBytes = request.body.readByteArray()
                val actualSha = MessageDigest.getInstance("SHA-256")
                    .digest(bodyBytes)
                    .joinToString("") { "%02x".format(it) }
                return MockResponse().setResponseCode(200).setBody(
                    """{"status":"accepted","bundle_id":"$bundleId","device_id":"$deviceId","sha256":"$actualSha","bytes_received":${bodyBytes.size},"duplicate":false,"received_at":"2026-12-26T12:00:05Z"}"""
                )
            }
        }

        val allMms = listOf(
            MmsMessage(
                mmsId = "1",
                address = "+1555",
                date = 1_766_100_000_000L,
                msgBox = 1,
                read = 1,
                dateSent = 0L,
                locked = 0,
                parts = listOf(com.example.smsbackuprestore.data.model.MmsPart("p1", "image/jpeg", "a.jpg", null, "uri://1"))
            ),
            MmsMessage(
                mmsId = "2",
                address = "+1555",
                date = 1_766_200_000_000L,
                msgBox = 1,
                read = 1,
                dateSent = 0L,
                locked = 0,
                parts = listOf(com.example.smsbackuprestore.data.model.MmsPart("p2", "image/jpeg", "b.jpg", null, "uri://2"))
            ),
            MmsMessage(
                mmsId = "3",
                address = "+1555",
                date = 1_766_300_000_000L,
                msgBox = 1,
                read = 1,
                dateSent = 0L,
                locked = 0,
                parts = listOf(com.example.smsbackuprestore.data.model.MmsPart("p3", "image/jpeg", "c.jpg", null, "uri://3"))
            )
        )

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone",
            maxMmsMediaBatchBytes = 1_500L // Each media is 1,000 bytes -> batch 1 takes [1, 2] (2,000 >= 1,500), batch 2 takes [3]
        )

        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { emptyFlow() },
            extractMms = { sinceSec ->
                kotlinx.coroutines.flow.flow {
                    allMms.filter { (it.date / 1000L) > sinceSec }.forEach { emit(it) }
                }
            },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { ByteArrayInputStream(ByteArray(1_000) { 42 }) },
            planAudioBatch = { _, manifest ->
                TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList()
            }
        )

        assertTrue(outcome is DeltaSyncRunOutcome.Synced)
        val synced = outcome as DeltaSyncRunOutcome.Synced
        assertEquals(2, synced.batchesSent)
        assertEquals(3, synced.totalCounts.mms)
        assertEquals(3, synced.totalCounts.media)
        assertEquals(false, synced.hasMoreMms)
        assertEquals(1_766_300_000L, store.readWatermarks().lastMmsTsSec)
    }

    @Test
    fun telemetryBaselineCutoffDate_filtersInitialSyncWindow() = runTest {
        val stateDir = tempFolder.newFolder("state_cutoff")
        val stagingDir = tempFolder.newFolder("staging_cutoff")
        val store = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(store, DeltaBundleBuilder(), AimCalendarSyncEngine())

        var capturedSmsSinceMs = -1L
        var capturedMmsSinceSec = -1L
        var capturedCallSinceMs = -1L

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone",
            telemetryBaselineCutoffDate = "2026-12-20"
        )

        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { sinceMs -> capturedSmsSinceMs = sinceMs; emptyFlow() },
            extractMms = { sinceSec -> capturedMmsSinceSec = sinceSec; emptyFlow() },
            extractCalls = { sinceMs -> capturedCallSinceMs = sinceMs; emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest ->
                TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList()
            }
        )

        val expectedCutoffMs = TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-12-20")!!
        assertTrue(outcome is DeltaSyncRunOutcome.UpToDate)
        assertEquals(expectedCutoffMs, capturedSmsSinceMs)
        assertEquals(expectedCutoffMs / 1000L, capturedMmsSinceSec)
        assertEquals(expectedCutoffMs, capturedCallSinceMs)
    }

    @Test
    fun idleRunWithOnlyOverlapBoundaryItems_sendsZeroBytesAndReturnsUpToDate() = runTest {
        val stateDir = tempFolder.newFolder("state_idle")
        val stagingDir = tempFolder.newFolder("staging_idle")
        val store = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(store, DeltaBundleBuilder(), AimCalendarSyncEngine())

        // Pre-seed committed watermarks as if a previous sync already succeeded
        val existingSmsTs = 1_766_596_098_000L
        val existingMmsSec = 1_766_687_039L
        val existingCallTs = 1_766_714_580_000L
        val seedSha = "a".repeat(64)
        assertTrue(
            store.commitAcknowledgedDelta(
                sentBundleId = "delta_dev-phone_seed",
                expectedSha256Hex = seedSha,
                receipt = com.example.smsbackuprestore.data.model.DeltaAckReceipt(
                    status = "accepted",
                    bundleId = "delta_dev-phone_seed",
                    deviceId = "dev-phone",
                    sha256 = seedSha,
                    bytesReceived = 100L,
                    duplicate = false,
                    receivedAt = "2026-12-26T16:00:00Z"
                ),
                candidateWatermarks = com.example.smsbackuprestore.data.model.DeltaWatermarksPayload(
                    smsMaxTsMs = existingSmsTs,
                    mmsMaxTsSec = existingMmsSec,
                    callMaxTsMs = existingCallTs
                ),
                shippedCounts = com.example.smsbackuprestore.data.model.DeltaCounts(sms = 1, mms = 1, calls = 1),
                shippedAudioEntries = emptyList(),
                bundleBytes = 100L,
                acknowledgedAtIso = "2026-12-26T16:00:00Z"
            )
        )

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone"
        )

        // Streams return ONLY boundary items at or before the existing watermarks (from the -5 min overlap window)
        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", existingSmsTs, 1, "boundary sms", 1, 0L, 0)) },
            extractMms = { flowOf(MmsMessage("10", "+1555", existingMmsSec * 1000L, 1, 1, 0L, 0)) },
            extractCalls = { flowOf(CallLogEntry("+1555", existingCallTs, 10L, 1, 1)) },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest ->
                TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList()
            }
        )

        assertTrue(outcome is DeltaSyncRunOutcome.UpToDate)
        assertEquals("Zero HTTP requests should be sent when nothing is newer than watermarks", 0, server.requestCount)
        assertEquals("Staging dir must be completely clean", 0, stagingDir.listFiles()?.size ?: 0)
    }

    @Test
    fun coordinator_recordsSyncedUpToDateAndFailedRunsInHistoryStore() = runTest {
        val stateDir = tempFolder.newFolder("state_history_coord")
        val stagingDir = tempFolder.newFolder("staging_history_coord")
        val watermarkStore = WatermarkStore(stateDir)
        val historyStore = com.example.smsbackuprestore.data.state.SyncHistoryStore(stateDir)
        val coordinator = DeltaSyncCoordinator(
            watermarkStore = watermarkStore,
            bundleBuilder = DeltaBundleBuilder(),
            syncEngine = AimCalendarSyncEngine(),
            historyStore = historyStore
        )

        val config = DeltaSyncConfig(
            serverUrl = server.url("/").toString(),
            authToken = "valid-token",
            deviceId = "dev-phone"
        )

        // 1. UpToDate (Scheduled)
        val upToDate = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { emptyFlow() },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest -> TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList() },
            trigger = com.example.smsbackuprestore.data.model.SyncTrigger.SCHEDULED
        )
        assertTrue(upToDate is DeltaSyncRunOutcome.UpToDate)

        // 2. Synced (Manual)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val bundleId = request.getHeader("X-AIM-Bundle-ID") ?: ""
                val deviceId = request.getHeader("X-AIM-Device-ID") ?: ""
                val bodyBytes = request.body.readByteArray()
                val actualSha = MessageDigest.getInstance("SHA-256")
                    .digest(bodyBytes)
                    .joinToString("") { "%02x".format(it) }
                return MockResponse().setResponseCode(200).setBody(
                    """{"status":"accepted","bundle_id":"$bundleId","device_id":"$deviceId","sha256":"$actualSha","bytes_received":${bodyBytes.size},"duplicate":false,"received_at":"2026-12-26T12:15:00Z"}"""
                )
            }
        }
        val synced = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_750_500_000L, 1, "hello", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest -> TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList() },
            trigger = com.example.smsbackuprestore.data.model.SyncTrigger.MANUAL
        )
        assertTrue(synced is DeltaSyncRunOutcome.Synced)

        // 3. Failed (Scheduled HTTP 413)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(413).setBody("Payload Too Large")
        }
        val failed = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_750_900_000L, 1, "newer", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest -> TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList() },
            trigger = com.example.smsbackuprestore.data.model.SyncTrigger.SCHEDULED
        )
        assertTrue(failed is DeltaSyncRunOutcome.Failed)

        val history = historyStore.readEntries()
        assertEquals(3, history.size)
        // Newest first: Failed -> Synced -> UpToDate
        assertEquals(com.example.smsbackuprestore.data.model.SyncOutcomeStatus.FAILED, history[0].outcome)
        assertEquals(com.example.smsbackuprestore.data.model.SyncTrigger.SCHEDULED, history[0].trigger)
        assertTrue(history[0].errorMessage?.contains("413") == true)

        assertEquals(com.example.smsbackuprestore.data.model.SyncOutcomeStatus.SYNCED, history[1].outcome)
        assertEquals(com.example.smsbackuprestore.data.model.SyncTrigger.MANUAL, history[1].trigger)
        assertEquals(1, history[1].counts.sms)
        assertTrue(history[1].bytesSent > 0L)
        assertEquals(64, history[1].sha256?.length)

        assertEquals(com.example.smsbackuprestore.data.model.SyncOutcomeStatus.UP_TO_DATE, history[2].outcome)
        assertEquals(com.example.smsbackuprestore.data.model.SyncTrigger.SCHEDULED, history[2].trigger)
        assertEquals(0L, history[2].bytesSent)
    }

    @Test
    fun coordinator_shipsThroughPluggableS3DestinationAndAdvancesWatermarks() = runTest {
        val stateDir = tempFolder.newFolder("state_s3_coord")
        val stagingDir = tempFolder.newFolder("staging_s3_coord")
        val watermarkStore = WatermarkStore(stateDir)
        val historyStore = com.example.smsbackuprestore.data.state.SyncHistoryStore(stateDir)
        val coordinator = DeltaSyncCoordinator(
            watermarkStore = watermarkStore,
            bundleBuilder = DeltaBundleBuilder(),
            historyStore = historyStore
        )

        server.enqueue(MockResponse().setResponseCode(200))

        val config = DeltaSyncConfig(
            destinationType = com.example.smsbackuprestore.data.model.SyncDestinationType.S3,
            s3EndpointUrl = server.url("/").toString(),
            s3Bucket = "aim-r2-bucket",
            s3Region = "auto",
            s3AccessKeyId = "AKIA_TEST",
            s3SecretAccessKey = "SECRET_TEST",
            deviceId = "dev-phone"
        )

        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_760_000_000L, 1, "r2 hello", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest -> TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList() }
        )

        assertTrue(outcome is DeltaSyncRunOutcome.Synced)
        assertEquals(1_766_760_000_000L, watermarkStore.readWatermarks().lastSmsTsMs)
        assertEquals(1, historyStore.readEntries().size)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertTrue(req.path!!.startsWith("/aim-r2-bucket/dev-phone/delta_dev-phone_"))
        assertTrue(req.getHeader("Authorization")!!.startsWith("AWS4-HMAC-SHA256 "))
    }

    @Test
    fun coordinator_optionalAes256GcmEncryption_uploadsEncryptedAimencAndDecryptsToValidZip() = runTest {
        val stateDir = tempFolder.newFolder("state_enc_coord")
        val stagingDir = tempFolder.newFolder("staging_enc_coord")
        val watermarkStore = WatermarkStore(stateDir)
        val coordinator = DeltaSyncCoordinator(
            watermarkStore = watermarkStore,
            bundleBuilder = DeltaBundleBuilder()
        )

        server.enqueue(MockResponse().setResponseCode(200))

        val config = DeltaSyncConfig(
            destinationType = com.example.smsbackuprestore.data.model.SyncDestinationType.S3,
            s3EndpointUrl = server.url("/").toString(),
            s3Bucket = "encrypted-cloud-bucket",
            s3Region = "auto",
            s3AccessKeyId = "AKIA_ENC",
            s3SecretAccessKey = "SECRET_ENC",
            encryptUploads = true,
            encryptionPassphrase = "my-strong-cloud-passphrase",
            deviceId = "dev-phone"
        )

        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { flowOf(SmsMessage("+1555", 1_766_770_000_000L, 1, "secret message", 1, 0L, 0)) },
            extractMms = { emptyFlow() },
            extractCalls = { emptyFlow() },
            openMmsPartStream = { null },
            planAudioBatch = { _, manifest -> TalkerAcrDiffPlanner.planNextBatch(emptyList(), manifest) to emptyList() }
        )

        assertTrue(outcome is DeltaSyncRunOutcome.Synced)
        assertEquals("Both plaintext and encrypted staging temps must be deleted", 0, stagingDir.listFiles()?.size ?: 0)

        val req = server.takeRequest()
        assertTrue("Uploaded key should carry .zip.aimenc extension", req.path!!.endsWith(".zip.aimenc"))
        val encryptedBytes = req.body.readByteArray()
        assertTrue(encryptedBytes.take(7).toByteArray().decodeToString() == "AIMENC1")

        // Verify full decryption back to a valid ZIP containing manifest.json
        val encTemp = tempFolder.newFile("downloaded.zip.aimenc").apply { writeBytes(encryptedBytes) }
        val decTemp = tempFolder.newFile("restored.zip")
        com.example.smsbackuprestore.data.crypto.BundleEncryptor.decryptFile(encTemp, decTemp, "my-strong-cloud-passphrase")
        java.util.zip.ZipFile(decTemp).use { zip ->
            assertTrue("Decrypted ZIP must contain manifest.json", zip.getEntry("manifest.json") != null)
            assertTrue("Decrypted ZIP must contain sms/sms_delta.xml", zip.getEntry("sms/sms_delta.xml") != null)
        }
    }
}

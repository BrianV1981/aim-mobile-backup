package com.aim.mobilebackup.worker

import android.content.Intent
import com.aim.mobilebackup.data.archiver.AudioPayloadItem
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.extraction.DiscoveredAudioFile
import com.aim.mobilebackup.data.extraction.TalkerAcrDiffPlanner
import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeltaCounts
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.state.WatermarkStore
import com.aim.mobilebackup.data.sync.AimCalendarSyncEngine
import com.aim.mobilebackup.data.sync.DeltaSyncCoordinator
import com.aim.mobilebackup.data.sync.DeltaSyncRunOutcome
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class ContinuationDrainPolicyAndBootstrapTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun dummyReceipt(bundleId: String = "delta_dev-phone_1"): DeltaAckReceipt =
        DeltaAckReceipt(
            status = "accepted",
            bundleId = bundleId,
            deviceId = "dev-phone",
            sha256 = "a".repeat(64),
            bytesReceived = 1024L,
            duplicate = false,
            receivedAt = "2026-12-30T04:00:00Z"
        )

    @Test
    fun continuationDrainPolicy_chainsOnRemainingBacklogAndStopsOnStallCompletionOrMaxDepth() {
        val mmsPending = DeltaSyncRunOutcome.Synced(
            batchesSent = 3,
            lastReceipt = dummyReceipt(),
            totalCounts = DeltaCounts(mms = 12, media = 24),
            totalBytesSent = 240_000_000L,
            remainingAudioFiles = 0,
            hasMoreMms = true
        )
        assertTrue(ContinuationDrainPolicy.shouldEnqueueContinuation(mmsPending, chainDepth = 0))
        assertEquals(1, ContinuationDrainPolicy.nextChainDepth(0))

        val audioPending = mmsPending.copy(hasMoreMms = false, remainingAudioFiles = 17)
        assertTrue(ContinuationDrainPolicy.shouldEnqueueContinuation(audioPending, chainDepth = 5))
        assertTrue(
            ContinuationDrainPolicy.formatDrainProgressSummary(3, 17, false)
                .contains("17 audio queued")
        )

        // Completed backlog -> do not chain
        val drained = mmsPending.copy(hasMoreMms = false, remainingAudioFiles = 0)
        assertFalse(ContinuationDrainPolicy.shouldEnqueueContinuation(drained, chainDepth = 0))

        // Stall guard: 0 batches committed must NEVER loop even if remainingAudioFiles > 0
        val stalled = audioPending.copy(batchesSent = 0)
        assertFalse(ContinuationDrainPolicy.shouldEnqueueContinuation(stalled, chainDepth = 0))

        // Max chain depth guard
        assertTrue(
            ContinuationDrainPolicy.shouldEnqueueContinuation(
                audioPending,
                chainDepth = ContinuationDrainPolicy.DEFAULT_MAX_CHAIN_DEPTH - 1
            )
        )
        assertFalse(
            ContinuationDrainPolicy.shouldEnqueueContinuation(
                audioPending,
                chainDepth = ContinuationDrainPolicy.DEFAULT_MAX_CHAIN_DEPTH
            )
        )
        assertFalse(ContinuationDrainPolicy.shouldEnqueueContinuation(audioPending, chainDepth = -1))

        // Non-Synced outcomes never chain
        assertFalse(ContinuationDrainPolicy.shouldEnqueueContinuation(DeltaSyncRunOutcome.UpToDate, 0))
        assertFalse(
            ContinuationDrainPolicy.shouldEnqueueContinuation(
                DeltaSyncRunOutcome.Failed("network offline", retryable = true),
                0
            )
        )
    }

    @Test
    fun deltaSyncCoordinator_yieldsSliceCleanlyOnTimeBudgetAndDrainsMultiSliceBacklogToZero() = runTest {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val bodyBytes = request.body.readByteArray()
                    val sha = MessageDigest.getInstance("SHA-256")
                        .digest(bodyBytes)
                        .joinToString("") { "%02x".format(it) }
                    val bundleId = request.getHeader(AimCalendarSyncEngine.HEADER_BUNDLE_ID).orEmpty()
                    val deviceId = request.getHeader(AimCalendarSyncEngine.HEADER_DEVICE_ID).orEmpty()
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """{"status":"accepted","bundle_id":"$bundleId","device_id":"$deviceId","sha256":"$sha","bytes_received":${bodyBytes.size},"duplicate":false,"received_at":"2026-12-30T04:05:00Z"}"""
                        )
                }
            }
            server.start()

            val stateDir = tempFolder.newFolder("drain_state")
            val stagingDir = tempFolder.newFolder("drain_staging")
            val watermarkStore = WatermarkStore(stateDir)
            val coordinator = DeltaSyncCoordinator(
                watermarkStore = watermarkStore,
                bundleBuilder = DeltaBundleBuilder(),
                syncEngine = AimCalendarSyncEngine()
            )

            val config = DeltaSyncConfig(
                destinationType = SyncDestinationType.AIM_HTTP,
                serverUrl = server.url("/").toString(),
                authToken = "m2m-drain-token",
                deviceId = "dev-phone",
                maxAudioBatchCount = 1
            )

            val allRecordings = (1..7).map { idx ->
                val rel = "call_00$idx.m4a"
                val bytes = "audio-payload-$idx".toByteArray()
                rel to bytes
            }

            // Simulated wall clock advancing 100s per uploaded batch; budget is 180s -> 2 batches per slice
            var fakeClockMs = 1_767_000_000_000L
            val committedPerSlice = mutableListOf<Int>()
            var chainDepth = 0

            while (true) {
                val outcome = coordinator.runDeltaSync(
                    config = config,
                    stagingDir = stagingDir,
                    extractSms = { emptyFlow() },
                    extractMms = { emptyFlow() },
                    extractCalls = { emptyFlow() },
                    openMmsPartStream = { null },
                    planAudioBatch = { cfg, manifest ->
                        val discovered = allRecordings.map { (rel, bytes) ->
                            DiscoveredAudioFile(
                                fileName = rel,
                                relativePath = rel,
                                sizeBytes = bytes.size.toLong(),
                                lastModifiedMs = 1_767_000_000_000L,
                                sourceRef = rel
                            )
                        }
                        val plan = TalkerAcrDiffPlanner.planNextBatch(
                            discoveredFiles = discovered,
                            syncedManifest = manifest,
                            maxBatchCount = cfg.maxAudioBatchCount
                        )
                        if (plan.selected.isNotEmpty()) {
                            fakeClockMs += 100_000L // 100s elapsed per batch
                        }
                        val payloads = plan.selected.map { item ->
                            val bytes = allRecordings.first { it.first == item.relativePath }.second
                            AudioPayloadItem(
                                relativePath = item.relativePath,
                                sizeBytes = item.sizeBytes,
                                lastModifiedMs = item.lastModifiedMs,
                                openAudioStream = { ByteArrayInputStream(bytes) }
                            )
                        }
                        plan to payloads
                    },
                    maxBatchesPerRun = ContinuationDrainPolicy.BACKGROUND_MAX_BATCHES_PER_SLICE, // 3
                    maxSliceDurationMs = ContinuationDrainPolicy.BACKGROUND_MAX_SLICE_DURATION_MS, // 180_000 ms
                    clockMs = { fakeClockMs }
                )

                assertTrue("Expected Synced slice outcome: $outcome", outcome is DeltaSyncRunOutcome.Synced)
                val synced = outcome as DeltaSyncRunOutcome.Synced
                committedPerSlice.add(synced.batchesSent)

                if (ContinuationDrainPolicy.shouldEnqueueContinuation(synced, chainDepth)) {
                    chainDepth = ContinuationDrainPolicy.nextChainDepth(chainDepth)
                } else {
                    break
                }
            }

            // 7 total batches split cleanly into [2, 2, 2, 1] by the 3-minute slice time budget!
            assertEquals(listOf(2, 2, 2, 1), committedPerSlice)
            assertEquals(3, chainDepth)
            assertEquals(7, watermarkStore.readSyncedAudioManifest().entries.size)
            assertEquals(7, server.requestCount)
            assertTrue("Expected 0 leftover temp ZIPs in stagingDir", stagingDir.listFiles().isNullOrEmpty())

            // Follow-up check confirms steady-state 0-byte UpToDate
            val steadyOutcome = coordinator.runDeltaSync(
                config = config,
                stagingDir = stagingDir,
                extractSms = { emptyFlow() },
                extractMms = { emptyFlow() },
                extractCalls = { emptyFlow() },
                openMmsPartStream = { null },
                planAudioBatch = { cfg, manifest ->
                    val discovered = allRecordings.map { (rel, bytes) ->
                        DiscoveredAudioFile(
                            fileName = rel,
                            relativePath = rel,
                            sizeBytes = bytes.size.toLong(),
                            lastModifiedMs = 1_767_000_000_000L,
                            sourceRef = rel
                        )
                    }
                    TalkerAcrDiffPlanner.planNextBatch(
                        discoveredFiles = discovered,
                        syncedManifest = manifest,
                        maxBatchCount = cfg.maxAudioBatchCount
                    ) to emptyList()
                }
            )
            assertTrue(steadyOutcome is DeltaSyncRunOutcome.UpToDate)
            assertEquals(7, server.requestCount)
        }
    }

    @Test
    fun expeditedConstraintGuardAndBootstrapPolicy_enforceAndroidWorkManagerInvariants() {
        val baseReadyConfig = DeltaSyncConfig(
            serverUrl = "http://192.168.4.20:8765",
            authToken = "secret",
            deviceId = "dev-phone",
            requireBatteryNotLow = true,
            requireCharging = false,
            autoSyncEnabled = true,
            instantSyncEnabled = true
        )

        // AndroidX WorkManager rejects setExpedited when initialDelay > 0 or battery/charging constraints are set
        assertFalse(ContinuationDrainPolicy.canUseExpeditedWorkRequest(baseReadyConfig, initialDelayMs = 0L))
        assertFalse(
            ContinuationDrainPolicy.canUseExpeditedWorkRequest(
                baseReadyConfig.copy(requireBatteryNotLow = false),
                initialDelayMs = 5_000L
            )
        )
        assertFalse(
            ContinuationDrainPolicy.canUseExpeditedWorkRequest(
                baseReadyConfig.copy(requireBatteryNotLow = false, requireCharging = true),
                initialDelayMs = 0L
            )
        )
        assertTrue(
            ContinuationDrainPolicy.canUseExpeditedWorkRequest(
                baseReadyConfig.copy(requireBatteryNotLow = false, requireCharging = false),
                initialDelayMs = 0L
            )
        )

        // Bootstrap receiver action & readiness policy
        assertTrue(SyncScheduleBootstrapPolicy.isBootstrapAction(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(SyncScheduleBootstrapPolicy.isBootstrapAction(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertFalse(SyncScheduleBootstrapPolicy.isBootstrapAction(Intent.ACTION_AIRPLANE_MODE_CHANGED))
        assertFalse(SyncScheduleBootstrapPolicy.isBootstrapAction(null))

        assertTrue(SyncScheduleBootstrapPolicy.shouldEnsurePeriodicArmed(baseReadyConfig))
        assertTrue(SyncScheduleBootstrapPolicy.shouldEnsureInstantWatcherArmed(baseReadyConfig))

        val unconfigured = baseReadyConfig.copy(deviceId = "")
        assertFalse(SyncScheduleBootstrapPolicy.shouldEnsurePeriodicArmed(unconfigured))
        assertFalse(SyncScheduleBootstrapPolicy.shouldEnsureInstantWatcherArmed(unconfigured))
    }
}

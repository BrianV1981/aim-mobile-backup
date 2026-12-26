package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.archiver.AudioPayloadItem
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.archiver.DeltaBundleResult
import com.example.smsbackuprestore.data.extraction.AudioBatchPlan
import com.example.smsbackuprestore.data.extraction.TalkerAcrDiffPlanner
import com.example.smsbackuprestore.data.extraction.WatermarkQueryBuilder
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaAckReceipt
import com.example.smsbackuprestore.data.model.DeltaCounts
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.model.SyncedAudioManifest
import com.example.smsbackuprestore.data.state.WatermarkStore
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.InputStream

sealed class DeltaSyncRunOutcome {
    object UpToDate : DeltaSyncRunOutcome()

    data class Synced(
        val batchesSent: Int,
        val lastReceipt: DeltaAckReceipt,
        val totalCounts: DeltaCounts,
        val totalBytesSent: Long,
        val remainingAudioFiles: Int,
        val hasMoreMms: Boolean = false
    ) : DeltaSyncRunOutcome()

    data class Failed(
        val reason: String,
        val retryable: Boolean,
        val batchesCommittedBeforeFailure: Int = 0
    ) : DeltaSyncRunOutcome()
}

/**
 * Pure-JVM 4-stream Delta Sync Coordinator enforcing:
 * 1. Mandatory X-AIM-Device-ID & config validation before touching network
 * 2. Two-phase SHA-256 ACK: watermarks + synced_audio_manifest.json advance ONLY on verified HTTP 200
 * 3. Multi-batch TalkerACR catch-up loop (bounded by maxBatchesPerRun) with guaranteed temp ZIP cleanup
 */
class DeltaSyncCoordinator(
    private val watermarkStore: WatermarkStore,
    private val bundleBuilder: DeltaBundleBuilder,
    private val syncEngine: AimCalendarSyncEngine
) {
    suspend fun runDeltaSync(
        config: DeltaSyncConfig,
        stagingDir: File,
        extractSms: (sinceMs: Long) -> Flow<SmsMessage>,
        extractMms: (sinceSec: Long) -> Flow<MmsMessage>,
        extractCalls: (sinceMs: Long) -> Flow<CallLogEntry>,
        openMmsPartStream: (dataUri: String) -> InputStream?,
        planAudioBatch: (DeltaSyncConfig, SyncedAudioManifest) -> Pair<AudioBatchPlan, List<AudioPayloadItem>>,
        maxBatchesPerRun: Int = 5,
        onStageUpdate: (stage: String, detail: String) -> Unit = { _, _ -> }
    ): DeltaSyncRunOutcome {
        val errors = config.validationErrors()
        if (errors.isNotEmpty()) {
            return DeltaSyncRunOutcome.Failed(
                reason = errors.joinToString("; "),
                retryable = false
            )
        }

        var batchesCommitted = 0
        var lastReceipt: DeltaAckReceipt? = null
        var totalSms = 0
        var totalMms = 0
        var totalMedia = 0
        var totalCalls = 0
        var totalAudio = 0
        var totalBytesSent = 0L
        var remainingAudio = 0
        var hasMoreMms = false

        val telemetryCutoffMs = TalkerAcrDiffPlanner.parseBaselineCutoffMs(config.telemetryBaselineCutoffDate) ?: 0L
        val telemetryCutoffSec = telemetryCutoffMs / 1000L

        for (batchIndex in 1..maxBatchesPerRun.coerceAtLeast(1)) {
            val currentWatermarks = watermarkStore.readWatermarks()
            val syncedAudioManifest = watermarkStore.readSyncedAudioManifest()

            val smsSinceMs = maxOf(
                WatermarkQueryBuilder.computeSmsSinceMs(currentWatermarks.lastSmsTsMs),
                telemetryCutoffMs
            )
            // On continuation MMS batches (batchIndex > 1), advance strictly past lastMmsTsSec
            // so a dense 5-minute burst of large MMS videos cannot stall chunked catch-up.
            val rawMmsSinceSec = if (batchIndex > 1 && hasMoreMms) {
                currentWatermarks.lastMmsTsSec
            } else {
                WatermarkQueryBuilder.computeMmsSinceSec(currentWatermarks.lastMmsTsSec)
            }
            val mmsSinceSec = maxOf(rawMmsSinceSec, telemetryCutoffSec)
            val callSinceMs = maxOf(
                WatermarkQueryBuilder.computeCallSinceMs(currentWatermarks.lastCallTsMs),
                telemetryCutoffMs
            )

            onStageUpdate(
                "Scanning streams (batch $batchIndex)",
                "Querying deltas & planning media/audio chunk..."
            )

            val (audioPlan, audioItems) = planAudioBatch(config, syncedAudioManifest)
            remainingAudio = audioPlan.remainingAfterBatchCount

            val includeSmsAndCalls = (batchIndex == 1)
            val includeMms = (batchIndex == 1) || hasMoreMms

            val bundleResult = bundleBuilder.buildBundle(
                deviceId = config.deviceId,
                outputDir = stagingDir,
                currentWatermarks = currentWatermarks,
                smsFlow = if (includeSmsAndCalls) extractSms(smsSinceMs) else kotlinx.coroutines.flow.emptyFlow(),
                mmsFlow = if (includeMms) extractMms(mmsSinceSec) else kotlinx.coroutines.flow.emptyFlow(),
                callFlow = if (includeSmsAndCalls) extractCalls(callSinceMs) else kotlinx.coroutines.flow.emptyFlow(),
                includeMmsMedia = config.includeMmsMedia,
                openMmsPartStream = openMmsPartStream,
                maxMmsMediaBytes = config.maxMmsMediaBatchBytes,
                audioItems = audioItems
            )

            if (bundleResult is DeltaBundleResult.Empty) {
                hasMoreMms = false
                break
            }

            val ready = bundleResult as DeltaBundleResult.Ready
            hasMoreMms = ready.hasMoreMms
            try {
                onStageUpdate(
                    "Uploading ${ready.bundleId}",
                    "Streaming ${ready.sizeBytes / 1024} KB (SHA-256 ${ready.sha256Hex.take(10)}...)"
                )

                val uploadResult = syncEngine.uploadDeltaBundle(
                    serverUrl = config.serverUrl,
                    authToken = config.authToken,
                    deviceId = config.deviceId,
                    bundleId = ready.bundleId,
                    sha256Hex = ready.sha256Hex,
                    zipFile = ready.zipFile
                )

                when (uploadResult) {
                    is DeltaUploadResult.Accepted -> {
                        val committed = watermarkStore.commitAcknowledgedDelta(
                            sentBundleId = ready.bundleId,
                            expectedSha256Hex = ready.sha256Hex,
                            receipt = uploadResult.receipt,
                            candidateWatermarks = ready.candidateWatermarks,
                            shippedCounts = ready.manifest.counts,
                            shippedAudioEntries = ready.shippedAudioEntries,
                            bundleBytes = ready.sizeBytes,
                            acknowledgedAtIso = ready.createdAtIso
                        )
                        if (!committed) {
                            return DeltaSyncRunOutcome.Failed(
                                reason = "Local watermark commit rejected invalid ACK receipt",
                                retryable = true,
                                batchesCommittedBeforeFailure = batchesCommitted
                            )
                        }

                        batchesCommitted++
                        lastReceipt = uploadResult.receipt
                        totalSms += ready.manifest.counts.sms
                        totalMms += ready.manifest.counts.mms
                        totalMedia += ready.manifest.counts.media
                        totalCalls += ready.manifest.counts.calls
                        totalAudio += ready.manifest.counts.audio
                        totalBytesSent += ready.sizeBytes
                    }

                    is DeltaUploadResult.Rejected -> {
                        return DeltaSyncRunOutcome.Failed(
                            reason = uploadResult.reason,
                            retryable = uploadResult.retryable,
                            batchesCommittedBeforeFailure = batchesCommitted
                        )
                    }
                }
            } finally {
                if (ready.zipFile.exists()) {
                    ready.zipFile.delete()
                }
            }

            // Continue if more MMS media chunks or TalkerACR audio files remain queued
            if (!hasMoreMms && remainingAudio <= 0) {
                break
            }
        }

        val finalReceipt = lastReceipt ?: run {
            com.example.smsbackuprestore.data.state.DiagnosticLog.record(
                "Sync",
                "Up to date (0 new items past watermarks — 0 bytes sent)"
            )
            return DeltaSyncRunOutcome.UpToDate
        }
        return DeltaSyncRunOutcome.Synced(
            batchesSent = batchesCommitted,
            lastReceipt = finalReceipt,
            totalCounts = DeltaCounts(
                sms = totalSms,
                mms = totalMms,
                media = totalMedia,
                calls = totalCalls,
                audio = totalAudio
            ),
            totalBytesSent = totalBytesSent,
            remainingAudioFiles = remainingAudio,
            hasMoreMms = hasMoreMms
        )
    }
}

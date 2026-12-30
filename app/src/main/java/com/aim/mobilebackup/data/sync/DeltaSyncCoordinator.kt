package com.aim.mobilebackup.data.sync

import com.aim.mobilebackup.data.archiver.AudioPayloadItem
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.archiver.DeltaBundleResult
import com.aim.mobilebackup.data.auth.OAuthTokenStore
import com.aim.mobilebackup.data.crypto.BundleEncryptor
import com.aim.mobilebackup.data.extraction.AudioBatchPlan
import com.aim.mobilebackup.data.extraction.TalkerAcrDiffPlanner
import com.aim.mobilebackup.data.extraction.WatermarkQueryBuilder
import com.aim.mobilebackup.data.model.CallLogEntry
import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeltaCounts
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.MmsMessage
import com.aim.mobilebackup.data.model.SmsMessage
import com.aim.mobilebackup.data.model.SyncHistoryEntry
import com.aim.mobilebackup.data.model.SyncOutcomeStatus
import com.aim.mobilebackup.data.model.SyncTrigger
import com.aim.mobilebackup.data.model.SyncedAudioManifest
import com.aim.mobilebackup.data.state.SyncHistoryStore
import com.aim.mobilebackup.data.state.WatermarkStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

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
    private val syncEngine: AimCalendarSyncEngine = AimCalendarSyncEngine(),
    private val historyStore: SyncHistoryStore? = null,
    private val oauthTokenStore: OAuthTokenStore? = null,
    private val destinationProvider: (DeltaSyncConfig) -> SyncDestination = { cfg ->
        SyncDestinationFactory.create(cfg, syncEngine, oauthTokenStore)
    }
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
        maxSliceDurationMs: Long = Long.MAX_VALUE,
        clockMs: () -> Long = { System.currentTimeMillis() },
        trigger: SyncTrigger = SyncTrigger.MANUAL,
        onStageUpdate: (stage: String, detail: String) -> Unit = { _, _ -> }
    ): DeltaSyncRunOutcome = SyncExecutionLock.mutex.withLock {
        val startedAtMs = clockMs()
        val errors = config.validationErrors()
        if (errors.isNotEmpty()) {
            val reason = errors.joinToString("; ")
            recordHistory(
                startedAtMs = startedAtMs,
                trigger = trigger,
                deviceId = config.deviceId.trim().ifBlank { "unset" },
                outcome = SyncOutcomeStatus.FAILED,
                errorMessage = reason
            )
            return@withLock DeltaSyncRunOutcome.Failed(
                reason = reason,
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

        val destination = destinationProvider(config)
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
            var encryptedTempFile: File? = null
            try {
                val uploadFile: File
                val uploadSha256: String
                val uploadBytes: Long
                if (config.encryptUploads && config.encryptionPassphrase.isNotBlank()) {
                    onStageUpdate(
                        "Encrypting ${ready.bundleId}",
                        "Applying AES-256-GCM client-side envelope..."
                    )
                    val targetEnc = File(stagingDir, "${ready.bundleId}.zip${BundleEncryptor.ENCRYPTED_EXTENSION}")
                    val encrypted = BundleEncryptor.encryptFile(
                        inputFile = ready.zipFile,
                        outputFile = targetEnc,
                        passphrase = config.encryptionPassphrase
                    )
                    encryptedTempFile = encrypted.encryptedFile
                    uploadFile = encrypted.encryptedFile
                    uploadSha256 = encrypted.sha256Hex
                    uploadBytes = encrypted.sizeBytes
                } else {
                    uploadFile = ready.zipFile
                    uploadSha256 = ready.sha256Hex
                    uploadBytes = ready.sizeBytes
                }

                onStageUpdate(
                    "Uploading ${ready.bundleId} (${destination.name})",
                    "Streaming ${uploadBytes / 1024} KB (SHA-256 ${uploadSha256.take(10)}...)"
                )

                val uploadResult = destination.uploadBundle(
                    deviceId = config.deviceId,
                    bundleId = ready.bundleId,
                    sha256Hex = uploadSha256,
                    zipFile = uploadFile
                )

                when (uploadResult) {
                    is DeltaUploadResult.Accepted -> {
                        val committed = watermarkStore.commitAcknowledgedDelta(
                            sentBundleId = ready.bundleId,
                            expectedSha256Hex = uploadSha256,
                            receipt = uploadResult.receipt,
                            candidateWatermarks = ready.candidateWatermarks,
                            shippedCounts = ready.manifest.counts,
                            shippedAudioEntries = ready.shippedAudioEntries,
                            bundleBytes = uploadBytes,
                            acknowledgedAtIso = ready.createdAtIso
                        )
                        if (!committed) {
                            val reason = "Local watermark commit rejected invalid ACK receipt"
                            recordHistory(
                                startedAtMs = startedAtMs,
                                trigger = trigger,
                                deviceId = config.deviceId.trim(),
                                outcome = SyncOutcomeStatus.FAILED,
                                batchesSent = batchesCommitted,
                                bundleId = lastReceipt?.bundleId,
                                sha256 = lastReceipt?.sha256,
                                bytesSent = totalBytesSent,
                                counts = DeltaCounts(totalSms, totalMms, totalMedia, totalCalls, totalAudio),
                                errorMessage = reason
                            )
                            return@withLock DeltaSyncRunOutcome.Failed(
                                reason = reason,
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
                        totalBytesSent += uploadBytes
                    }

                    is DeltaUploadResult.Rejected -> {
                        recordHistory(
                            startedAtMs = startedAtMs,
                            trigger = trigger,
                            deviceId = config.deviceId.trim(),
                            outcome = SyncOutcomeStatus.FAILED,
                            batchesSent = batchesCommitted,
                            bundleId = lastReceipt?.bundleId,
                            sha256 = lastReceipt?.sha256,
                            bytesSent = totalBytesSent,
                            counts = DeltaCounts(totalSms, totalMms, totalMedia, totalCalls, totalAudio),
                            errorMessage = uploadResult.reason
                        )
                        return@withLock DeltaSyncRunOutcome.Failed(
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
                encryptedTempFile?.let { enc ->
                    if (enc.exists()) enc.delete()
                }
            }

            // Continue if more MMS media chunks or TalkerACR audio files remain queued
            if (!hasMoreMms && remainingAudio <= 0) {
                break
            }

            // Yield slice cleanly if elapsed wall-clock budget is reached so WorkManager chains
            // the remaining backlog under a fresh 10-minute OS execution timer.
            val elapsedSliceMs = (clockMs() - startedAtMs).coerceAtLeast(0L)
            if (com.aim.mobilebackup.worker.ContinuationDrainPolicy.shouldYieldSliceForTimeBudget(
                    batchesCommittedInSlice = batchesCommitted,
                    elapsedSliceMs = elapsedSliceMs,
                    maxSliceDurationMs = maxSliceDurationMs
                )
            ) {
                break
            }
        }

        val finalReceipt = lastReceipt ?: run {
            com.aim.mobilebackup.data.state.DiagnosticLog.record(
                "Sync",
                "Up to date (0 new items past watermarks — 0 bytes sent)"
            )
            recordHistory(
                startedAtMs = startedAtMs,
                trigger = trigger,
                deviceId = config.deviceId.trim(),
                outcome = SyncOutcomeStatus.UP_TO_DATE
            )
            return@withLock DeltaSyncRunOutcome.UpToDate
        }

        val counts = DeltaCounts(
            sms = totalSms,
            mms = totalMms,
            media = totalMedia,
            calls = totalCalls,
            audio = totalAudio
        )
        recordHistory(
            startedAtMs = startedAtMs,
            trigger = trigger,
            deviceId = config.deviceId.trim(),
            outcome = SyncOutcomeStatus.SYNCED,
            batchesSent = batchesCommitted,
            bundleId = finalReceipt.bundleId,
            sha256 = finalReceipt.sha256,
            bytesSent = totalBytesSent,
            counts = counts
        )
        DeltaSyncRunOutcome.Synced(
            batchesSent = batchesCommitted,
            lastReceipt = finalReceipt,
            totalCounts = counts,
            totalBytesSent = totalBytesSent,
            remainingAudioFiles = remainingAudio,
            hasMoreMms = hasMoreMms
        )
    }

    private fun recordHistory(
        startedAtMs: Long,
        trigger: SyncTrigger,
        deviceId: String,
        outcome: SyncOutcomeStatus,
        batchesSent: Int = 0,
        bundleId: String? = null,
        sha256: String? = null,
        bytesSent: Long = 0L,
        counts: DeltaCounts = DeltaCounts(),
        errorMessage: String? = null
    ) {
        val store = historyStore ?: return
        val finishedAtMs = System.currentTimeMillis()
        val durationMs = (finishedAtMs - startedAtMs).coerceAtLeast(0L)
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(finishedAtMs))
        store.append(
            SyncHistoryEntry(
                id = "${finishedAtMs}_${UUID.randomUUID().toString().take(8)}",
                timestampMs = finishedAtMs,
                timestampIso = iso,
                trigger = trigger,
                deviceId = deviceId,
                outcome = outcome,
                batchesSent = batchesSent,
                bundleId = bundleId,
                sha256 = sha256,
                bytesSent = bytesSent,
                durationMs = durationMs,
                counts = counts,
                errorMessage = errorMessage
            )
        )
    }
}

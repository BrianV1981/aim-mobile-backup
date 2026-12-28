package com.example.smsbackuprestore.data.restore

import java.io.File
import java.util.zip.ZipFile

/**
 * Pure-JVM orchestrator for the Sovereign Restore Engine.
 *
 * Guarantees:
 * - Zero deletion or overwrite of existing handset data
 * - Automatic cleanup of decrypted temporary ZIPs in finally
 * - Bounded error capture so a single corrupt record never aborts the entire restore
 */
class RestoreEngine(
    private val reader: DeltaBundleReader = DeltaBundleReader()
) {

    fun restore(
        sourceFile: File,
        passphrase: String?,
        options: RestoreOptions,
        target: HandsetRestoreTarget,
        tempWorkDir: File,
        onProgress: (RestoreProgress) -> Unit = {}
    ): RestoreSummary {
        val startMs = System.currentTimeMillis()
        require(options.anySelected) { "Select at least one stream to restore" }

        onProgress(RestoreProgress("Opening Bundle", sourceFile.name))

        reader.prepareReadableZip(sourceFile, passphrase, tempWorkDir).use { prepared ->
            val inspection = reader.inspectZipFile(
                zipFile = prepared.zipFile,
                sourceFileName = sourceFile.name,
                isEncrypted = prepared.isDecryptedTemp,
                sourceSizeBytes = prepared.sourceSizeBytes,
                sourceSha256Hex = prepared.sourceSha256Hex
            )

            val totalPlanned = (if (options.restoreSms) inspection.smsCount else 0) +
                (if (options.restoreMms) inspection.mmsCount else 0) +
                (if (options.restoreCalls) inspection.callCount else 0) +
                (if (options.restoreAudio) inspection.audioEntryCount else 0)

            var processed = 0
            var smsInserted = 0
            var smsSkipped = 0
            var mmsInserted = 0
            var mmsSkipped = 0
            var mmsMediaRestored = 0
            var callsInserted = 0
            var callsSkipped = 0
            var audioExtracted = 0
            var audioSkipped = 0
            val errors = mutableListOf<String>()

            fun recordError(msg: String) {
                if (errors.size < MAX_RECORDED_ERRORS) {
                    errors.add(msg)
                }
            }

            // 1. Stream SMS & MMS
            if (options.restoreSms || options.restoreMms) {
                onProgress(
                    RestoreProgress(
                        stage = "Restoring Messages",
                        detail = "Streaming sms_delta.xml...",
                        processed = processed,
                        total = totalPlanned
                    )
                )
                reader.streamSmsAndMms(
                    zipFile = prepared.zipFile,
                    onSms = { sms ->
                        if (!options.restoreSms) return@streamSmsAndMms
                        try {
                            when (target.insertSmsIfMissing(sms)) {
                                InsertOutcome.INSERTED -> smsInserted++
                                InsertOutcome.SKIPPED_DUPLICATE -> smsSkipped++
                                InsertOutcome.FAILED -> recordError("SMS insert failed (${sms.address})")
                            }
                        } catch (e: Exception) {
                            recordError("SMS error (${sms.address}): ${e.message ?: e::class.java.simpleName}")
                        }
                        processed++
                        if (processed % PROGRESS_REPORT_STEP == 0 || processed == totalPlanned) {
                            onProgress(
                                RestoreProgress(
                                    stage = "Restoring Messages",
                                    detail = "SMS: $smsInserted inserted, $smsSkipped skipped",
                                    processed = processed,
                                    total = totalPlanned
                                )
                            )
                        }
                    },
                    onMms = { mms, openMedia ->
                        if (!options.restoreMms) return@streamSmsAndMms
                        try {
                            val res = target.insertMmsIfMissing(mms, openMedia)
                            when (res.outcome) {
                                InsertOutcome.INSERTED -> {
                                    mmsInserted++
                                    mmsMediaRestored += res.mediaPartsWritten
                                }
                                InsertOutcome.SKIPPED_DUPLICATE -> mmsSkipped++
                                InsertOutcome.FAILED -> recordError(
                                    res.errorDetail ?: "MMS insert failed (${mms.address})"
                                )
                            }
                        } catch (e: Exception) {
                            recordError("MMS error (${mms.address}): ${e.message ?: e::class.java.simpleName}")
                        }
                        processed++
                        onProgress(
                            RestoreProgress(
                                stage = "Restoring MMS Media",
                                detail = "MMS: $mmsInserted inserted ($mmsMediaRestored media), $mmsSkipped skipped",
                                processed = processed,
                                total = totalPlanned
                            )
                        )
                    }
                )
            }

            // 2. Stream Call Logs
            if (options.restoreCalls) {
                onProgress(
                    RestoreProgress(
                        stage = "Restoring Call Logs",
                        detail = "Streaming calls_delta.xml...",
                        processed = processed,
                        total = totalPlanned
                    )
                )
                reader.streamCalls(
                    zipFile = prepared.zipFile,
                    onCall = { call ->
                        try {
                            when (target.insertCallIfMissing(call)) {
                                InsertOutcome.INSERTED -> callsInserted++
                                InsertOutcome.SKIPPED_DUPLICATE -> callsSkipped++
                                InsertOutcome.FAILED -> recordError("Call insert failed (${call.number})")
                            }
                        } catch (e: Exception) {
                            recordError("Call error (${call.number}): ${e.message ?: e::class.java.simpleName}")
                        }
                        processed++
                        if (processed % PROGRESS_REPORT_STEP == 0 || processed == totalPlanned) {
                            onProgress(
                                RestoreProgress(
                                    stage = "Restoring Call Logs",
                                    detail = "Calls: $callsInserted inserted, $callsSkipped skipped",
                                    processed = processed,
                                    total = totalPlanned
                                )
                            )
                        }
                    }
                )
            }

            // 3. Non-destructive Audio + Sidecar extraction
            if (options.restoreAudio) {
                val audioPaths = reader.listAudioAndSidecarPaths(prepared.zipFile)
                if (audioPaths.isNotEmpty()) {
                    onProgress(
                        RestoreProgress(
                            stage = "Extracting Call Audio",
                            detail = "${audioPaths.size} audio & metadata entries",
                            processed = processed,
                            total = totalPlanned
                        )
                    )
                    ZipFile(prepared.zipFile).use { zip ->
                        for (entryPath in audioPaths) {
                            val isSidecar = entryPath.contains("/.props/") ||
                                entryPath.endsWith(".json", ignoreCase = true)
                            val outcome = target.extractAudioEntryIfMissing(entryPath) {
                                zip.getEntry(entryPath)?.let { zip.getInputStream(it) }
                            }
                            if (!isSidecar) {
                                when {
                                    outcome.extracted -> audioExtracted++
                                    outcome.skippedExisting -> audioSkipped++
                                    else -> recordError(outcome.errorDetail ?: "Audio extract failed ($entryPath)")
                                }
                                processed++
                                onProgress(
                                    RestoreProgress(
                                        stage = "Extracting Call Audio",
                                        detail = "Audio: $audioExtracted restored, $audioSkipped already present",
                                        processed = processed,
                                        total = totalPlanned
                                    )
                                )
                            } else if (!outcome.extracted && !outcome.skippedExisting && outcome.errorDetail != null) {
                                recordError(outcome.errorDetail)
                            }
                        }
                    }
                }
            }

            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return RestoreSummary(
                bundleId = inspection.bundleId,
                deviceId = inspection.deviceId,
                smsInserted = smsInserted,
                smsSkippedDuplicate = smsSkipped,
                mmsInserted = mmsInserted,
                mmsSkippedDuplicate = mmsSkipped,
                mmsMediaRestored = mmsMediaRestored,
                callsInserted = callsInserted,
                callsSkippedDuplicate = callsSkipped,
                audioExtracted = audioExtracted,
                audioSkippedExisting = audioSkipped,
                audioOutputLabel = target.audioDestinationLabel(),
                errors = errors.toList(),
                durationMs = elapsed
            )
        }
    }

    companion object {
        private const val PROGRESS_REPORT_STEP = 25
        private const val MAX_RECORDED_ERRORS = 25
    }
}

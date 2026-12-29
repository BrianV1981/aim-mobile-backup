package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.sync.RemoteBundleDescriptor
import com.example.smsbackuprestore.data.sync.RemoteBundleDownloadResult
import com.example.smsbackuprestore.data.sync.SyncDestination
import java.io.File

/**
 * Pure-JVM coordinator for Server & Cloud multi-bundle chronological restore.
 *
 * Streams and replays remote delta bundles oldest -> newest one bundle at a time,
 * deleting each temporary downloaded ZIP immediately after replay so handset storage
 * overhead stays bounded to a single bundle regardless of multi-gigabyte archive depth.
 */
class RemoteRestoreCoordinator(
    private val restoreEngine: RestoreEngine = RestoreEngine()
) {

    fun restoreRemoteBundles(
        destination: SyncDestination,
        sourceDeviceId: String,
        bundles: List<RemoteBundleDescriptor>,
        passphrase: String?,
        options: RestoreOptions,
        targetFactory: (bundleId: String) -> HandsetRestoreTarget,
        tempWorkDir: File,
        onProgress: (RestoreProgress) -> Unit = {}
    ): RestoreSummary {
        require(bundles.isNotEmpty()) { "No remote bundles selected to restore" }
        require(options.anySelected) { "Select at least one stream to restore" }

        val startMs = System.currentTimeMillis()
        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()

        // Strictly enforce chronological oldest -> newest replay order
        val ordered = bundles.sortedBy { it.fileName }
        val totalBundles = ordered.size

        var bundlesSucceeded = 0
        var totalBytesDownloaded = 0L
        var smsInserted = 0
        var smsSkipped = 0
        var mmsInserted = 0
        var mmsSkipped = 0
        var mmsMediaRestored = 0
        var callsInserted = 0
        var callsSkipped = 0
        var audioExtracted = 0
        var audioSkipped = 0
        var lastAudioLabel = ""
        val errors = mutableListOf<String>()

        fun recordError(msg: String) {
            if (errors.size < MAX_ERRORS) {
                errors.add(msg)
            }
        }

        for ((idx, descriptor) in ordered.withIndex()) {
            val stepNum = idx + 1
            onProgress(
                RestoreProgress(
                    stage = "Downloading Bundle $stepNum / $totalBundles",
                    detail = descriptor.fileName,
                    processed = idx,
                    total = totalBundles
                )
            )

            val safeLocalName = descriptor.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val scratchFile = File(tempWorkDir, "dl_${stepNum}_$safeLocalName")

            try {
                when (val dl = destination.downloadRemoteBundle(sourceDeviceId, descriptor, scratchFile)) {
                    is RemoteBundleDownloadResult.Failure -> {
                        recordError("Download failed (${descriptor.fileName}): ${dl.reason}")
                        continue
                    }
                    is RemoteBundleDownloadResult.Downloaded -> {
                        totalBytesDownloaded += dl.bytesWritten
                        val singleSummary = restoreEngine.restore(
                            sourceFile = dl.file,
                            passphrase = passphrase,
                            options = options,
                            target = targetFactory(descriptor.bundleId),
                            tempWorkDir = tempWorkDir,
                            onProgress = { sub ->
                                onProgress(
                                    RestoreProgress(
                                        stage = "Bundle $stepNum / $totalBundles · ${sub.stage}",
                                        detail = sub.detail,
                                        processed = idx,
                                        total = totalBundles
                                    )
                                )
                            }
                        )
                        bundlesSucceeded++
                        smsInserted += singleSummary.smsInserted
                        smsSkipped += singleSummary.smsSkippedDuplicate
                        mmsInserted += singleSummary.mmsInserted
                        mmsSkipped += singleSummary.mmsSkippedDuplicate
                        mmsMediaRestored += singleSummary.mmsMediaRestored
                        callsInserted += singleSummary.callsInserted
                        callsSkipped += singleSummary.callsSkippedDuplicate
                        audioExtracted += singleSummary.audioExtracted
                        audioSkipped += singleSummary.audioSkippedExisting
                        if (singleSummary.audioOutputLabel.isNotBlank()) {
                            lastAudioLabel = singleSummary.audioOutputLabel
                        }
                        singleSummary.errors.forEach { recordError(it) }
                    }
                }
            } catch (e: Exception) {
                recordError("Bundle ${descriptor.fileName}: ${e.message ?: e::class.java.simpleName}")
            } finally {
                if (scratchFile.exists()) {
                    scratchFile.delete()
                }
            }
        }

        onProgress(
            RestoreProgress(
                stage = "Completed",
                detail = "$bundlesSucceeded / $totalBundles bundles replayed",
                processed = totalBundles,
                total = totalBundles
            )
        )

        val labelId = if (ordered.size == 1) {
            ordered.single().bundleId
        } else {
            "${ordered.first().bundleId} .. ${ordered.last().bundleId}"
        }

        return RestoreSummary(
            bundleId = labelId,
            deviceId = sourceDeviceId,
            bundlesRestored = bundlesSucceeded,
            bytesDownloaded = totalBytesDownloaded,
            smsInserted = smsInserted,
            smsSkippedDuplicate = smsSkipped,
            mmsInserted = mmsInserted,
            mmsSkippedDuplicate = mmsSkipped,
            mmsMediaRestored = mmsMediaRestored,
            callsInserted = callsInserted,
            callsSkippedDuplicate = callsSkipped,
            audioExtracted = audioExtracted,
            audioSkippedExisting = audioSkipped,
            audioOutputLabel = lastAudioLabel,
            errors = errors.toList(),
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    companion object {
        private const val MAX_ERRORS = 30
    }
}

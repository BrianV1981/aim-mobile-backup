package com.aim.mobilebackup.worker

import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.sync.DeltaSyncRunOutcome

/**
 * Pure-JVM decision policy governing multi-batch catch-up continuation drains (`1 GB - 10 GB+`
 * Day-1 or post-travel migrations) while keeping each individual WorkManager slice safely below
 * Android 14/15's 10-minute `JobScheduler` execution cutoff.
 */
object ContinuationDrainPolicy {
    /**
     * Capped to 3 batches per background worker slice (`<= 240 MB` MMS media or `<= 150 MB` audio)
     * plus an elapsed wall-clock slice budget so residential / cellular Tailscale uplinks never hit
     * Android 15's 10-minute background worker timeout mid-upload.
     */
    const val BACKGROUND_MAX_BATCHES_PER_SLICE = 3
    const val BACKGROUND_MAX_SLICE_DURATION_MS = 3L * 60L * 1000L // 3 minutes
    const val MANUAL_MAX_BATCHES_PER_SLICE = 3

    /**
     * Hard upper bound (`60 * 3 = 180` batches = up to ~14.4 GB MMS media or 36,000 recordings)
     * preventing runaway loops if a device provider ever misbehaves.
     */
    const val DEFAULT_MAX_CHAIN_DEPTH = 60
    const val CONTINUATION_BREATHING_DELAY_SECONDS = 5L

    fun hasRemainingBacklog(outcome: DeltaSyncRunOutcome.Synced): Boolean {
        return outcome.hasMoreMms || outcome.remainingAudioFiles > 0
    }

    /**
     * Returns `true` strictly when:
     * 1. [outcome] is [DeltaSyncRunOutcome.Synced] with remaining MMS chunks or un-synced audio
     * 2. At least one batch actually committed (`outcome.batchesSent > 0`), preventing infinite
     *    stall loops on unreadable/corrupt items
     * 3. [chainDepth] is within `[0, maxChainDepth)`
     */
    fun shouldEnqueueContinuation(
        outcome: DeltaSyncRunOutcome,
        chainDepth: Int,
        maxChainDepth: Int = DEFAULT_MAX_CHAIN_DEPTH
    ): Boolean {
        if (outcome !is DeltaSyncRunOutcome.Synced) return false
        if (!hasRemainingBacklog(outcome)) return false
        if (outcome.batchesSent <= 0) return false
        if (maxChainDepth <= 0) return false
        return chainDepth in 0 until maxChainDepth
    }

    fun nextChainDepth(currentChainDepth: Int): Int {
        return currentChainDepth.coerceAtLeast(0) + 1
    }

    /**
     * Determines whether the current slice should yield cleanly after committing at least one
     * verified batch so the next batch starts under a fresh WorkManager 10-minute OS clock.
     */
    fun shouldYieldSliceForTimeBudget(
        batchesCommittedInSlice: Int,
        elapsedSliceMs: Long,
        maxSliceDurationMs: Long = BACKGROUND_MAX_SLICE_DURATION_MS
    ): Boolean {
        if (batchesCommittedInSlice <= 0) return false
        if (maxSliceDurationMs <= 0L || maxSliceDurationMs == Long.MAX_VALUE) return false
        return elapsedSliceMs >= maxSliceDurationMs
    }

    /**
     * AndroidX WorkManager `OneTimeWorkRequest.Builder.setExpedited(...)` throws
     * `IllegalArgumentException` if `initialDelay > 0` OR if battery/charging/idle/ContentUri
     * constraints are attached (expedited work supports only network and storage constraints).
     */
    fun canUseExpeditedWorkRequest(
        config: DeltaSyncConfig,
        initialDelayMs: Long
    ): Boolean {
        if (initialDelayMs > 0L) return false
        if (config.requireBatteryNotLow || config.requireCharging) return false
        return true
    }

    fun formatDrainProgressSummary(
        totalBatchesSent: Int,
        remainingAudioFiles: Int,
        hasMoreMms: Boolean
    ): String {
        val parts = mutableListOf<String>()
        if (hasMoreMms) parts.add("more MMS chunks queued")
        if (remainingAudioFiles > 0) parts.add("$remainingAudioFiles audio queued")
        val tail = if (parts.isEmpty()) "finalizing" else parts.joinToString(" + ")
        return "Batch $totalBatchesSent verified · $tail"
    }
}

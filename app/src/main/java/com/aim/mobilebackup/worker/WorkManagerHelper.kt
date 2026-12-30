package com.aim.mobilebackup.worker

import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import java.util.concurrent.TimeUnit

object WorkManagerHelper {
    const val DELTA_SYNC_WORK_NAME = "aim_delta_sync_periodic_work"
    const val INSTANT_SYNC_WORK_NAME = "aim_delta_sync_instant_watcher"
    const val RECORDING_FINALIZED_WORK_NAME = "aim_delta_sync_recorder_handshake"
    const val CONTINUATION_DRAIN_WORK_NAME = "aim_delta_sync_continuation_drain"
    const val KEY_SYNC_TRIGGER = "aim_sync_trigger"
    const val KEY_IS_CONTENT_URI_WATCHER = "aim_is_content_uri_watcher"
    const val KEY_CHAIN_DEPTH = "aim_continuation_chain_depth"
    const val TRIGGER_SCHEDULED = "scheduled"
    const val TRIGGER_INSTANT = "instant"
    const val MIN_INTERVAL_MINUTES = 15L
    const val RECORDING_FINALIZED_SETTLE_DELAY_SECONDS = 3L

    /**
     * Applies both the custom periodic schedule and the event-driven ContentUriTrigger watcher.
     */
    fun scheduleDeltaSync(context: Context, config: DeltaSyncConfig) {
        schedulePeriodicSync(context, config)
        scheduleInstantSyncWatcher(context, config, replaceExisting = true)
    }

    fun schedulePeriodicSync(
        context: Context,
        config: DeltaSyncConfig,
        keepExistingIfArmed: Boolean = false
    ) {
        if (!config.autoSyncEnabled || !config.isReadyForSync) {
            cancelPeriodicSync(context)
            return
        }

        val intervalMinutes = ScheduleDelayCalculator.normalizeIntervalMinutes(config.syncIntervalMinutes)
        val initialDelayMs = ScheduleDelayCalculator.computeInitialDelayMs(config.preferredSyncTimeHhMm)

        val constraints = buildBaseConstraints(config).build()
        val builder = PeriodicWorkRequestBuilder<BackupWorker>(
            intervalMinutes, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setInputData(workDataOf(KEY_SYNC_TRIGGER to TRIGGER_SCHEDULED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)

        if (initialDelayMs > 0L) {
            builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
        }

        val policy = if (keepExistingIfArmed) {
            ExistingPeriodicWorkPolicy.KEEP
        } else {
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
        }

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            DELTA_SYNC_WORK_NAME,
            policy,
            builder.build()
        )
    }

    /**
     * Registers an OS-backed WorkManager ContentUriTrigger watching SMS, MMS/RCS, and Call Logs.
     * Fires automatically shortly after a new call or text lands (with debounce so TalkerACR can
     * finalize .amr/.props files and rapid text bursts coalesce into one bundle).
     */
    fun scheduleInstantSyncWatcher(
        context: Context,
        config: DeltaSyncConfig,
        replaceExisting: Boolean = true
    ) {
        if (!config.instantSyncEnabled || !config.isReadyForSync) {
            cancelInstantSyncWatcher(context)
            return
        }

        val debounceSeconds = config.instantSyncDebounceSeconds.coerceIn(5L, 300L)
        val maxDelaySeconds = (debounceSeconds * 3L).coerceAtMost(300L)

        val constraints = buildBaseConstraints(config)
            .addContentUriTrigger(Telephony.Sms.CONTENT_URI, true)
            .addContentUriTrigger(Telephony.Mms.CONTENT_URI, true)
            .addContentUriTrigger(CallLog.Calls.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(debounceSeconds, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(maxDelaySeconds, TimeUnit.SECONDS)
            .build()

        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(constraints)
            .setInputData(
                workDataOf(
                    KEY_SYNC_TRIGGER to TRIGGER_INSTANT,
                    KEY_IS_CONTENT_URI_WATCHER to true
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()

        val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(
            INSTANT_SYNC_WORK_NAME,
            policy,
            request
        )
    }

    /**
     * Enqueues a debounced immediate incremental sync triggered by sibling A.I.M. Recorder's
     * explicit ACTION_RECORDING_FINALIZED broadcast. Uses its own unique work name so it never
     * disrupts an armed ContentUriTrigger SMS/Call watcher.
     */
    fun enqueueRecordingFinalizedSync(
        context: Context,
        config: DeltaSyncConfig,
        settleDelaySeconds: Long = RECORDING_FINALIZED_SETTLE_DELAY_SECONDS
    ) {
        if (!AimRecorderHandshakePolicy.shouldEnqueueSync(config)) {
            return
        }

        val delayMs = settleDelaySeconds.coerceAtLeast(0L) * 1000L
        val builder = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(buildBaseConstraints(config).build())
            .setInputData(
                workDataOf(
                    KEY_SYNC_TRIGGER to TRIGGER_INSTANT,
                    KEY_IS_CONTENT_URI_WATCHER to false,
                    KEY_CHAIN_DEPTH to 0
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)

        if (delayMs > 0L) {
            builder.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        } else if (ContinuationDrainPolicy.canUseExpeditedWorkRequest(config, delayMs)) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            RECORDING_FINALIZED_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            builder.build()
        )
    }

    /**
     * Enqueues a self-chained continuation drain worker slice whenever a background sync commits
     * a slice (`<= 3` batches / `< 3 min`) while `hasMoreMms` or `remainingAudioFiles > 0`.
     */
    fun enqueueContinuationDrainSync(
        context: Context,
        config: DeltaSyncConfig,
        nextChainDepth: Int,
        trigger: String = TRIGGER_SCHEDULED,
        breathingDelaySeconds: Long = ContinuationDrainPolicy.CONTINUATION_BREATHING_DELAY_SECONDS
    ) {
        if (!config.isReadyForSync || nextChainDepth > ContinuationDrainPolicy.DEFAULT_MAX_CHAIN_DEPTH) {
            return
        }

        val delayMs = breathingDelaySeconds.coerceAtLeast(0L) * 1000L
        val builder = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(buildBaseConstraints(config).build())
            .setInputData(
                workDataOf(
                    KEY_SYNC_TRIGGER to trigger,
                    KEY_IS_CONTENT_URI_WATCHER to false,
                    KEY_CHAIN_DEPTH to nextChainDepth
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)

        if (delayMs > 0L) {
            builder.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        } else if (ContinuationDrainPolicy.canUseExpeditedWorkRequest(config, delayMs)) {
            builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            CONTINUATION_DRAIN_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            builder.build()
        )
    }

    fun ensureInstantWatcherArmed(context: Context, config: DeltaSyncConfig) {
        if (config.instantSyncEnabled && config.isReadyForSync) {
            scheduleInstantSyncWatcher(context, config, replaceExisting = false)
        }
    }

    /**
     * Invoked on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`: preserves already-ticking periodic
     * timers (`KEEP`) while guaranteeing neither the periodic schedule nor the `ContentUriTrigger`
     * instant watcher was dropped across OS reboot or package upgrade.
     */
    fun ensureSchedulesArmedOnBootstrap(context: Context, config: DeltaSyncConfig) {
        if (SyncScheduleBootstrapPolicy.shouldEnsurePeriodicArmed(config)) {
            schedulePeriodicSync(context, config, keepExistingIfArmed = true)
        }
        if (SyncScheduleBootstrapPolicy.shouldEnsureInstantWatcherArmed(config)) {
            scheduleInstantSyncWatcher(context, config, replaceExisting = false)
        }
    }

    fun cancelDeltaSync(context: Context) {
        cancelPeriodicSync(context)
        cancelInstantSyncWatcher(context)
        WorkManager.getInstance(context).cancelUniqueWork(CONTINUATION_DRAIN_WORK_NAME)
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(DELTA_SYNC_WORK_NAME)
    }

    fun cancelInstantSyncWatcher(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(INSTANT_SYNC_WORK_NAME)
    }

    private fun buildBaseConstraints(config: DeltaSyncConfig): Constraints.Builder {
        return Constraints.Builder()
            .setRequiredNetworkType(
                if (config.requireUnmeteredWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresBatteryNotLow(config.requireBatteryNotLow)
            .setRequiresCharging(config.requireCharging)
    }
}

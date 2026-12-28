package com.example.smsbackuprestore.worker

import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import java.util.concurrent.TimeUnit

object WorkManagerHelper {
    const val DELTA_SYNC_WORK_NAME = "aim_delta_sync_periodic_work"
    const val INSTANT_SYNC_WORK_NAME = "aim_delta_sync_instant_watcher"
    const val RECORDING_FINALIZED_WORK_NAME = "aim_delta_sync_recorder_handshake"
    const val KEY_SYNC_TRIGGER = "aim_sync_trigger"
    const val KEY_IS_CONTENT_URI_WATCHER = "aim_is_content_uri_watcher"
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

    fun schedulePeriodicSync(context: Context, config: DeltaSyncConfig) {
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

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            DELTA_SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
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
    fun enqueueRecordingFinalizedSync(context: Context, config: DeltaSyncConfig) {
        if (!AimRecorderHandshakePolicy.shouldEnqueueSync(config)) {
            return
        }

        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(buildBaseConstraints(config).build())
            .setInitialDelay(RECORDING_FINALIZED_SETTLE_DELAY_SECONDS, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    KEY_SYNC_TRIGGER to TRIGGER_INSTANT,
                    KEY_IS_CONTENT_URI_WATCHER to false
                )
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            RECORDING_FINALIZED_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun ensureInstantWatcherArmed(context: Context, config: DeltaSyncConfig) {
        if (config.instantSyncEnabled && config.isReadyForSync) {
            scheduleInstantSyncWatcher(context, config, replaceExisting = false)
        }
    }

    fun cancelDeltaSync(context: Context) {
        cancelPeriodicSync(context)
        cancelInstantSyncWatcher(context)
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

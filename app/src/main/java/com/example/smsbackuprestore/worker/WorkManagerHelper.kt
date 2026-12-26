package com.example.smsbackuprestore.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import java.util.concurrent.TimeUnit

object WorkManagerHelper {
    const val DELTA_SYNC_WORK_NAME = "aim_delta_sync_periodic_work"
    const val MIN_INTERVAL_MINUTES = 15L

    fun scheduleDeltaSync(context: Context, config: DeltaSyncConfig) {
        if (!config.autoSyncEnabled || !config.isReadyForSync) {
            cancelDeltaSync(context)
            return
        }

        val intervalMinutes = config.syncIntervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (config.requireUnmeteredWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresBatteryNotLow(config.requireBatteryNotLow)
            .setRequiresCharging(config.requireCharging)
            .build()

        val request = PeriodicWorkRequestBuilder<BackupWorker>(
            intervalMinutes, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            DELTA_SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelDeltaSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(DELTA_SYNC_WORK_NAME)
    }
}

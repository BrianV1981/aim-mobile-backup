package com.aim.mobilebackup.worker

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters

/**
 * Backward-compatible [WorkerFactory] shim ensuring queued periodic schedules and
 * ContentUriTrigger instant watchers persisted in `androidx.work.workdb` under the legacy
 * `com.example.smsbackuprestore.worker.BackupWorker` class name continue executing with zero
 * dropped background jobs across in-place `adb install -r` upgrades to `v0.7.3+`.
 */
class LegacyCompatWorkerFactory : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters
    ): ListenableWorker? {
        return if (isSupportedBackupWorkerClassName(workerClassName)) {
            BackupWorker(appContext, workerParameters)
        } else {
            null
        }
    }

    companion object {
        const val LEGACY_BACKUP_WORKER_CLASS_NAME = "com.example.smsbackuprestore.worker.BackupWorker"
        const val CURRENT_BACKUP_WORKER_CLASS_NAME = "com.aim.mobilebackup.worker.BackupWorker"

        fun isSupportedBackupWorkerClassName(workerClassName: String?): Boolean {
            return workerClassName == CURRENT_BACKUP_WORKER_CLASS_NAME ||
                workerClassName == LEGACY_BACKUP_WORKER_CLASS_NAME
        }
    }
}

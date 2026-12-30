package com.aim.mobilebackup

import android.app.Application
import androidx.work.Configuration
import com.aim.mobilebackup.worker.LegacyCompatWorkerFactory

/**
 * Application entry point registering [LegacyCompatWorkerFactory] so WorkManager jobs persisted
 * under the pre-v0.7.3 internal class name seamlessly resolve to [com.aim.mobilebackup.worker.BackupWorker].
 */
class AimMobileBackupApplication : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(LegacyCompatWorkerFactory())
            .build()
}

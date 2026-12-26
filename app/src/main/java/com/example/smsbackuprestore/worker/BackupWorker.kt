package com.example.smsbackuprestore.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.extraction.CallLogExtractionEngine
import com.example.smsbackuprestore.data.extraction.ContactsExtractionEngine
import com.example.smsbackuprestore.data.extraction.ExtractionRepository
import com.example.smsbackuprestore.data.extraction.MmsExtractionEngine
import com.example.smsbackuprestore.data.extraction.SmsExtractionEngine
import com.example.smsbackuprestore.data.extraction.TalkerAcrSyncEngine
import com.example.smsbackuprestore.data.model.SyncTrigger
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.data.sync.AimCalendarSyncEngine
import com.example.smsbackuprestore.data.sync.DeltaSyncCoordinator
import com.example.smsbackuprestore.data.sync.DeltaSyncRunOutcome
import kotlinx.coroutines.flow.emptyFlow
import java.io.File

/**
 * Standalone WorkManager delta sync worker.
 * Runs over Home Wi-Fi / Tailscale with zero Google Play Services / Drive sign-in coupling.
 */
class BackupWorker(
    private val appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val configStore = SyncConfigStore(appContext)
        val config = configStore.loadConfig()
        val historyStore = configStore.createSyncHistoryStore()

        val hasSmsPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val hasCallPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

        val contentResolver = appContext.contentResolver
        val extractionRepository = ExtractionRepository(
            SmsExtractionEngine(contentResolver),
            MmsExtractionEngine(contentResolver),
            CallLogExtractionEngine(contentResolver),
            ContactsExtractionEngine(contentResolver)
        )
        val talkerEngine = TalkerAcrSyncEngine(appContext)
        val coordinator = DeltaSyncCoordinator(
            watermarkStore = configStore.createWatermarkStore(),
            bundleBuilder = DeltaBundleBuilder(),
            syncEngine = AimCalendarSyncEngine(),
            historyStore = historyStore
        )

        val stagingDir = File(appContext.cacheDir, "aim_delta_staging")
        val outcome = coordinator.runDeltaSync(
            config = config,
            stagingDir = stagingDir,
            extractSms = { sinceMs -> if (hasSmsPerm) extractionRepository.extractSmsDelta(sinceMs) else emptyFlow() },
            extractMms = { sinceSec -> if (hasSmsPerm) extractionRepository.extractMmsDelta(sinceSec) else emptyFlow() },
            extractCalls = { sinceMs -> if (hasCallPerm) extractionRepository.extractCallLogsDelta(sinceMs) else emptyFlow() },
            openMmsPartStream = { uri ->
                try {
                    contentResolver.openInputStream(Uri.parse(uri))
                } catch (_: Exception) {
                    null
                }
            },
            planAudioBatch = { cfg, manifest -> talkerEngine.planAudioBatch(cfg, manifest) },
            maxBatchesPerRun = 5,
            trigger = SyncTrigger.SCHEDULED
        )

        return when (outcome) {
            is DeltaSyncRunOutcome.UpToDate -> {
                SyncNotificationHelper.cancelFailureNotification(appContext)
                Log.i(TAG, "Delta sync complete: already up to date.")
                Result.success()
            }
            is DeltaSyncRunOutcome.Synced -> {
                SyncNotificationHelper.cancelFailureNotification(appContext)
                Log.i(
                    TAG,
                    "Delta sync ACK verified: batches=${outcome.batchesSent}, bundle=${outcome.lastReceipt.bundleId}, remainingAudio=${outcome.remainingAudioFiles}"
                )
                Result.success()
            }
            is DeltaSyncRunOutcome.Failed -> {
                SyncNotificationHelper.notifyBackgroundFailure(
                    context = appContext,
                    deviceId = config.deviceId,
                    reason = outcome.reason,
                    retryable = outcome.retryable
                )
                Log.w(TAG, "Delta sync failed (retryable=${outcome.retryable}): ${outcome.reason}")
                if (outcome.retryable) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        private const val TAG = "AimDeltaBackupWorker"
    }
}

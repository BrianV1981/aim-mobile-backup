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
        val trigger = if (inputData.getString(WorkManagerHelper.KEY_SYNC_TRIGGER) == WorkManagerHelper.TRIGGER_INSTANT) {
            SyncTrigger.INSTANT
        } else {
            SyncTrigger.SCHEDULED
        }
        val isContentUriWatcher = inputData.getBoolean(
            WorkManagerHelper.KEY_IS_CONTENT_URI_WATCHER,
            trigger == SyncTrigger.INSTANT
        )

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
            historyStore = historyStore,
            oauthTokenStore = configStore.createOAuthTokenStore()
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
            trigger = trigger
        )

        fun rearmInstantWatcherIfEnabled() {
            if (isContentUriWatcher) {
                val latestConfig = configStore.loadConfig()
                if (latestConfig.instantSyncEnabled && latestConfig.isReadyForSync) {
                    WorkManagerHelper.scheduleInstantSyncWatcher(
                        context = appContext,
                        config = latestConfig,
                        replaceExisting = true
                    )
                }
            }
        }

        return when (outcome) {
            is DeltaSyncRunOutcome.UpToDate -> {
                SyncNotificationHelper.cancelFailureNotification(appContext)
                rearmInstantWatcherIfEnabled()
                Log.i(TAG, "Delta sync ($trigger) complete: already up to date.")
                Result.success()
            }
            is DeltaSyncRunOutcome.Synced -> {
                SyncNotificationHelper.cancelFailureNotification(appContext)
                rearmInstantWatcherIfEnabled()
                Log.i(
                    TAG,
                    "Delta sync ($trigger) ACK verified: batches=${outcome.batchesSent}, bundle=${outcome.lastReceipt.bundleId}, remainingAudio=${outcome.remainingAudioFiles}"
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
                Log.w(TAG, "Delta sync ($trigger) failed (retryable=${outcome.retryable}, attempt=$runAttemptCount): ${outcome.reason}")
                if (outcome.retryable && (trigger != SyncTrigger.INSTANT || runAttemptCount < 3)) {
                    Result.retry()
                } else {
                    rearmInstantWatcherIfEnabled()
                    Result.failure()
                }
            }
        }
    }

    companion object {
        private const val TAG = "AimDeltaBackupWorker"
    }
}

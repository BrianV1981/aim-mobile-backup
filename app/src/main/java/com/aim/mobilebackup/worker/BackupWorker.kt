package com.aim.mobilebackup.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.extraction.CallLogExtractionEngine
import com.aim.mobilebackup.data.extraction.ExtractionRepository
import com.aim.mobilebackup.data.extraction.MmsExtractionEngine
import com.aim.mobilebackup.data.extraction.SmsExtractionEngine
import com.aim.mobilebackup.data.extraction.TalkerAcrSyncEngine
import com.aim.mobilebackup.data.model.SyncTrigger
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.data.sync.AimCalendarSyncEngine
import com.aim.mobilebackup.data.sync.DeltaSyncCoordinator
import com.aim.mobilebackup.data.sync.DeltaSyncRunOutcome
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

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val cfg = SyncConfigStore(appContext).loadConfig()
        return SyncNotificationHelper.createCatchUpForegroundInfo(
            context = appContext,
            deviceId = cfg.deviceId,
            detail = "Syncing incremental delta bundles..."
        )
    }

    private suspend fun tryPromoteToDataSyncForeground(deviceId: String, detail: String) {
        if (!SyncNotificationHelper.hasNotificationPermission(appContext)) return
        try {
            setForeground(
                SyncNotificationHelper.createCatchUpForegroundInfo(
                    context = appContext,
                    deviceId = deviceId,
                    detail = detail
                )
            )
        } catch (t: Throwable) {
            // Android 12-15 background ForegroundServiceStartNotAllowedException guard:
            // degrade gracefully to standard background execution without aborting sync.
            DiagnosticLog.record(
                "BackupWorker",
                "Skipped foreground promotion (${t::class.java.simpleName}) — continuing in background"
            )
        }
    }

    override suspend fun doWork(): Result {
        val configStore = SyncConfigStore(appContext)
        val config = configStore.loadConfig()
        val historyStore = configStore.createSyncHistoryStore()
        val rawTrigger = inputData.getString(WorkManagerHelper.KEY_SYNC_TRIGGER)
        val trigger = if (rawTrigger == WorkManagerHelper.TRIGGER_INSTANT) {
            SyncTrigger.INSTANT
        } else {
            SyncTrigger.SCHEDULED
        }
        val chainDepth = inputData.getInt(WorkManagerHelper.KEY_CHAIN_DEPTH, 0).coerceAtLeast(0)
        val isContentUriWatcher = inputData.getBoolean(
            WorkManagerHelper.KEY_IS_CONTENT_URI_WATCHER,
            trigger == SyncTrigger.INSTANT && chainDepth == 0
        )

        if (chainDepth > 0) {
            tryPromoteToDataSyncForeground(
                deviceId = config.deviceId,
                detail = "Catch-up drain slice #${chainDepth + 1} in progress..."
            )
        }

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
            CallLogExtractionEngine(contentResolver)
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
            maxBatchesPerRun = ContinuationDrainPolicy.BACKGROUND_MAX_BATCHES_PER_SLICE,
            maxSliceDurationMs = ContinuationDrainPolicy.BACKGROUND_MAX_SLICE_DURATION_MS,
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
                val latestConfig = configStore.loadConfig()
                val shouldChain = ContinuationDrainPolicy.shouldEnqueueContinuation(
                    outcome = outcome,
                    chainDepth = chainDepth
                )
                if (shouldChain && latestConfig.isReadyForSync) {
                    val nextDepth = ContinuationDrainPolicy.nextChainDepth(chainDepth)
                    val triggerWire = if (trigger == SyncTrigger.INSTANT) {
                        WorkManagerHelper.TRIGGER_INSTANT
                    } else {
                        WorkManagerHelper.TRIGGER_SCHEDULED
                    }
                    DiagnosticLog.record(
                        "ContinuationDrain",
                        "Chaining slice #$nextDepth (mmsMore=${outcome.hasMoreMms}, remainingAudio=${outcome.remainingAudioFiles})"
                    )
                    WorkManagerHelper.enqueueContinuationDrainSync(
                        context = appContext,
                        config = latestConfig,
                        nextChainDepth = nextDepth,
                        trigger = triggerWire
                    )
                }
                Log.i(
                    TAG,
                    "Delta sync ($trigger, depth=$chainDepth) ACK verified: batches=${outcome.batchesSent}, bundle=${outcome.lastReceipt.bundleId}, remainingAudio=${outcome.remainingAudioFiles}, hasMoreMms=${outcome.hasMoreMms}, chained=$shouldChain"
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

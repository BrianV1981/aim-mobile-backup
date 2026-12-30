package com.aim.mobilebackup.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.extraction.CallLogExtractionEngine
import com.aim.mobilebackup.data.extraction.ExtractionRepository
import com.aim.mobilebackup.data.extraction.MmsExtractionEngine
import com.aim.mobilebackup.data.extraction.SmsExtractionEngine
import com.aim.mobilebackup.data.extraction.TalkerAcrSyncEngine
import com.aim.mobilebackup.data.extraction.TalkerStorageMode
import com.aim.mobilebackup.data.extraction.TalkerStorageStatus
import com.aim.mobilebackup.data.model.DeltaCounts
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncTrigger
import com.aim.mobilebackup.data.model.SyncWatermarks
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.data.sync.AimCalendarSyncEngine
import com.aim.mobilebackup.data.sync.DeltaSyncCoordinator
import com.aim.mobilebackup.data.sync.DeltaSyncRunOutcome
import com.aim.mobilebackup.data.sync.HealthCheckResult
import com.aim.mobilebackup.data.sync.SyncDestinationFactory
import com.aim.mobilebackup.worker.ContinuationDrainPolicy
import com.aim.mobilebackup.worker.SyncNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

sealed class ReceiverHealthUiState {
    object Unchecked : ReceiverHealthUiState()
    object Checking : ReceiverHealthUiState()
    data class Online(
        val service: String,
        val version: String,
        val latencyMs: Long,
        val endpointLabel: String = ""
    ) : ReceiverHealthUiState()
    data class Offline(val reason: String) : ReceiverHealthUiState()
}

sealed class DeltaSyncUiState {
    object Idle : DeltaSyncUiState()
    data class Running(
        val stage: String,
        val detail: String,
        val batchesCompleted: Int = 0
    ) : DeltaSyncUiState()
    object UpToDate : DeltaSyncUiState()
    data class Success(
        val batchesSent: Int,
        val bundleId: String,
        val sha256Short: String,
        val bytesSent: Long,
        val counts: DeltaCounts,
        val remainingAudioFiles: Int,
        val hasMoreMms: Boolean = false,
        val cancelledByOperator: Boolean = false
    ) : DeltaSyncUiState()
    data class Error(val message: String) : DeltaSyncUiState()
}

data class DeltaDashboardUiState(
    val config: DeltaSyncConfig = DeltaSyncConfig(),
    val watermarks: SyncWatermarks = SyncWatermarks(),
    val syncedAudioCount: Int = 0,
    val pendingAudioCount: Int = 0,
    val historyCount: Int = 0,
    val talkerStorageStatus: TalkerStorageStatus = TalkerStorageStatus(
        mode = TalkerStorageMode.NOT_GRANTED,
        resolvedPathLabel = "Checking storage access...",
        isAccessible = false
    ),
    val healthState: ReceiverHealthUiState = ReceiverHealthUiState.Unchecked,
    val syncState: DeltaSyncUiState = DeltaSyncUiState.Idle
)

class BackupViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = getApplication<Application>()
    private val configStore = SyncConfigStore(appContext)
    private val watermarkStore = configStore.createWatermarkStore()
    private val historyStore = configStore.createSyncHistoryStore()
    private val oauthTokenStore = configStore.createOAuthTokenStore()
    private val syncEngine = AimCalendarSyncEngine()
    private val talkerEngine = TalkerAcrSyncEngine(appContext)
    private val contentResolver = appContext.contentResolver
    private val extractionRepository = ExtractionRepository(
        SmsExtractionEngine(contentResolver),
        MmsExtractionEngine(contentResolver),
        CallLogExtractionEngine(contentResolver)
    )
    private val coordinator = DeltaSyncCoordinator(
        watermarkStore = watermarkStore,
        bundleBuilder = DeltaBundleBuilder(),
        syncEngine = syncEngine,
        historyStore = historyStore,
        oauthTokenStore = oauthTokenStore
    )

    private val _uiState = MutableStateFlow(DeltaDashboardUiState())
    val uiState: StateFlow<DeltaDashboardUiState> = _uiState.asStateFlow()

    private var activeSyncJob: Job? = null
    @Volatile
    private var cancelRequested: Boolean = false

    init {
        refreshTelemetry()
    }

    fun refreshTelemetry() {
        viewModelScope.launch(Dispatchers.IO) {
            val config = configStore.loadConfig()
            val watermarks = watermarkStore.readWatermarks()
            val syncedAudioManifest = watermarkStore.readSyncedAudioManifest()
            val storageStatus = talkerEngine.inspectStorageStatus(
                config.talkerSafTreeUri,
                config.enabledAudioSources
            )
            val pendingAudio = if (config.includeTalkerAudio && storageStatus.isAccessible) {
                try {
                    val (plan, _) = talkerEngine.planAudioBatch(config, syncedAudioManifest)
                    plan.totalPendingCount
                } catch (_: Exception) {
                    0
                }
            } else {
                0
            }

            val historyCount = historyStore.readEntries().size

            _uiState.update { current ->
                current.copy(
                    config = config,
                    watermarks = watermarks,
                    syncedAudioCount = syncedAudioManifest.entries.size,
                    pendingAudioCount = pendingAudio,
                    historyCount = historyCount,
                    talkerStorageStatus = storageStatus
                )
            }
        }
    }

    fun testReceiverHealth() {
        val config = configStore.loadConfig()
        if (config.activeEndpointDisplay().isBlank()) {
            _uiState.update {
                it.copy(healthState = ReceiverHealthUiState.Offline("Configure Destination endpoint in Settings first"))
            }
            return
        }

        _uiState.update { it.copy(healthState = ReceiverHealthUiState.Checking) }
        viewModelScope.launch(Dispatchers.IO) {
            val nextHealth = try {
                val destination = SyncDestinationFactory.create(config, oauthTokenStore = oauthTokenStore)
                val result = destination.testHealth()
                when (result) {
                    is HealthCheckResult.Online -> ReceiverHealthUiState.Online(
                        service = result.response.service.ifBlank { destination.name },
                        version = result.response.version.ifBlank { "1.0" },
                        latencyMs = result.latencyMs,
                        endpointLabel = result.endpointLabel
                    )
                    is HealthCheckResult.Offline -> ReceiverHealthUiState.Offline(result.reason)
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                com.aim.mobilebackup.data.state.DiagnosticLog.recordError("ViewModel", "Health check threw", t)
                ReceiverHealthUiState.Offline("${t::class.java.simpleName}: ${t.message ?: "Unexpected failure"}")
            }
            _uiState.update { it.copy(healthState = nextHealth) }
        }
    }

    fun cancelSync() {
        if (_uiState.value.syncState !is DeltaSyncUiState.Running) return
        cancelRequested = true
        activeSyncJob?.cancel()
    }

    fun syncDeltaNow() {
        if (_uiState.value.syncState is DeltaSyncUiState.Running) return

        val config = configStore.loadConfig()
        val errors = config.validationErrors()
        if (errors.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    config = config,
                    syncState = DeltaSyncUiState.Error(errors.joinToString("\n"))
                )
            }
            return
        }

        val hasSmsPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val hasCallPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

        cancelRequested = false
        _uiState.update {
            it.copy(
                config = config,
                syncState = DeltaSyncUiState.Running(
                    stage = "Starting Delta Sync",
                    detail = "Device: ${config.deviceId}",
                    batchesCompleted = 0
                )
            )
        }

        activeSyncJob = viewModelScope.launch(Dispatchers.IO) {
            val stagingDir = File(appContext.cacheDir, "aim_delta_staging")
            var totalBatchesSent = 0
            var totalBytesSent = 0L
            var aggSms = 0
            var aggMms = 0
            var aggMedia = 0
            var aggCalls = 0
            var aggAudio = 0
            var lastBundleId = ""
            var lastSha256Short = ""
            var latestRemainingAudio = 0
            var latestHasMoreMms = false
            var failureReason: String? = null

            for (sliceDepth in 0 until ContinuationDrainPolicy.DEFAULT_MAX_CHAIN_DEPTH) {
                if (cancelRequested) break

                val sliceOutcome = try {
                    coordinator.runDeltaSync(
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
                        maxBatchesPerRun = ContinuationDrainPolicy.MANUAL_MAX_BATCHES_PER_SLICE,
                        trigger = SyncTrigger.MANUAL,
                        onStageUpdate = { stage, detail ->
                            val prefix = if (totalBatchesSent > 0) "[Batch #${totalBatchesSent + 1}+] " else ""
                            _uiState.update { state ->
                                state.copy(
                                    syncState = DeltaSyncUiState.Running(
                                        stage = "$prefix$stage",
                                        detail = detail,
                                        batchesCompleted = totalBatchesSent
                                    )
                                )
                            }
                        }
                    )
                } catch (_: CancellationException) {
                    cancelRequested = true
                    break
                } catch (e: Exception) {
                    DeltaSyncRunOutcome.Failed(
                        reason = e.localizedMessage ?: "Unexpected sync failure",
                        retryable = true
                    )
                }

                when (sliceOutcome) {
                    is DeltaSyncRunOutcome.UpToDate -> {
                        latestHasMoreMms = false
                        latestRemainingAudio = 0
                        break
                    }
                    is DeltaSyncRunOutcome.Synced -> {
                        totalBatchesSent += sliceOutcome.batchesSent
                        totalBytesSent += sliceOutcome.totalBytesSent
                        aggSms += sliceOutcome.totalCounts.sms
                        aggMms += sliceOutcome.totalCounts.mms
                        aggMedia += sliceOutcome.totalCounts.media
                        aggCalls += sliceOutcome.totalCounts.calls
                        aggAudio += sliceOutcome.totalCounts.audio
                        lastBundleId = sliceOutcome.lastReceipt.bundleId
                        lastSha256Short = sliceOutcome.lastReceipt.sha256.take(12)
                        latestRemainingAudio = sliceOutcome.remainingAudioFiles
                        latestHasMoreMms = sliceOutcome.hasMoreMms

                        if (!cancelRequested &&
                            ContinuationDrainPolicy.shouldEnqueueContinuation(sliceOutcome, sliceDepth)
                        ) {
                            val progressSummary = ContinuationDrainPolicy.formatDrainProgressSummary(
                                totalBatchesSent = totalBatchesSent,
                                remainingAudioFiles = latestRemainingAudio,
                                hasMoreMms = latestHasMoreMms
                            )
                            _uiState.update { state ->
                                state.copy(
                                    syncState = DeltaSyncUiState.Running(
                                        stage = "Draining Multi-Batch Catch-Up",
                                        detail = progressSummary,
                                        batchesCompleted = totalBatchesSent
                                    )
                                )
                            }
                        } else {
                            break
                        }
                    }
                    is DeltaSyncRunOutcome.Failed -> {
                        failureReason = sliceOutcome.reason
                        break
                    }
                }
            }

            val nextSyncState = when {
                failureReason != null -> DeltaSyncUiState.Error(failureReason)
                totalBatchesSent > 0 -> {
                    SyncNotificationHelper.cancelFailureNotification(appContext)
                    DeltaSyncUiState.Success(
                        batchesSent = totalBatchesSent,
                        bundleId = lastBundleId,
                        sha256Short = lastSha256Short,
                        bytesSent = totalBytesSent,
                        counts = DeltaCounts(
                            sms = aggSms,
                            mms = aggMms,
                            media = aggMedia,
                            calls = aggCalls,
                            audio = aggAudio
                        ),
                        remainingAudioFiles = latestRemainingAudio,
                        hasMoreMms = latestHasMoreMms,
                        cancelledByOperator = cancelRequested
                    )
                }
                cancelRequested -> DeltaSyncUiState.Idle
                else -> {
                    SyncNotificationHelper.cancelFailureNotification(appContext)
                    DeltaSyncUiState.UpToDate
                }
            }

            _uiState.update { it.copy(syncState = nextSyncState) }
            refreshTelemetry()
        }
    }
}

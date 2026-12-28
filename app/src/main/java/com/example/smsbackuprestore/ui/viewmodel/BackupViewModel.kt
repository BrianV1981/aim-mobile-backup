package com.example.smsbackuprestore.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.extraction.CallLogExtractionEngine
import com.example.smsbackuprestore.data.extraction.ContactsExtractionEngine
import com.example.smsbackuprestore.data.extraction.ExtractionRepository
import com.example.smsbackuprestore.data.extraction.MmsExtractionEngine
import com.example.smsbackuprestore.data.extraction.SmsExtractionEngine
import com.example.smsbackuprestore.data.extraction.TalkerAcrSyncEngine
import com.example.smsbackuprestore.data.extraction.TalkerStorageMode
import com.example.smsbackuprestore.data.extraction.TalkerStorageStatus
import com.example.smsbackuprestore.data.model.DeltaCounts
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.SyncTrigger
import com.example.smsbackuprestore.data.model.SyncWatermarks
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.data.sync.AimCalendarSyncEngine
import com.example.smsbackuprestore.data.sync.DeltaSyncCoordinator
import com.example.smsbackuprestore.data.sync.DeltaSyncRunOutcome
import com.example.smsbackuprestore.data.sync.HealthCheckResult
import com.example.smsbackuprestore.data.sync.SyncDestinationFactory
import com.example.smsbackuprestore.worker.SyncNotificationHelper
import kotlinx.coroutines.Dispatchers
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
    data class Running(val stage: String, val detail: String) : DeltaSyncUiState()
    object UpToDate : DeltaSyncUiState()
    data class Success(
        val batchesSent: Int,
        val bundleId: String,
        val sha256Short: String,
        val bytesSent: Long,
        val counts: DeltaCounts,
        val remainingAudioFiles: Int,
        val hasMoreMms: Boolean = false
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
        CallLogExtractionEngine(contentResolver),
        ContactsExtractionEngine(contentResolver)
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
                com.example.smsbackuprestore.data.state.DiagnosticLog.recordError("ViewModel", "Health check threw", t)
                ReceiverHealthUiState.Offline("${t::class.java.simpleName}: ${t.message ?: "Unexpected failure"}")
            }
            _uiState.update { it.copy(healthState = nextHealth) }
        }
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

        _uiState.update {
            it.copy(
                config = config,
                syncState = DeltaSyncUiState.Running("Starting Delta Sync", "Device: ${config.deviceId}")
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            val stagingDir = File(appContext.cacheDir, "aim_delta_staging")
            val outcome = try {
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
                    maxBatchesPerRun = 5,
                    trigger = SyncTrigger.MANUAL,
                    onStageUpdate = { stage, detail ->
                        _uiState.update { state ->
                            state.copy(syncState = DeltaSyncUiState.Running(stage, detail))
                        }
                    }
                )
            } catch (e: Exception) {
                DeltaSyncRunOutcome.Failed(
                    reason = e.localizedMessage ?: "Unexpected sync failure",
                    retryable = true
                )
            }

            val nextSyncState = when (outcome) {
                is DeltaSyncRunOutcome.UpToDate -> {
                    SyncNotificationHelper.cancelFailureNotification(appContext)
                    DeltaSyncUiState.UpToDate
                }
                is DeltaSyncRunOutcome.Synced -> {
                    SyncNotificationHelper.cancelFailureNotification(appContext)
                    DeltaSyncUiState.Success(
                        batchesSent = outcome.batchesSent,
                        bundleId = outcome.lastReceipt.bundleId,
                        sha256Short = outcome.lastReceipt.sha256.take(12),
                        bytesSent = outcome.totalBytesSent,
                        counts = outcome.totalCounts,
                        remainingAudioFiles = outcome.remainingAudioFiles,
                        hasMoreMms = outcome.hasMoreMms
                    )
                }
                is DeltaSyncRunOutcome.Failed -> DeltaSyncUiState.Error(outcome.reason)
            }

            _uiState.update { it.copy(syncState = nextSyncState) }
            refreshTelemetry()
        }
    }
}

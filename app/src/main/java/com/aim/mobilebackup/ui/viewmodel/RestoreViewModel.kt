package com.aim.mobilebackup.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aim.mobilebackup.data.model.DeviceIdValidator
import com.aim.mobilebackup.data.restore.AndroidHandsetRestoreTarget
import com.aim.mobilebackup.data.restore.ArchiveVerificationCoordinator
import com.aim.mobilebackup.data.restore.ArchiveVerificationReport
import com.aim.mobilebackup.data.restore.BundleInspection
import com.aim.mobilebackup.data.restore.DeltaBundleReader
import com.aim.mobilebackup.data.restore.RemoteRestoreCoordinator
import com.aim.mobilebackup.data.restore.RestoreEngine
import com.aim.mobilebackup.data.restore.RestoreOptions
import com.aim.mobilebackup.data.restore.RestoreProgress
import com.aim.mobilebackup.data.restore.RestoreSummary
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.data.sync.RemoteBundleDescriptor
import com.aim.mobilebackup.data.sync.RemoteBundleListResult
import com.aim.mobilebackup.data.sync.SyncDestinationFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

enum class RestoreSourceMode {
    REMOTE_SERVER,
    LOCAL_FILE
}

enum class RemoteRestoreScope {
    ALL_BUNDLES,
    LATEST_ONLY,
    CUSTOM_SELECTION
}

sealed class RemoteCatalogState {
    object Idle : RemoteCatalogState()
    object Fetching : RemoteCatalogState()
    data class Loaded(
        val deviceId: String,
        val endpointLabel: String,
        val bundles: List<RemoteBundleDescriptor>
    ) : RemoteCatalogState()
    data class Error(val reason: String) : RemoteCatalogState()
}

sealed class RestoreRunState {
    object Idle : RestoreRunState()
    object LoadingBundle : RestoreRunState()
    data class Verifying(val progress: RestoreProgress) : RestoreRunState()
    data class Verified(val report: ArchiveVerificationReport) : RestoreRunState()
    data class Restoring(val progress: RestoreProgress) : RestoreRunState()
    data class Completed(val summary: RestoreSummary) : RestoreRunState()
    data class Error(val message: String) : RestoreRunState()
}

data class RestoreUiState(
    val sourceMode: RestoreSourceMode = RestoreSourceMode.REMOTE_SERVER,
    val destinationDisplay: String = "",
    val isDestinationConfigured: Boolean = false,
    val sourceDeviceId: String = "",
    val remoteCatalog: RemoteCatalogState = RemoteCatalogState.Idle,
    val remoteScope: RemoteRestoreScope = RemoteRestoreScope.ALL_BUNDLES,
    val selectedRemoteFileNames: Set<String> = emptySet(),
    val stagedFileName: String? = null,
    val inspection: BundleInspection? = null,
    val passphrase: String = "",
    val hasSavedPassphrase: Boolean = false,
    val options: RestoreOptions = RestoreOptions(),
    val runState: RestoreRunState = RestoreRunState.Idle
) {
    fun resolvedRemoteBundles(): List<RemoteBundleDescriptor> {
        val loaded = (remoteCatalog as? RemoteCatalogState.Loaded)?.bundles ?: return emptyList()
        return when (remoteScope) {
            RemoteRestoreScope.ALL_BUNDLES -> loaded
            RemoteRestoreScope.LATEST_ONLY -> listOfNotNull(loaded.lastOrNull())
            RemoteRestoreScope.CUSTOM_SELECTION -> loaded.filter { it.fileName in selectedRemoteFileNames }
        }
    }

    val remoteRequiresPassphrase: Boolean
        get() = resolvedRemoteBundles().any { it.isEncrypted }
}

class RestoreViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = getApplication<Application>()
    private val configStore = SyncConfigStore(appContext)
    private val oauthTokenStore = configStore.createOAuthTokenStore()
    private val reader = DeltaBundleReader()
    private val engine = RestoreEngine(reader)
    private val remoteCoordinator = RemoteRestoreCoordinator(engine)
    private val verificationCoordinator = ArchiveVerificationCoordinator(reader)
    private val stagingDir = File(appContext.cacheDir, "aim_restore_staging")
    private val decryptWorkDir = File(appContext.cacheDir, "aim_restore_work")

    private var stagedFile: File? = null
    @Volatile
    private var verifyCancelRequested: Boolean = false

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<RestoreUiState> = _uiState.asStateFlow()

    init {
        if (_uiState.value.isDestinationConfigured && _uiState.value.sourceDeviceId.isNotBlank()) {
            fetchRemoteBundles()
        }
    }

    private fun buildInitialState(): RestoreUiState {
        val cfg = configStore.loadConfig()
        val endpoint = cfg.activeEndpointDisplay()
        return RestoreUiState(
            sourceMode = RestoreSourceMode.REMOTE_SERVER,
            destinationDisplay = endpoint.ifBlank { "Configure Receiver / Cloud in Settings first" },
            isDestinationConfigured = endpoint.isNotBlank(),
            sourceDeviceId = cfg.deviceId.ifBlank { "dev-phone" },
            passphrase = cfg.encryptionPassphrase,
            hasSavedPassphrase = cfg.encryptionPassphrase.isNotBlank()
        )
    }

    fun refreshDestinationConfig() {
        val cfg = configStore.loadConfig()
        val endpoint = cfg.activeEndpointDisplay()
        _uiState.update { current ->
            current.copy(
                destinationDisplay = endpoint.ifBlank { "Configure Receiver / Cloud in Settings first" },
                isDestinationConfigured = endpoint.isNotBlank(),
                sourceDeviceId = current.sourceDeviceId.ifBlank { cfg.deviceId.ifBlank { "dev-phone" } },
                hasSavedPassphrase = cfg.encryptionPassphrase.isNotBlank()
            )
        }
    }

    fun setSourceMode(mode: RestoreSourceMode) {
        if (_uiState.value.runState is RestoreRunState.Restoring ||
            _uiState.value.runState is RestoreRunState.Verifying
        ) return
        _uiState.update { it.copy(sourceMode = mode, runState = RestoreRunState.Idle) }
    }

    fun updateSourceDeviceId(deviceId: String) {
        _uiState.update { it.copy(sourceDeviceId = deviceId) }
    }

    fun setRemoteScope(scope: RemoteRestoreScope) {
        _uiState.update { current ->
            val loaded = (current.remoteCatalog as? RemoteCatalogState.Loaded)?.bundles.orEmpty()
            val defaultSelection = if (scope == RemoteRestoreScope.CUSTOM_SELECTION && current.selectedRemoteFileNames.isEmpty()) {
                listOfNotNull(loaded.lastOrNull()?.fileName).toSet()
            } else {
                current.selectedRemoteFileNames
            }
            current.copy(remoteScope = scope, selectedRemoteFileNames = defaultSelection)
        }
    }

    fun toggleRemoteBundleSelection(fileName: String) {
        _uiState.update { current ->
            val next = current.selectedRemoteFileNames.toMutableSet()
            if (!next.add(fileName)) {
                next.remove(fileName)
            }
            current.copy(
                remoteScope = RemoteRestoreScope.CUSTOM_SELECTION,
                selectedRemoteFileNames = next
            )
        }
    }

    fun fetchRemoteBundles() {
        val state = _uiState.value
        if (state.runState is RestoreRunState.Restoring ||
            state.runState is RestoreRunState.Verifying
        ) return
        val cfg = configStore.loadConfig()
        val safeDevice = DeviceIdValidator.sanitizeOrNull(state.sourceDeviceId)
        if (safeDevice == null) {
            _uiState.update {
                it.copy(
                    remoteCatalog = RemoteCatalogState.Error(
                        "Enter a valid Source Device ID slug (e.g. dev-phone or prod-primary)"
                    )
                )
            }
            return
        }
        if (cfg.activeEndpointDisplay().isBlank()) {
            _uiState.update {
                it.copy(
                    remoteCatalog = RemoteCatalogState.Error(
                        "Configure your Server URL or Cloud Destination in Settings -> Receiver first"
                    )
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                sourceDeviceId = safeDevice,
                remoteCatalog = RemoteCatalogState.Fetching,
                runState = RestoreRunState.Idle
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val destination = SyncDestinationFactory.create(cfg, oauthTokenStore = oauthTokenStore)
                when (val res = destination.listRemoteBundles(safeDevice)) {
                    is RemoteBundleListResult.Success -> {
                        val latestSet = listOfNotNull(res.bundles.lastOrNull()?.fileName).toSet()
                        _uiState.update { current ->
                            current.copy(
                                remoteCatalog = RemoteCatalogState.Loaded(
                                    deviceId = res.deviceId,
                                    endpointLabel = res.endpointLabel.ifBlank { destination.name },
                                    bundles = res.bundles
                                ),
                                selectedRemoteFileNames = latestSet
                            )
                        }
                    }
                    is RemoteBundleListResult.Failure -> {
                        _uiState.update {
                            it.copy(remoteCatalog = RemoteCatalogState.Error(res.reason))
                        }
                    }
                }
            } catch (e: Exception) {
                DiagnosticLog.recordError("RestoreViewModel", "Remote bundle list failed", e)
                _uiState.update {
                    it.copy(
                        remoteCatalog = RemoteCatalogState.Error(
                            e.localizedMessage ?: "Unable to query remote bundles"
                        )
                    )
                }
            }
        }
    }

    fun cancelVerification() {
        if (_uiState.value.runState is RestoreRunState.Verifying) {
            verifyCancelRequested = true
        }
    }

    fun runQuickCatalogAudit() {
        val state = _uiState.value
        if (state.runState is RestoreRunState.Restoring || state.runState is RestoreRunState.Verifying) return
        val loaded = state.remoteCatalog as? RemoteCatalogState.Loaded
        if (loaded == null) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Fetch the remote bundle catalog first"))
            }
            return
        }
        val bundles = state.resolvedRemoteBundles()
        if (bundles.isEmpty()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("No remote bundles selected to audit"))
            }
            return
        }

        val report = verificationCoordinator.auditCatalog(
            sourceDeviceId = loaded.deviceId,
            endpointLabel = loaded.endpointLabel,
            bundles = bundles,
            hasPassphraseConfigured = state.passphrase.isNotBlank()
        )
        DiagnosticLog.record(
            "ArchiveVerify",
            "Quick catalog audit (${loaded.deviceId}): healthy=${report.isHealthy} bundles=${report.passedBundles}/${report.totalBundles}"
        )
        _uiState.update { it.copy(runState = RestoreRunState.Verified(report)) }
    }

    fun startDeepArchiveScrub() {
        val state = _uiState.value
        if (state.runState is RestoreRunState.Restoring || state.runState is RestoreRunState.Verifying) return
        val loaded = state.remoteCatalog as? RemoteCatalogState.Loaded ?: return
        val bundles = state.resolvedRemoteBundles()
        if (bundles.isEmpty()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("No remote bundles selected to scrub"))
            }
            return
        }
        if (state.remoteRequiresPassphrase && state.passphrase.isBlank()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Enter your AIMENC1 passphrase above before running Deep Scrub"))
            }
            return
        }

        val cfg = configStore.loadConfig()
        val safeDevice = DeviceIdValidator.sanitizeOrNull(state.sourceDeviceId) ?: return
        verifyCancelRequested = false
        _uiState.update {
            it.copy(
                runState = RestoreRunState.Verifying(
                    RestoreProgress(
                        stage = "Starting Deep Cryptographic Scrub",
                        detail = "Verifying ${bundles.size} bundle(s) · 0 handset writes",
                        processed = 0,
                        total = bundles.size
                    )
                )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                cleanupWorkDirOnly()
                val destination = SyncDestinationFactory.create(cfg, oauthTokenStore = oauthTokenStore)
                val report = verificationCoordinator.deepScrubRemoteArchive(
                    destination = destination,
                    sourceDeviceId = safeDevice,
                    endpointLabel = loaded.endpointLabel,
                    bundles = bundles,
                    passphrase = state.passphrase.takeIf { it.isNotBlank() },
                    tempWorkDir = decryptWorkDir,
                    isCancelled = { verifyCancelRequested },
                    onProgress = { progress ->
                        _uiState.update { cur -> cur.copy(runState = RestoreRunState.Verifying(progress)) }
                    }
                )
                DiagnosticLog.record(
                    "ArchiveVerify",
                    "Deep scrub ($safeDevice): healthy=${report.isHealthy} passed=${report.passedBundles}/${report.totalBundles} bytes=${report.bytesScrubbed}"
                )
                _uiState.update { it.copy(runState = RestoreRunState.Verified(report)) }
            } catch (e: Exception) {
                DiagnosticLog.recordError("ArchiveVerify", "Deep archive scrub failed", e)
                _uiState.update {
                    it.copy(
                        runState = RestoreRunState.Error(
                            e.localizedMessage ?: "Archive verification failed unexpectedly"
                        )
                    )
                }
            } finally {
                cleanupWorkDirOnly()
            }
        }
    }

    fun verifyLocalStagedBundle() {
        val file = stagedFile ?: return
        val state = _uiState.value
        if (state.runState is RestoreRunState.Restoring || state.runState is RestoreRunState.Verifying) return
        if (state.inspection?.requiresPassphrase == true && state.passphrase.isBlank()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Unlock this encrypted bundle with its passphrase first"))
            }
            return
        }

        _uiState.update {
            it.copy(
                runState = RestoreRunState.Verifying(
                    RestoreProgress("Scrubbing Local Bundle", file.name, processed = 0, total = 1)
                )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                cleanupWorkDirOnly()
                val report = verificationCoordinator.scrubLocalBundle(
                    sourceFile = file,
                    passphrase = state.passphrase.takeIf { it.isNotBlank() },
                    tempWorkDir = decryptWorkDir
                )
                _uiState.update { it.copy(runState = RestoreRunState.Verified(report)) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        runState = RestoreRunState.Error(
                            e.localizedMessage ?: "Local bundle verification failed"
                        )
                    )
                }
            } finally {
                cleanupWorkDirOnly()
            }
        }
    }

    fun startRemoteRestore() {
        val state = _uiState.value
        if (state.runState is RestoreRunState.Restoring ||
            state.runState is RestoreRunState.Verifying
        ) return
        val bundles = state.resolvedRemoteBundles()
        if (bundles.isEmpty()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("No remote bundles found or selected to restore"))
            }
            return
        }
        if (state.remoteRequiresPassphrase && state.passphrase.isBlank()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Enter your AIMENC1 passphrase to decrypt remote bundles"))
            }
            return
        }
        if (!state.options.anySelected) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Select at least one stream to restore"))
            }
            return
        }

        val cfg = configStore.loadConfig()
        val safeDevice = DeviceIdValidator.sanitizeOrNull(state.sourceDeviceId) ?: return

        _uiState.update {
            it.copy(
                runState = RestoreRunState.Restoring(
                    RestoreProgress(
                        stage = "Connecting to ${cfg.destinationType.name}",
                        detail = "Preparing ${bundles.size} bundle(s) from $safeDevice",
                        processed = 0,
                        total = bundles.size
                    )
                )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                cleanupWorkDirOnly()
                val destination = SyncDestinationFactory.create(cfg, oauthTokenStore = oauthTokenStore)
                val summary = remoteCoordinator.restoreRemoteBundles(
                    destination = destination,
                    sourceDeviceId = safeDevice,
                    bundles = bundles,
                    passphrase = state.passphrase.takeIf { it.isNotBlank() },
                    options = state.options,
                    targetFactory = { bundleId ->
                        AndroidHandsetRestoreTarget(context = appContext, bundleId = bundleId)
                    },
                    tempWorkDir = decryptWorkDir,
                    onProgress = { progress ->
                        _uiState.update { it.copy(runState = RestoreRunState.Restoring(progress)) }
                    }
                )
                _uiState.update { it.copy(runState = RestoreRunState.Completed(summary)) }
            } catch (e: Exception) {
                DiagnosticLog.recordError("RestoreViewModel", "Remote restore failed", e)
                _uiState.update {
                    it.copy(
                        runState = RestoreRunState.Error(
                            e.localizedMessage ?: "Remote restore failed unexpectedly"
                        )
                    )
                }
            } finally {
                cleanupWorkDirOnly()
            }
        }
    }

    fun updatePassphrase(value: String) {
        _uiState.update { it.copy(passphrase = value) }
    }

    fun applySavedPassphraseAndInspect() {
        val saved = configStore.loadConfig().encryptionPassphrase
        if (saved.isBlank()) return
        _uiState.update { it.copy(passphrase = saved) }
        if (_uiState.value.sourceMode == RestoreSourceMode.LOCAL_FILE) {
            inspectStagedBundle(saved)
        }
    }

    fun updateOptions(transform: (RestoreOptions) -> RestoreOptions) {
        _uiState.update { it.copy(options = transform(it.options)) }
    }

    fun selectBundleUri(uri: Uri) {
        if (_uiState.value.runState is RestoreRunState.Restoring) return
        _uiState.update {
            it.copy(
                sourceMode = RestoreSourceMode.LOCAL_FILE,
                runState = RestoreRunState.LoadingBundle,
                inspection = null
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                cleanupStaging()
                if (!stagingDir.exists()) stagingDir.mkdirs()

                val displayName = resolveDisplayName(uri) ?: "selected_bundle.zip"
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val targetFile = File(stagingDir, safeName)

                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Unable to open selected file stream")
                input.use { stream ->
                    FileOutputStream(targetFile).use { fos ->
                        stream.copyTo(fos, IO_BUFFER_SIZE)
                    }
                }
                stagedFile = targetFile

                val inspection = reader.inspect(
                    sourceFile = targetFile,
                    passphrase = null,
                    tempWorkDir = decryptWorkDir
                )

                _uiState.update { current ->
                    current.copy(
                        stagedFileName = displayName,
                        inspection = inspection,
                        options = defaultOptionsForInspection(inspection),
                        runState = RestoreRunState.Idle
                    )
                }
            } catch (e: Exception) {
                DiagnosticLog.recordError("RestoreViewModel", "Bundle load/inspect failed", e)
                _uiState.update {
                    it.copy(
                        inspection = null,
                        runState = RestoreRunState.Error(
                            e.localizedMessage ?: "Unable to read selected backup bundle"
                        )
                    )
                }
            }
        }
    }

    fun inspectStagedBundle(overridePassphrase: String? = null) {
        val file = stagedFile ?: return
        val pass = (overridePassphrase ?: _uiState.value.passphrase).trim()
        if (pass.isBlank()) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Enter the AIMENC1 passphrase to unlock this bundle"))
            }
            return
        }

        _uiState.update { it.copy(runState = RestoreRunState.LoadingBundle) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val inspection = reader.inspect(
                    sourceFile = file,
                    passphrase = pass,
                    tempWorkDir = decryptWorkDir
                )
                _uiState.update { current ->
                    current.copy(
                        inspection = inspection,
                        options = defaultOptionsForInspection(inspection),
                        runState = RestoreRunState.Idle
                    )
                }
            } catch (e: Exception) {
                DiagnosticLog.recordError("RestoreViewModel", "AIMENC1 unlock failed", e)
                _uiState.update {
                    it.copy(
                        runState = RestoreRunState.Error(
                            "Decryption failed — verify passphrase and bundle integrity (${e.message ?: "AEAD tag mismatch"})"
                        )
                    )
                }
            }
        }
    }

    fun startLocalRestore() {
        val file = stagedFile ?: return
        val state = _uiState.value
        val inspection = state.inspection ?: return
        if (state.runState is RestoreRunState.Restoring) return
        if (inspection.requiresPassphrase) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Unlock this encrypted bundle with its passphrase first"))
            }
            return
        }
        if (!state.options.anySelected) {
            _uiState.update {
                it.copy(runState = RestoreRunState.Error("Select at least one stream to restore"))
            }
            return
        }

        _uiState.update {
            it.copy(
                runState = RestoreRunState.Restoring(
                    RestoreProgress("Initializing Restore", inspection.bundleId)
                )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val target = AndroidHandsetRestoreTarget(
                    context = appContext,
                    bundleId = inspection.bundleId
                )
                val summary = engine.restore(
                    sourceFile = file,
                    passphrase = state.passphrase.takeIf { it.isNotBlank() },
                    options = state.options,
                    target = target,
                    tempWorkDir = decryptWorkDir,
                    onProgress = { progress ->
                        _uiState.update { it.copy(runState = RestoreRunState.Restoring(progress)) }
                    }
                )
                _uiState.update { it.copy(runState = RestoreRunState.Completed(summary)) }
            } catch (e: Exception) {
                DiagnosticLog.recordError("RestoreViewModel", "Restore failed", e)
                _uiState.update {
                    it.copy(
                        runState = RestoreRunState.Error(
                            e.localizedMessage ?: "Restore failed unexpectedly"
                        )
                    )
                }
            }
        }
    }

    private fun defaultOptionsForInspection(inspection: BundleInspection): RestoreOptions {
        return RestoreOptions(
            restoreSms = inspection.smsCount > 0,
            restoreMms = inspection.mmsCount > 0,
            restoreCalls = inspection.callCount > 0,
            restoreAudio = inspection.audioEntryCount > 0
        )
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        } ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun cleanupWorkDirOnly() {
        if (decryptWorkDir.exists()) {
            decryptWorkDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun cleanupStaging() {
        stagedFile = null
        if (stagingDir.exists()) {
            stagingDir.listFiles()?.forEach { it.delete() }
        }
        cleanupWorkDirOnly()
    }

    override fun onCleared() {
        super.onCleared()
        cleanupStaging()
    }

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024
    }
}

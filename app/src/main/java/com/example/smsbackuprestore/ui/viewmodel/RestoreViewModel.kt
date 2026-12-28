package com.example.smsbackuprestore.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.smsbackuprestore.data.restore.AndroidHandsetRestoreTarget
import com.example.smsbackuprestore.data.restore.BundleInspection
import com.example.smsbackuprestore.data.restore.DeltaBundleReader
import com.example.smsbackuprestore.data.restore.RestoreEngine
import com.example.smsbackuprestore.data.restore.RestoreOptions
import com.example.smsbackuprestore.data.restore.RestoreProgress
import com.example.smsbackuprestore.data.restore.RestoreSummary
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.SyncConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

sealed class RestoreRunState {
    object Idle : RestoreRunState()
    object LoadingBundle : RestoreRunState()
    data class Restoring(val progress: RestoreProgress) : RestoreRunState()
    data class Completed(val summary: RestoreSummary) : RestoreRunState()
    data class Error(val message: String) : RestoreRunState()
}

data class RestoreUiState(
    val stagedFileName: String? = null,
    val inspection: BundleInspection? = null,
    val passphrase: String = "",
    val hasSavedPassphrase: Boolean = false,
    val options: RestoreOptions = RestoreOptions(),
    val runState: RestoreRunState = RestoreRunState.Idle
)

class RestoreViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = getApplication<Application>()
    private val configStore = SyncConfigStore(appContext)
    private val reader = DeltaBundleReader()
    private val engine = RestoreEngine(reader)
    private val stagingDir = File(appContext.cacheDir, "aim_restore_staging")
    private val decryptWorkDir = File(appContext.cacheDir, "aim_restore_work")

    private var stagedFile: File? = null

    private val _uiState = MutableStateFlow(
        RestoreUiState(
            hasSavedPassphrase = configStore.loadConfig().encryptionPassphrase.isNotBlank()
        )
    )
    val uiState: StateFlow<RestoreUiState> = _uiState.asStateFlow()

    fun updatePassphrase(value: String) {
        _uiState.update { it.copy(passphrase = value) }
    }

    fun applySavedPassphraseAndInspect() {
        val saved = configStore.loadConfig().encryptionPassphrase
        if (saved.isBlank()) return
        _uiState.update { it.copy(passphrase = saved) }
        inspectStagedBundle(saved)
    }

    fun updateOptions(transform: (RestoreOptions) -> RestoreOptions) {
        _uiState.update { it.copy(options = transform(it.options)) }
    }

    fun selectBundleUri(uri: Uri) {
        if (_uiState.value.runState is RestoreRunState.Restoring) return
        _uiState.update {
            it.copy(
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

    fun startRestore() {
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

    private fun cleanupStaging() {
        stagedFile = null
        if (stagingDir.exists()) {
            stagingDir.listFiles()?.forEach { it.delete() }
        }
        if (decryptWorkDir.exists()) {
            decryptWorkDir.listFiles()?.forEach { it.delete() }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cleanupStaging()
    }

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024
    }
}

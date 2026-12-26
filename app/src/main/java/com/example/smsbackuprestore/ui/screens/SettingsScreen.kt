package com.example.smsbackuprestore.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.example.smsbackuprestore.data.state.DiagnosticLog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.smsbackuprestore.data.extraction.TalkerAcrDiffPlanner
import com.example.smsbackuprestore.data.extraction.TalkerAcrSyncEngine
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.worker.WorkManagerHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val configStore = remember { SyncConfigStore(context) }
    val watermarkStore = remember { configStore.createWatermarkStore() }
    val talkerEngine = remember { TalkerAcrSyncEngine(context) }

    var config by remember { mutableStateOf(configStore.loadConfig()) }
    var showToken by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var storageStatus by remember { mutableStateOf(talkerEngine.inspectStorageStatus(config.talkerSafTreeUri)) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, config.talkerSafTreeUri) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                storageStatus = talkerEngine.inspectStorageStatus(config.talkerSafTreeUri)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun persistConfig(updated: DeltaSyncConfig, rescheduleWorker: Boolean = false) {
        config = updated
        configStore.saveConfig(updated)
        storageStatus = talkerEngine.inspectStorageStatus(updated.talkerSafTreeUri)
        if (rescheduleWorker) {
            WorkManagerHelper.scheduleDeltaSync(context, updated)
        }
    }

    val allFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        storageStatus = talkerEngine.inspectStorageStatus(config.talkerSafTreeUri)
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Best effort persist
            }
            persistConfig(config.copy(talkerSafTreeUri = uri.toString()))
        }
    }

    val deviceIdValid = DeviceIdValidator.isValid(config.deviceId)
    val telemetryCutoffValid = config.telemetryBaselineCutoffDate.isBlank() ||
        TalkerAcrDiffPlanner.parseBaselineCutoffMs(config.telemetryBaselineCutoffDate) != null
    val cutoffValid = config.audioBaselineCutoffDate.isBlank() ||
        TalkerAcrDiffPlanner.parseBaselineCutoffMs(config.audioBaselineCutoffDate) != null

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Delta Sync Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 1. Sovereign Receiver (aim-calendar:8765)
            item { SectionHeader("Sovereign Receiver (aim-calendar v1)") }
            item {
                ListItem(
                    headlineContent = { Text("Direct Tailscale / Home Wi-Fi Push") },
                    supportingContent = {
                        Text(
                            "Streams tiny binary delta ZIPs directly to your self-hosted aim-calendar receiver (POST /api/v1/delta) with two-phase SHA-256 receipts. Transmits both Authorization: Bearer and Aim-Connect-Webhook-Secret headers alongside X-AIM-Device-ID isolation."
                        )
                    }
                )
            }
            item {
                OutlinedTextField(
                    value = config.serverUrl,
                    onValueChange = { persistConfig(config.copy(serverUrl = it), rescheduleWorker = true) },
                    label = { Text("Receiver Base URL") },
                    placeholder = { Text("http://100.x.y.z:8765") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            item {
                OutlinedTextField(
                    value = config.authToken,
                    onValueChange = { persistConfig(config.copy(authToken = it), rescheduleWorker = true) },
                    label = { Text("M2M Bearer / Webhook Secret Token") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            text = if (showToken) "Hide" else "Show",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { showToken = !showToken }
                                .padding(horizontal = 12.dp)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            item {
                OutlinedTextField(
                    value = config.deviceId,
                    onValueChange = { persistConfig(config.copy(deviceId = it), rescheduleWorker = true) },
                    label = { Text("Required Device ID Slug (X-AIM-Device-ID)") },
                    placeholder = { Text("dev-phone or prod-primary") },
                    isError = config.deviceId.isNotBlank() && !deviceIdValid,
                    supportingText = {
                        Text(
                            if (deviceIdValid) {
                                "Isolates staging on aim-calendar (conversations/delta_inbox/${config.deviceId.trim()}/)."
                            } else {
                                "Required before sync. Use alphanumeric slug (e.g. dev-phone) so dev tests never touch prod notes."
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            // 2. Streams & TalkerACR Audio Storage
            item { SectionHeader("Streams & TalkerACR Audio") }
            item {
                ListItem(
                    headlineContent = { Text("Include Binary MMS Media") },
                    supportingContent = { Text("Streams raw images/videos into media/ ZIP entries (eliminates 33% Base64 XML bloat). Auto-chunked under 250 MB.") },
                    trailingContent = {
                        Switch(
                            checked = config.includeMmsMedia,
                            onCheckedChange = { persistConfig(config.copy(includeMmsMedia = it)) }
                        )
                    }
                )
            }
            item {
                OutlinedTextField(
                    value = config.telemetryBaselineCutoffDate,
                    onValueChange = { persistConfig(config.copy(telemetryBaselineCutoffDate = it)) },
                    label = { Text("Messages & Calls Cutoff Date (YYYY-MM-DD)") },
                    placeholder = { Text("e.g. 2026-12-01 (optional)") },
                    isError = !telemetryCutoffValid,
                    supportingText = {
                        Text(
                            if (telemetryCutoffValid) {
                                "Optional start date for first SMS/MMS/Call sync so years of already-backed-up MMS media aren't re-uploaded."
                            } else {
                                "Use ISO format YYYY-MM-DD (or leave blank for full chunked catch-up)."
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (config.includeMmsMedia) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("Max MMS Media per Delta ZIP", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(40L, 80L, 120L).forEach { mb ->
                                val bytes = mb * 1024L * 1024L
                                FilterChip(
                                    selected = config.maxMmsMediaBatchBytes == bytes,
                                    onClick = { persistConfig(config.copy(maxMmsMediaBatchBytes = bytes)) },
                                    label = { Text("$mb MB") }
                                )
                            }
                        }
                    }
                }
            }
            item {
                ListItem(
                    headlineContent = { Text("Include TalkerACR Call Recordings") },
                    supportingContent = { Text("Stream 4: scans .amr + .props/*.json strictly read-only.") },
                    trailingContent = {
                        Switch(
                            checked = config.includeTalkerAudio,
                            onCheckedChange = { persistConfig(config.copy(includeTalkerAudio = it)) }
                        )
                    }
                )
            }
            if (config.includeTalkerAudio) {
                item {
                    ListItem(
                        headlineContent = { Text("Audio Storage Source") },
                        supportingContent = { Text(storageStatus.resolvedPathLabel) }
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    try {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        allFilesLauncher.launch(intent)
                                    } catch (e: Exception) {
                                        DiagnosticLog.recordError("Settings", "Per-app All Files intent failed, trying fallback", e)
                                        try {
                                            allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                        } catch (e2: Exception) {
                                            DiagnosticLog.recordError("Settings", "Fallback All Files intent failed", e2)
                                            Toast.makeText(
                                                context,
                                                "Open Android Settings -> Apps -> Special access -> All files access",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                } else {
                                    Toast.makeText(context, "All Files Access is not required on Android 10 or lower", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (talkerEngine.hasAllFilesAccess()) "All Files OK" else "Grant All Files")
                        }
                        OutlinedButton(
                            onClick = {
                                try {
                                    safFolderLauncher.launch(null)
                                } catch (e: Exception) {
                                    DiagnosticLog.recordError("Settings", "SAF folder picker failed", e)
                                    Toast.makeText(context, "Unable to open folder picker: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Custom SAF Folder")
                        }
                    }
                }
                if (!config.talkerSafTreeUri.isNullOrBlank()) {
                    item {
                        OutlinedButton(
                            onClick = { persistConfig(config.copy(talkerSafTreeUri = null)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Text("Clear Custom SAF Folder (Use Auto-Detect Fast Path)")
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = config.audioBaselineCutoffDate,
                        onValueChange = { persistConfig(config.copy(audioBaselineCutoffDate = it)) },
                        label = { Text("Audio Baseline Cutoff Date (YYYY-MM-DD)") },
                        placeholder = { Text("e.g. 2026-11-09") },
                        isError = !cutoffValid,
                        supportingText = {
                            Text(
                                if (cutoffValid) {
                                    "Skips older historical recordings already diarized on aim-calendar so 15,000+ legacy .amr files are not re-uploaded."
                                } else {
                                    "Use ISO format YYYY-MM-DD (or leave blank for no cutoff)."
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("Max Audio Batch Size per ZIP", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(25L, 50L, 100L).forEach { mb ->
                                val bytes = mb * 1024L * 1024L
                                FilterChip(
                                    selected = config.maxAudioBatchBytes == bytes,
                                    onClick = { persistConfig(config.copy(maxAudioBatchBytes = bytes)) },
                                    label = { Text("$mb MB") }
                                )
                            }
                        }
                    }
                }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            // 3. Standalone WorkManager Automation
            item { SectionHeader("Background Automation (WorkManager)") }
            item {
                ListItem(
                    headlineContent = { Text("Periodic Delta Sync") },
                    supportingContent = {
                        Text(
                            if (config.isReadyForSync) {
                                "Runs autonomously in the background over Wi-Fi / Tailscale and survives reboots."
                            } else {
                                "Configure Receiver URL, Token, and Device ID above to enable."
                            }
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = config.autoSyncEnabled,
                            enabled = config.isReadyForSync,
                            onCheckedChange = {
                                persistConfig(config.copy(autoSyncEnabled = it), rescheduleWorker = true)
                            }
                        )
                    }
                )
            }
            if (config.autoSyncEnabled) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text("Sync Interval", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15L to "15m", 60L to "1h", 180L to "3h", 360L to "6h").forEach { (mins, label) ->
                                FilterChip(
                                    selected = config.syncIntervalMinutes == mins,
                                    onClick = {
                                        persistConfig(config.copy(syncIntervalMinutes = mins), rescheduleWorker = true)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
                item {
                    ListItem(
                        headlineContent = { Text("Require Unmetered Wi-Fi") },
                        supportingContent = { Text("Wait for Wi-Fi; disable to allow Tailscale over cellular.") },
                        trailingContent = {
                            Switch(
                                checked = config.requireUnmeteredWifi,
                                onCheckedChange = {
                                    persistConfig(config.copy(requireUnmeteredWifi = it), rescheduleWorker = true)
                                }
                            )
                        }
                    )
                }
                item {
                    ListItem(
                        headlineContent = { Text("Require Battery Not Low") },
                        trailingContent = {
                            Switch(
                                checked = config.requireBatteryNotLow,
                                onCheckedChange = {
                                    persistConfig(config.copy(requireBatteryNotLow = it), rescheduleWorker = true)
                                }
                            )
                        }
                    )
                }
                item {
                    ListItem(
                        headlineContent = { Text("Require Charging") },
                        trailingContent = {
                            Switch(
                                checked = config.requireCharging,
                                onCheckedChange = {
                                    persistConfig(config.copy(requireCharging = it), rescheduleWorker = true)
                                }
                            )
                        }
                    )
                }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            // 4. Security & Maintenance
            item { SectionHeader("Security & State") }
            item {
                ListItem(
                    headlineContent = { Text("Biometric App-Lock") },
                    supportingContent = { Text("Require fingerprint or device PIN to open settings and telemetry.") },
                    trailingContent = {
                        Switch(
                            checked = config.biometricEnabled,
                            onCheckedChange = { persistConfig(config.copy(biometricEnabled = it)) }
                        )
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Copy Diagnostic Log (Bug Report)") },
                    supportingContent = { Text("Copies sanitized config, permissions, watermarks, recent health/sync traces, and any crash log to clipboard (token redacted).") },
                    modifier = Modifier.clickable {
                        val report = DiagnosticLog.buildReport(
                            config = config,
                            watermarks = watermarkStore.readWatermarks(),
                            storageSummary = "${storageStatus.mode} (${storageStatus.resolvedPathLabel})"
                        )
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("AIM Mobile Backup Diagnostics", report))
                        Toast.makeText(context, "Diagnostic report copied to clipboard", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text("Reset Local Watermarks") },
                    supportingContent = { Text("Clears local sync cursors & audio manifest only (never touches handset SMS/calls/audio).") },
                    modifier = Modifier.clickable { showResetDialog = true }
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            // 5. About
            item { SectionHeader("About") }
            item {
                ListItem(
                    headlineContent = { Text("A.I.M. Mobile Backup (MIT License)") },
                    supportingContent = { Text("Zero ads, zero tracking, zero Play Services. View GitHub repository.") },
                    modifier = Modifier.clickable {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/BrianV1981/aim-mobile-backup"))
                        )
                    }
                )
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Local Sync Watermarks?") },
            text = {
                Text(
                    "This clears local watermark timestamps and synced_audio_manifest.json so the next delta sync re-scans from baseline. No messages, calls, or recordings on your phone will be modified or deleted."
                )
            },
            confirmButton = {
                Button(onClick = {
                    watermarkStore.resetAllState()
                    showResetDialog = false
                }) {
                    Text("Reset Watermarks")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showResetDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp)
    )
}

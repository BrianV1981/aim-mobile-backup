package com.example.smsbackuprestore.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.smsbackuprestore.data.extraction.TalkerStorageMode
import com.example.smsbackuprestore.ui.viewmodel.BackupViewModel
import com.example.smsbackuprestore.ui.viewmodel.DeltaSyncUiState
import com.example.smsbackuprestore.ui.viewmodel.ReceiverHealthUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigateToSettings: () -> Unit,
    viewModel: BackupViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val requiredPermissions = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    )

    var hasTelemetryPermissions by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        hasTelemetryPermissions = requiredPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        viewModel.refreshTelemetry()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasTelemetryPermissions = requiredPermissions.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
                viewModel.refreshTelemetry()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasTelemetryPermissions = results.values.all { it }
        viewModel.refreshTelemetry()
        if (hasTelemetryPermissions && uiState.config.isReadyForSync) {
            viewModel.syncDeltaNow()
        }
    }

    val isRunning = uiState.syncState is DeltaSyncUiState.Running

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("A.I.M. Mobile Backup", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Sovereign 4-Stream Delta Shipper",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshTelemetry() }) {
                        Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh Telemetry")
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(imageVector = Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Device Isolation & Receiver Health Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Receiver & Device Isolation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (uiState.config.deviceId.isNotBlank()) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Text(
                                text = uiState.config.deviceId.ifBlank { "UNSET DEVICE ID" },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = uiState.config.serverUrl.ifBlank { "Receiver URL not configured (open Settings)" },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val healthText = when (val h = uiState.healthState) {
                        is ReceiverHealthUiState.Unchecked -> "Health: Not checked yet"
                        is ReceiverHealthUiState.Checking -> "Health: Pinging GET /api/v1/health..."
                        is ReceiverHealthUiState.Online -> "Online: ${h.service} v${h.version} (${h.latencyMs} ms)"
                        is ReceiverHealthUiState.Offline -> "Offline: ${h.reason}"
                    }
                    val healthColor = when (uiState.healthState) {
                        is ReceiverHealthUiState.Online -> MaterialTheme.colorScheme.tertiary
                        is ReceiverHealthUiState.Offline -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(text = healthText, style = MaterialTheme.typography.bodySmall, color = healthColor)

                    if (!uiState.config.isReadyForSync) {
                        Text(
                            text = "Action required: ${uiState.config.validationErrors().joinToString(" • ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.testReceiverHealth() },
                            enabled = uiState.healthState !is ReceiverHealthUiState.Checking,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Health")
                        }
                        OutlinedButton(
                            onClick = onNavigateToSettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Configure")
                        }
                    }
                }
            }

            // 2. 4-Stream Watermark Horizons Card
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "4-Stream Watermark Horizons (Read-Only)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    StreamHorizonRow(
                        title = "1. SMS Messages",
                        value = formatEpochMs(uiState.watermarks.lastSmsTsMs),
                        detail = if (hasTelemetryPermissions) "READ_SMS granted • -5m overlap" else "READ_SMS permission required"
                    )
                    HorizontalDivider()
                    StreamHorizonRow(
                        title = "2. MMS + Binary Media",
                        value = formatEpochMs(uiState.watermarks.lastMmsTsSec * 1000L),
                        detail = if (uiState.config.includeMmsMedia) "Raw binary media/ ZIP parts (zero Base64)" else "Text-only MMS mode"
                    )
                    HorizontalDivider()
                    StreamHorizonRow(
                        title = "3. Call Logs",
                        value = formatEpochMs(uiState.watermarks.lastCallTsMs),
                        detail = if (hasTelemetryPermissions) "READ_CALL_LOG granted • defeats 2,000-row cap" else "READ_CALL_LOG permission required"
                    )
                    HorizontalDivider()

                    val storageLabel = when (uiState.talkerStorageStatus.mode) {
                        TalkerStorageMode.ALL_FILES_FAST_PATH -> "All Files Fast Path"
                        TalkerStorageMode.SAF_CUSTOM_FOLDER -> "SAF Custom Folder"
                        TalkerStorageMode.NOT_GRANTED -> "Storage Not Granted"
                    }
                    val cutoffLabel = uiState.config.audioBaselineCutoffDate.ifBlank { "No cutoff" }
                    StreamHorizonRow(
                        title = "4. TalkerACR Audio",
                        value = "${uiState.syncedAudioCount} synced • ${uiState.pendingAudioCount} queued",
                        detail = "$storageLabel • Cutoff: $cutoffLabel • Cap: ${uiState.config.maxAudioBatchBytes / (1024 * 1024)} MB"
                    )
                }
            }

            // 3. Live Sync Status / Last Verified SHA-256 Receipt Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val state = uiState.syncState) {
                        is DeltaSyncUiState.Running -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(state.stage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(state.detail, style = MaterialTheme.typography.bodySmall)
                        }
                        is DeltaSyncUiState.UpToDate -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("All 4 streams are up to date.", style = MaterialTheme.typography.titleSmall)
                            }
                        }
                        is DeltaSyncUiState.Success -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Two-Phase SHA-256 ACK Verified", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                text = "Batches: ${state.batchesSent} • Last: ${state.bundleId}\nSHA-256: ${state.sha256Short}... • ${formatBytes(state.bytesSent)}\nShipped: ${state.counts.sms} SMS, ${state.counts.mms} MMS (${state.counts.media} media), ${state.counts.calls} calls, ${state.counts.audio} audio" +
                                    (if (state.hasMoreMms) "\nMore MMS media queued — tap Sync Delta Now to continue" else "") +
                                    (if (state.remainingAudioFiles > 0) "\n${state.remainingAudioFiles} audio files queued for next batch" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        is DeltaSyncUiState.Error -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sync Paused — Watermarks Untouched", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                            }
                            Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        is DeltaSyncUiState.Idle -> {
                            val lastBundle = uiState.watermarks.lastBundleId
                            if (lastBundle != null) {
                                Text("Last Verified Receipt", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "Bundle: $lastBundle\nSHA-256: ${uiState.watermarks.lastBundleSha256?.take(12) ?: "-"}... • ${formatBytes(uiState.watermarks.lastBundleBytes)}\nAt: ${uiState.watermarks.lastSyncAtIso ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            } else {
                                Text("Ready for First Delta Sync", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "Zero-deletion policy active: this app never modifies or deletes messages, calls, or recordings on your phone.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // 4. Primary Action Button
            Button(
                onClick = {
                    if (!hasTelemetryPermissions) {
                        permissionLauncher.launch(requiredPermissions)
                    } else {
                        viewModel.syncDeltaNow()
                    }
                },
                enabled = !isRunning && (!hasTelemetryPermissions || uiState.config.isReadyForSync),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Icon(Icons.Default.Sync, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        isRunning -> "Syncing Delta..."
                        !hasTelemetryPermissions -> "Grant Read Permissions & Sync"
                        else -> "Sync Delta Now"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            val scheduleSummary = if (uiState.config.autoSyncEnabled) {
                "Background WorkManager: Every ${uiState.config.syncIntervalMinutes}m" +
                    if (uiState.config.requireUnmeteredWifi) " (Wi-Fi)" else " (Any Network)"
            } else {
                "Background WorkManager: Manual only (enable in Settings)"
            }
            Text(
                text = scheduleSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StreamHorizonRow(
    title: String,
    value: String,
    detail: String
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatEpochMs(epochMs: Long): String {
    if (epochMs <= 0L) return "Not synced"
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

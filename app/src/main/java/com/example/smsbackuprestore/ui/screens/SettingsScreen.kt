package com.example.smsbackuprestore.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.smsbackuprestore.data.extraction.TalkerAcrDiffPlanner
import com.example.smsbackuprestore.data.extraction.TalkerAcrSyncEngine
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.rcs.RcsRoleHelper
import com.example.smsbackuprestore.ui.components.AimGlassCard
import com.example.smsbackuprestore.ui.components.AimMonospacePill
import com.example.smsbackuprestore.ui.components.AimSectionLabel
import com.example.smsbackuprestore.ui.components.AimThemeSwatchGrid
import com.example.smsbackuprestore.ui.theme.AimMatrixBackground
import com.example.smsbackuprestore.ui.theme.AimUiTheme
import com.example.smsbackuprestore.ui.theme.InterFontFamily
import com.example.smsbackuprestore.ui.theme.JetBrainsMonoFamily
import com.example.smsbackuprestore.ui.theme.LocalAimTokens
import com.example.smsbackuprestore.worker.WorkManagerHelper

private enum class SettingsTab(val label: String) {
    RECEIVER("Receiver"),
    STREAMS("Streams"),
    SCHEDULE("Schedule"),
    SYSTEM("System")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentTheme: AimUiTheme,
    onThemeChanged: (AimUiTheme) -> Unit,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val configStore = remember { SyncConfigStore(context) }
    val watermarkStore = remember { configStore.createWatermarkStore() }
    val talkerEngine = remember { TalkerAcrSyncEngine(context) }

    var config by remember { mutableStateOf(configStore.loadConfig()) }
    var selectedTabIdx by remember { mutableIntStateOf(0) }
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

    fun copyToClipboard(label: String, text: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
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
    val audioCutoffValid = config.audioBaselineCutoffDate.isBlank() ||
        TalkerAcrDiffPlanner.parseBaselineCutoffMs(config.audioBaselineCutoffDate) != null

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = tokens.accent,
        unfocusedBorderColor = tokens.borderStrong,
        focusedLabelColor = tokens.accent,
        unfocusedLabelColor = tokens.textSecondary,
        focusedTextColor = tokens.textPrimary,
        unfocusedTextColor = tokens.textPrimary,
        cursorColor = tokens.accent,
        focusedContainerColor = tokens.input,
        unfocusedContainerColor = tokens.input
    )

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = tokens.accentFg,
        checkedTrackColor = tokens.accent,
        uncheckedThumbColor = tokens.textMuted,
        uncheckedTrackColor = tokens.input,
        uncheckedBorderColor = tokens.borderStrong
    )

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = tokens.cardActive,
        selectedLabelColor = tokens.accent,
        containerColor = tokens.input,
        labelColor = tokens.textSecondary
    )

    AimMatrixBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = tokens.textPrimary,
                        navigationIconContentColor = tokens.textPrimary
                    ),
                    title = {
                        Text(
                            text = "SETTINGS",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = 1.0.sp
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Horizontal Pill Tab Rail modeled on aim-connect's .modal-tabs-rail
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.panel)
                        .border(1.dp, tokens.borderHairline, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SettingsTab.entries.forEachIndexed { idx, tab ->
                        val active = idx == selectedTabIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) tokens.cardActive else Color.Transparent)
                                .border(
                                    width = if (active) 1.dp else 0.dp,
                                    color = if (active) tokens.accent.copy(alpha = 0.55f) else Color.Transparent,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clickable { selectedTabIdx = idx }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                fontFamily = InterFontFamily,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                color = if (active) tokens.accent else tokens.textSecondary
                            )
                        }
                    }
                }

                // Tab Body
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (SettingsTab.entries[selectedTabIdx]) {
                        SettingsTab.RECEIVER -> {
                            AimSectionLabel("Sovereign Receiver · aim-calendar v1")
                            AimGlassCard {
                                Text(
                                    text = "Direct LAN / Tailscale Delta Pipe",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Streams tiny binary delta ZIPs directly to POST /api/v1/delta with two-phase SHA-256 receipts. Transmits both Authorization: Bearer and Aim-Connect-Webhook-Secret headers alongside X-AIM-Device-ID isolation.",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = config.serverUrl,
                                    onValueChange = { persistConfig(config.copy(serverUrl = it), rescheduleWorker = true) },
                                    label = { Text("Receiver Base URL") },
                                    placeholder = { Text("http://192.168.4.20:8765") },
                                    singleLine = true,
                                    colors = inputColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = config.authToken,
                                    onValueChange = { persistConfig(config.copy(authToken = it), rescheduleWorker = true) },
                                    label = { Text("M2M Bearer / Webhook Token") },
                                    singleLine = true,
                                    colors = inputColors,
                                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        Text(
                                            text = if (showToken) "HIDE" else "SHOW",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp,
                                            color = tokens.accent,
                                            modifier = Modifier
                                                .clickable { showToken = !showToken }
                                                .padding(horizontal = 12.dp)
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = config.deviceId,
                                    onValueChange = { persistConfig(config.copy(deviceId = it), rescheduleWorker = true) },
                                    label = { Text("Device ID (X-AIM-Device-ID)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("dev-phone or prod-primary") },
                                    isError = config.deviceId.isNotBlank() && !deviceIdValid,
                                    supportingText = {
                                        Text(
                                            text = if (deviceIdValid) {
                                                "Staging path: conversations/delta_inbox/${config.deviceId.trim()}/"
                                            } else {
                                                "Required. Use dev-phone for testing so production Daily Notes stay isolated."
                                            },
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp
                                        )
                                    },
                                    singleLine = true,
                                    colors = inputColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        SettingsTab.STREAMS -> {
                            // 1. Restricted RCS Unlock Card (Elegantly Explained — Both Options!)
                            AimSectionLabel("Restricted RCS & Encrypted Chats")
                            AimGlassCard(highlighted = config.manualDefaultSmsForRcs) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.LockOpen,
                                            contentDescription = null,
                                            tint = tokens.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Android-to-Android RCS",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimMonospacePill(
                                        text = if (config.manualDefaultSmsForRcs) "MANUAL ON" else "STANDARD",
                                        accentColor = if (config.manualDefaultSmsForRcs) tokens.accent else tokens.textMuted
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Google Messages mirrors RCS chats to Android's database but flags encrypted 1-on-1 chats as Restricted. Standard SMS/MMS/Calls always sync; choose either option below to also unlock Restricted RCS:",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )

                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = tokens.borderHairline)
                                Spacer(modifier = Modifier.height(12.dp))

                                // Option A: Manual Switch (No PC Needed)
                                SettingsToggleRow(
                                    title = "Option A · Temporary Default SMS Switch",
                                    subtitle = "No PC needed. Prompts to temporarily set A.I.M. Mobile Backup as Default SMS App during manual syncs, then shows a 1-tap reminder to switch back to Google Messages.",
                                    checked = config.manualDefaultSmsForRcs,
                                    switchColors = switchColors,
                                    onCheckedChange = { persistConfig(config.copy(manualDefaultSmsForRcs = it)) }
                                )

                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = tokens.borderHairline)
                                Spacer(modifier = Modifier.height(12.dp))

                                // Option B: 1-Time ADB Unlock (Silent Background Sync)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Terminal,
                                        contentDescription = null,
                                        tint = tokens.accentSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Option B · One-Time ADB Unlock (Background Sync)",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = tokens.textPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Recommended for automatic background sync. Run once over USB or Wireless Debugging — keeps Google Messages default and RCS ON permanently.",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tokens.consoleBg)
                                        .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = RcsRoleHelper.ADB_UNLOCK_COMMAND,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = tokens.accent
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        copyToClipboard(
                                            "ADB Restricted RCS Command",
                                            RcsRoleHelper.ADB_UNLOCK_COMMAND,
                                            "ADB command copied to clipboard"
                                        )
                                    },
                                    border = BorderStroke(1.dp, tokens.borderStrong),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = tokens.accentSecondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Copy ADB Command",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.textPrimary
                                    )
                                }
                            }

                            // 2. Streams 1–3: SMS / Binary MMS / Call Logs
                            AimSectionLabel("Streams 1–3 · SMS, Binary MMS & Calls")
                            AimGlassCard {
                                SettingsToggleRow(
                                    title = "Include Binary MMS Media",
                                    subtitle = "Streams raw photos & videos into media/ ZIP entries (eliminates 33% Base64 bloat). Auto-chunked under 250 MB.",
                                    checked = config.includeMmsMedia,
                                    switchColors = switchColors,
                                    onCheckedChange = { persistConfig(config.copy(includeMmsMedia = it)) }
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = config.telemetryBaselineCutoffDate,
                                    onValueChange = { persistConfig(config.copy(telemetryBaselineCutoffDate = it)) },
                                    label = { Text("Messages Cutoff (YYYY-MM-DD)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("e.g. 2026-12-01 (optional)") },
                                    isError = !telemetryCutoffValid,
                                    supportingText = {
                                        Text(
                                            text = if (telemetryCutoffValid) {
                                                "Optional start date for first sync so legacy backed-up MMS aren't re-uploaded."
                                            } else {
                                                "Use YYYY-MM-DD or leave blank for full chunked catch-up."
                                            },
                                            fontSize = 11.sp
                                        )
                                    },
                                    singleLine = true,
                                    colors = inputColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (config.includeMmsMedia) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Max MMS Media per Delta ZIP",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(40L, 80L, 120L).forEach { mb ->
                                            val bytes = mb * 1024L * 1024L
                                            FilterChip(
                                                selected = config.maxMmsMediaBatchBytes == bytes,
                                                onClick = { persistConfig(config.copy(maxMmsMediaBatchBytes = bytes)) },
                                                label = { Text("$mb MB", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                                colors = chipColors
                                            )
                                        }
                                    }
                                }
                            }

                            // 3. Stream 4: TalkerACR Audio
                            AimSectionLabel("Stream 4 · TalkerACR Call Recordings")
                            AimGlassCard {
                                SettingsToggleRow(
                                    title = "Include TalkerACR Audio (.amr + .props)",
                                    subtitle = "Strictly read-only scan of /storage/emulated/0/TalkerACR/All or custom SAF folder.",
                                    checked = config.includeTalkerAudio,
                                    switchColors = switchColors,
                                    onCheckedChange = { persistConfig(config.copy(includeTalkerAudio = it)) }
                                )
                                if (config.includeTalkerAudio) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Source: ${storageStatus.resolvedPathLabel}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = tokens.textMuted
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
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
                                                        DiagnosticLog.recordError("Settings", "Per-app All Files intent failed", e)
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
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = tokens.accent,
                                                contentColor = tokens.accentFg
                                            ),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = if (talkerEngine.hasAllFilesAccess()) "All Files OK" else "Grant All Files",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                try {
                                                    safFolderLauncher.launch(null)
                                                } catch (e: Exception) {
                                                    DiagnosticLog.recordError("Settings", "SAF folder picker failed", e)
                                                    Toast.makeText(context, "Unable to open folder picker", Toast.LENGTH_LONG).show()
                                                }
                                            },
                                            border = BorderStroke(1.dp, tokens.borderStrong),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                text = "SAF Folder",
                                                fontSize = 12.sp,
                                                color = tokens.textPrimary
                                            )
                                        }
                                    }
                                    if (!config.talkerSafTreeUri.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = { persistConfig(config.copy(talkerSafTreeUri = null)) },
                                            border = BorderStroke(1.dp, tokens.borderStrong),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Clear SAF Override (Use Auto-Detect)", color = tokens.textPrimary, fontSize = 12.sp)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = config.audioBaselineCutoffDate,
                                        onValueChange = { persistConfig(config.copy(audioBaselineCutoffDate = it)) },
                                        label = { Text("Audio Cutoff (YYYY-MM-DD)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("e.g. 2026-11-09") },
                                        isError = !audioCutoffValid,
                                        supportingText = {
                                            Text(
                                                text = if (audioCutoffValid) {
                                                    "Skips older historical recordings already diarized on aim-calendar (prevents 15k+ file flood)."
                                                } else {
                                                    "Use YYYY-MM-DD format."
                                                },
                                                fontSize = 11.sp
                                            )
                                        },
                                        singleLine = true,
                                        colors = inputColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Max Audio Batch Size per ZIP",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(25L, 50L, 100L).forEach { mb ->
                                            val bytes = mb * 1024L * 1024L
                                            FilterChip(
                                                selected = config.maxAudioBatchBytes == bytes,
                                                onClick = { persistConfig(config.copy(maxAudioBatchBytes = bytes)) },
                                                label = { Text("$mb MB", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                                colors = chipColors
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsTab.SCHEDULE -> {
                            AimSectionLabel("Standalone WorkManager Scheduler")
                            AimGlassCard {
                                SettingsToggleRow(
                                    title = "Periodic Background Delta Sync",
                                    subtitle = if (config.isReadyForSync) {
                                        "Runs autonomously over Wi-Fi / Tailscale and survives reboots. Idle runs upload 0 bytes."
                                    } else {
                                        "Configure Receiver URL, Token, and Device ID in the Receiver tab first."
                                    },
                                    checked = config.autoSyncEnabled,
                                    enabled = config.isReadyForSync,
                                    switchColors = switchColors,
                                    onCheckedChange = {
                                        persistConfig(config.copy(autoSyncEnabled = it), rescheduleWorker = true)
                                    }
                                )
                                if (config.autoSyncEnabled) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    HorizontalDivider(color = tokens.borderHairline)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = "Sync Interval",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(15L to "15m", 60L to "1h", 180L to "3h", 360L to "6h").forEach { (mins, label) ->
                                            FilterChip(
                                                selected = config.syncIntervalMinutes == mins,
                                                onClick = {
                                                    persistConfig(config.copy(syncIntervalMinutes = mins), rescheduleWorker = true)
                                                },
                                                label = { Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                                colors = chipColors
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    SettingsToggleRow(
                                        title = "Require Unmetered Wi-Fi",
                                        subtitle = "Disable to allow Tailscale syncing over cellular.",
                                        checked = config.requireUnmeteredWifi,
                                        switchColors = switchColors,
                                        onCheckedChange = {
                                            persistConfig(config.copy(requireUnmeteredWifi = it), rescheduleWorker = true)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    SettingsToggleRow(
                                        title = "Require Battery Not Low",
                                        subtitle = "Pauses background sync when Android reports low battery.",
                                        checked = config.requireBatteryNotLow,
                                        switchColors = switchColors,
                                        onCheckedChange = {
                                            persistConfig(config.copy(requireBatteryNotLow = it), rescheduleWorker = true)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    SettingsToggleRow(
                                        title = "Require Charging",
                                        subtitle = "Only run scheduled sync while plugged in.",
                                        checked = config.requireCharging,
                                        switchColors = switchColors,
                                        onCheckedChange = {
                                            persistConfig(config.copy(requireCharging = it), rescheduleWorker = true)
                                        }
                                    )
                                }
                            }
                        }

                        SettingsTab.SYSTEM -> {
                            // 1. Appearance — 4-Theme Swatch Grid from aim-connect V4
                            AimSectionLabel("Appearance · aim-connect V4 Themes")
                            AimGlassCard {
                                AimThemeSwatchGrid(
                                    selectedTheme = currentTheme,
                                    onSelect = { nextTheme ->
                                        persistConfig(config.copy(uiTheme = nextTheme.key))
                                        onThemeChanged(nextTheme)
                                    }
                                )
                            }

                            // 2. Security & Diagnostics
                            AimSectionLabel("Security & Diagnostics")
                            AimGlassCard {
                                SettingsToggleRow(
                                    title = "Biometric App-Lock",
                                    subtitle = "Require fingerprint or device PIN to open telemetry.",
                                    checked = config.biometricEnabled,
                                    switchColors = switchColors,
                                    onCheckedChange = { persistConfig(config.copy(biometricEnabled = it)) }
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = tokens.borderHairline)
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = {
                                        val report = DiagnosticLog.buildReport(
                                            config = config,
                                            watermarks = watermarkStore.readWatermarks(),
                                            storageSummary = "${storageStatus.mode} (${storageStatus.resolvedPathLabel})"
                                        )
                                        copyToClipboard(
                                            "AIM Mobile Backup Diagnostics",
                                            report,
                                            "Diagnostic report copied to clipboard (token redacted)"
                                        )
                                    },
                                    border = BorderStroke(1.dp, tokens.borderStrong),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = tokens.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Copy Diagnostic Log (Bug Report)",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.textPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = { showResetDialog = true },
                                    border = BorderStroke(1.dp, tokens.statusError.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Reset Local Watermarks",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tokens.statusError
                                    )
                                }
                            }

                            // 3. About
                            AimSectionLabel("About")
                            AimGlassCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            try {
                                                context.startActivity(
                                                    Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse("https://github.com/BrianV1981/aim-mobile-backup")
                                                    )
                                                )
                                            } catch (_: Exception) {
                                                // Ignored
                                            }
                                        }
                                ) {
                                    Text(
                                        text = "A.I.M. Mobile Backup v0.2.1 · MIT License",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = tokens.textPrimary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Zero ads · Zero tracking · Zero Play Services · github.com/BrianV1981/aim-mobile-backup",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = tokens.textMuted
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("Reset Local Sync Watermarks?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Clears local watermark timestamps and synced_audio_manifest.json so the next sync re-scans from baseline. Handset SMS, calls, and recordings are never modified or deleted."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        watermarkStore.resetAllState()
                        showResetDialog = false
                        Toast.makeText(context, "Local watermarks reset", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.statusError,
                        contentColor = Color.White
                    )
                ) {
                    Text("Reset Watermarks")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showResetDialog = false },
                    border = BorderStroke(1.dp, tokens.borderStrong)
                ) {
                    Text("Cancel", color = tokens.textPrimary)
                }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    switchColors: androidx.compose.material3.SwitchColors,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalAimTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (enabled) tokens.textPrimary else tokens.textMuted
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = tokens.textSecondary
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            colors = switchColors,
            onCheckedChange = onCheckedChange
        )
    }
}

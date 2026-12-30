package com.aim.mobilebackup.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.extraction.TalkerStorageMode
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.rcs.RcsRoleHelper
import com.aim.mobilebackup.ui.components.AimGlassCard
import com.aim.mobilebackup.ui.components.AimMatrixButton
import com.aim.mobilebackup.ui.components.AimMatrixOutlinedButton
import com.aim.mobilebackup.ui.components.AimMonospacePill
import com.aim.mobilebackup.ui.components.AimSectionLabel
import com.aim.mobilebackup.ui.components.AimStatusDot
import com.aim.mobilebackup.ui.theme.AimMatrixBackground
import com.aim.mobilebackup.ui.theme.AimMatrixScramble
import com.aim.mobilebackup.ui.theme.AimScrambleText
import com.aim.mobilebackup.ui.theme.InterFontFamily
import com.aim.mobilebackup.ui.theme.JetBrainsMonoFamily
import com.aim.mobilebackup.ui.theme.LocalAimTokens
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick
import com.aim.mobilebackup.ui.viewmodel.BackupViewModel
import com.aim.mobilebackup.ui.viewmodel.DeltaSyncUiState
import com.aim.mobilebackup.ui.viewmodel.ReceiverHealthUiState
import com.aim.mobilebackup.worker.ScheduleDelayCalculator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToRestore: () -> Unit,
    viewModel: BackupViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val globalScrambleTick = LocalMatrixScrambleTick.current

    val requiredPermissions = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    )

    var hasTelemetryPermissions by remember { mutableStateOf(false) }
    var isHoldingDefaultSms by remember { mutableStateOf(false) }
    var showRcsRoleDialog by remember { mutableStateOf(false) }

    fun refreshLocalGuards() {
        hasTelemetryPermissions = requiredPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        isHoldingDefaultSms = RcsRoleHelper.isHoldingDefaultSmsRole(context)
    }

    LaunchedEffect(Unit) {
        refreshLocalGuards()
        viewModel.refreshTelemetry()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshLocalGuards()
                viewModel.refreshTelemetry()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val roleSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshLocalGuards()
        viewModel.syncDeltaNow()
    }

    fun triggerSyncWithOptionalRcsPrompt() {
        if (uiState.config.manualDefaultSmsForRcs && !RcsRoleHelper.isHoldingDefaultSmsRole(context)) {
            showRcsRoleDialog = true
        } else {
            viewModel.syncDeltaNow()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasTelemetryPermissions = results.values.all { it }
        viewModel.refreshTelemetry()
        if (hasTelemetryPermissions && uiState.config.isReadyForSync) {
            triggerSyncWithOptionalRcsPrompt()
        }
    }

    val isRunning = uiState.syncState is DeltaSyncUiState.Running

    AimMatrixBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = tokens.textPrimary,
                        actionIconContentColor = tokens.textSecondary
                    ),
                    title = {
                        Column {
                            AimScrambleText(
                                text = "A.I.M. MOBILE BACKUP",
                                triggerKey = "${uiState.config.uiTheme}:$globalScrambleTick",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                letterSpacing = 0.5.sp,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                stepIncrement = AimMatrixScramble.BUTTON_STEP
                            )
                            Text(
                                text = "4-STREAM DELTA SHIPPER · v${AimBuildInfo.VERSION_NAME}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                letterSpacing = 0.7.sp,
                                color = tokens.accent,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            pulseGlobal()
                            refreshLocalGuards()
                            viewModel.refreshTelemetry()
                        }) {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                        IconButton(onClick = {
                            pulseGlobal()
                            onNavigateToSettings()
                        }) {
                            Icon(imageVector = Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.panel.copy(alpha = 0.96f))
                        .border(BorderStroke(1.dp, tokens.borderHairline))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isRunning) {
                        val running = uiState.syncState as? DeltaSyncUiState.Running
                        val completed = running?.batchesCompleted ?: 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AimMatrixButton(
                                text = if (completed > 0) "Syncing (#${completed + 1})..." else "Syncing Delta...",
                                onClick = {},
                                enabled = false,
                                icon = Icons.Default.Sync,
                                iconSize = 18.dp,
                                shape = RoundedCornerShape(14.dp),
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .weight(1.45f)
                                    .height(52.dp)
                            )
                            AimMatrixOutlinedButton(
                                text = "Cancel",
                                onClick = { viewModel.cancelSync() },
                                textColor = tokens.statusWarning,
                                border = BorderStroke(1.dp, tokens.statusWarning),
                                shape = RoundedCornerShape(14.dp),
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .weight(0.85f)
                                    .height(52.dp)
                            )
                        }
                    } else {
                        AimMatrixButton(
                            text = when {
                                !hasTelemetryPermissions -> "Grant Read Permissions & Sync"
                                uiState.config.manualDefaultSmsForRcs && !isHoldingDefaultSms -> "Sync Delta (With RCS Switch)"
                                else -> "Sync Delta Now"
                            },
                            onClick = {
                                if (!hasTelemetryPermissions) {
                                    permissionLauncher.launch(requiredPermissions)
                                } else {
                                    triggerSyncWithOptionalRcsPrompt()
                                }
                            },
                            enabled = !hasTelemetryPermissions || uiState.config.isReadyForSync,
                            icon = Icons.Default.Sync,
                            iconSize = 20.dp,
                            shape = RoundedCornerShape(14.dp),
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        )
                    }
                    val netLabel = if (uiState.config.requireUnmeteredWifi) "WI-FI ONLY" else "ANY NETWORK"
                    val periodicLabel = if (uiState.config.autoSyncEnabled) {
                        val interval = ScheduleDelayCalculator.formatIntervalLabel(uiState.config.syncIntervalMinutes)
                        val anchor = uiState.config.preferredSyncTimeHhMm.trim()
                        if (anchor.isNotBlank() && ScheduleDelayCalculator.parseTimeHhMm(anchor) != null) {
                            "EVERY $interval @ $anchor"
                        } else {
                            "EVERY $interval"
                        }
                    } else null
                    val instantLabel = if (uiState.config.instantSyncEnabled) {
                        "INSTANT (${uiState.config.instantSyncDebounceSeconds}s)"
                    } else null
                    val scheduleText = when {
                        instantLabel != null && periodicLabel != null -> "$instantLabel + $periodicLabel · $netLabel"
                        instantLabel != null -> "$instantLabel ON CALL/TEXT · $netLabel"
                        periodicLabel != null -> "SCHEDULE: $periodicLabel · $netLabel"
                        else -> "WORKMANAGER: MANUAL ONLY · ENABLE IN SCHEDULE TAB"
                    }
                    Text(
                        text = scheduleText,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = tokens.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0. Safety Reminder Banner if temporarily holding Default SMS Role
                if (isHoldingDefaultSms) {
                    AimGlassCard(
                        highlighted = true,
                        accentBorder = tokens.statusWarning
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = tokens.statusWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Temporary Default SMS Active",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = tokens.statusWarning
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Restricted RCS messages are unlocked for this sync. When finished, switch Default SMS App back to Google Messages.",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = tokens.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        AimMatrixOutlinedButton(
                            text = "Restore Google Messages as Default",
                            onClick = { RcsRoleHelper.openDefaultAppsSettings(context) },
                            textColor = tokens.statusWarning,
                            border = BorderStroke(1.dp, tokens.statusWarning),
                            shape = RoundedCornerShape(10.dp),
                            fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 1. Receiver & Device Isolation Spotlight Card
                val healthDotColor = when (uiState.healthState) {
                    is ReceiverHealthUiState.Online -> tokens.statusOnline
                    is ReceiverHealthUiState.Checking -> tokens.statusWarning
                    is ReceiverHealthUiState.Offline -> tokens.statusError
                    is ReceiverHealthUiState.Unchecked -> tokens.textMuted
                }
                val healthPillText = when (val h = uiState.healthState) {
                    is ReceiverHealthUiState.Online -> {
                        val via = if (h.endpointLabel.isNotBlank() && h.endpointLabel != "Primary") {
                            " · ${h.endpointLabel.uppercase()}"
                        } else ""
                        "ONLINE$via · ${h.latencyMs}ms"
                    }
                    is ReceiverHealthUiState.Checking -> "PINGING..."
                    is ReceiverHealthUiState.Offline -> "OFFLINE"
                    is ReceiverHealthUiState.Unchecked -> "STANDBY"
                }
                val deviceSlug = uiState.config.deviceId.trim()
                val deviceColor = when {
                    deviceSlug.isBlank() -> tokens.statusError
                    deviceSlug.startsWith("prod", ignoreCase = true) -> tokens.accent
                    else -> tokens.accentSecondary
                }

                AimGlassCard(highlighted = uiState.healthState is ReceiverHealthUiState.Online) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AimMonospacePill(
                            text = healthPillText,
                            accentColor = healthDotColor,
                            leadingDot = true,
                            pulsing = uiState.healthState is ReceiverHealthUiState.Online ||
                                uiState.healthState is ReceiverHealthUiState.Checking
                        )
                        AimMonospacePill(
                            text = deviceSlug.ifBlank { "UNSET DEVICE" },
                            accentColor = deviceColor
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.consoleBg)
                            .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            val activeEndpoint = uiState.config.activeEndpointDisplay()
                            val baseDestTag = when (uiState.config.destinationType) {
                                SyncDestinationType.AIM_HTTP -> if (uiState.config.secondaryServerUrl.isNotBlank()) "AIM HTTP + FAILOVER" else "AIM HTTP"
                                SyncDestinationType.WEBDAV -> "WEBDAV"
                                SyncDestinationType.S3 -> "S3 / R2 SIGV4"
                                SyncDestinationType.GOOGLE_DRIVE -> "GOOGLE DRIVE PKCE"
                                SyncDestinationType.DROPBOX -> "DROPBOX PKCE"
                                SyncDestinationType.ONEDRIVE -> "ONEDRIVE PKCE"
                            }
                            val destTag = if (uiState.config.encryptUploads) "$baseDestTag · AES-256" else baseDestTag
                            Text(
                                text = activeEndpoint.ifBlank { "http://<tailscale-or-lan>:8765  (open Settings)" },
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = if (activeEndpoint.isNotBlank()) tokens.textPrimary else tokens.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = when (val h = uiState.healthState) {
                                is ReceiverHealthUiState.Online -> "$destTag · ${h.service} v${h.version}"
                                is ReceiverHealthUiState.Offline -> h.reason
                                else -> "$destTag · SHA-256 Verified Delta Pipe"
                            }
                            Text(
                                text = subtitle,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = if (uiState.healthState is ReceiverHealthUiState.Offline) tokens.statusError else tokens.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!uiState.config.isReadyForSync) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = uiState.config.validationErrors().joinToString(" • "),
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = tokens.statusError
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AimMatrixOutlinedButton(
                            text = "Test Health",
                            onClick = { viewModel.testReceiverHealth() },
                            enabled = uiState.healthState !is ReceiverHealthUiState.Checking,
                            icon = Icons.Default.HealthAndSafety,
                            iconTint = tokens.accent,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        AimMatrixOutlinedButton(
                            text = "Configure",
                            onClick = onNavigateToSettings,
                            icon = Icons.Default.Settings,
                            iconTint = tokens.accentSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 2. 2x2 Stream Telemetry Horizon Grid
                AimSectionLabel(
                    text = "4-Stream Watermark Horizons",
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StreamMetricCard(
                        icon = Icons.Default.Sms,
                        title = "SMS",
                        horizon = formatEpochShort(uiState.watermarks.lastSmsTsMs),
                        badge = if (hasTelemetryPermissions) "READ_SMS · -5m" else "NEEDS PERM",
                        badgeColor = if (hasTelemetryPermissions) tokens.accent else tokens.statusWarning,
                        modifier = Modifier.weight(1f)
                    )
                    StreamMetricCard(
                        icon = Icons.Default.PermMedia,
                        title = "MMS MEDIA",
                        horizon = formatEpochShort(uiState.watermarks.lastMmsTsSec * 1000L),
                        badge = if (uiState.config.includeMmsMedia) {
                            "RAW · ${uiState.config.maxMmsMediaBatchBytes / (1024 * 1024)}MB CAP"
                        } else {
                            "TEXT ONLY"
                        },
                        badgeColor = tokens.accentSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StreamMetricCard(
                        icon = Icons.Default.Call,
                        title = "CALL LOGS",
                        horizon = formatEpochShort(uiState.watermarks.lastCallTsMs),
                        badge = if (hasTelemetryPermissions) "DEFEATS 2K CAP" else "NEEDS PERM",
                        badgeColor = if (hasTelemetryPermissions) tokens.accent else tokens.statusWarning,
                        modifier = Modifier.weight(1f)
                    )
                    val talkerBadge = when (uiState.talkerStorageStatus.mode) {
                        TalkerStorageMode.ALL_FILES_FAST_PATH -> "ALL FILES"
                        TalkerStorageMode.SAF_CUSTOM_FOLDER -> "SAF FOLDER"
                        TalkerStorageMode.NOT_GRANTED -> "NO STORAGE"
                    }
                    val talkerBadgeColor = when (uiState.talkerStorageStatus.mode) {
                        TalkerStorageMode.NOT_GRANTED -> tokens.statusWarning
                        else -> tokens.accentSecondary
                    }
                    val audioCardTitle = AudioSourceRegistry.formatDashboardTitle(
                        enabledIds = uiState.config.enabledAudioSources,
                        hasSafOverride = !uiState.config.talkerSafTreeUri.isNullOrBlank(),
                        includeAudio = uiState.config.includeTalkerAudio
                    )
                    StreamMetricCard(
                        icon = Icons.Default.GraphicEq,
                        title = audioCardTitle,
                        horizon = "${uiState.syncedAudioCount} synced · ${uiState.pendingAudioCount} q",
                        badge = talkerBadge,
                        badgeColor = talkerBadgeColor,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 3. Recessed Terminal Integrity & Sync Receipt Card
                AimGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = tokens.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "INTEGRITY TELEMETRY",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                letterSpacing = 0.8.sp,
                                color = tokens.textSecondary
                            )
                        }
                        AimMonospacePill(
                            text = "ZERO-DELETION",
                            accentColor = tokens.accent
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(tokens.consoleBg)
                            .border(1.dp, tokens.borderHairline, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        when (val state = uiState.syncState) {
                            is DeltaSyncUiState.Running -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AimStatusDot(color = tokens.accent, pulsing = true, sizeDp = 8)
                                        Text(
                                            text = state.stage,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = tokens.accent
                                        )
                                    }
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = tokens.accent,
                                        trackColor = tokens.borderHairline
                                    )
                                    Text(
                                        text = state.detail,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = tokens.textSecondary
                                    )
                                }
                            }

                            is DeltaSyncUiState.UpToDate -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDone,
                                        contentDescription = null,
                                        tint = tokens.statusOnline,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "All 4 streams are up to date",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.statusOnline
                                        )
                                        Text(
                                            text = "0 bytes uploaded · 0 files created on receiver",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = tokens.textMuted
                                        )
                                    }
                                }
                            }

                            is DeltaSyncUiState.Success -> {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = tokens.statusOnline,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (state.cancelledByOperator) {
                                                "PAUSED BY OPERATOR · ${state.batchesSent} BATCH(ES) COMMITTED"
                                            } else {
                                                "TWO-PHASE SHA-256 ACK VERIFIED"
                                            },
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = if (state.cancelledByOperator) tokens.statusWarning else tokens.statusOnline
                                        )
                                    }
                                    Text(
                                        text = "batches=${state.batchesSent}  size=${formatBytes(state.bytesSent)}\n" +
                                            "bundle=${state.bundleId}\n" +
                                            "sha256=${state.sha256Short}...\n" +
                                            "sms=${state.counts.sms}  mms=${state.counts.mms}(${state.counts.media} media)  calls=${state.counts.calls}  audio=${state.counts.audio}" +
                                            (if (state.hasMoreMms) "\n> More MMS chunks queued — tap Sync Delta Now to resume" else "") +
                                            (if (state.remainingAudioFiles > 0) "\n> ${state.remainingAudioFiles} audio files queued for next run" else ""),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        color = tokens.textPrimary
                                    )
                                }
                            }

                            is DeltaSyncUiState.Error -> {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Error,
                                            contentDescription = null,
                                            tint = tokens.statusError,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "SYNC PAUSED · WATERMARKS UNTOUCHED",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = tokens.statusError
                                        )
                                    }
                                    Text(
                                        text = state.message,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = tokens.statusError
                                    )
                                }
                            }

                            is DeltaSyncUiState.Idle -> {
                                val lastBundle = uiState.watermarks.lastBundleId
                                if (lastBundle != null) {
                                    Text(
                                        text = "last_bundle=$lastBundle\n" +
                                            "sha256=${uiState.watermarks.lastBundleSha256?.take(16) ?: "-"}...\n" +
                                            "bytes=${formatBytes(uiState.watermarks.lastBundleBytes)}  at=${uiState.watermarks.lastSyncAtIso ?: "-"}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        color = tokens.textSecondary
                                    )
                                } else {
                                    Text(
                                        text = "Ready for first delta sync. Staging ZIPs are deleted immediately after upload; handset originals are strictly read-only.",
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AimMatrixOutlinedButton(
                            text = if (uiState.historyCount > 0) "History (${uiState.historyCount})" else "Sync History",
                            onClick = onNavigateToHistory,
                            icon = Icons.Default.History,
                            iconTint = tokens.accentSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        AimMatrixOutlinedButton(
                            text = "Restore",
                            onClick = onNavigateToRestore,
                            icon = Icons.Default.Restore,
                            iconTint = tokens.accent,
                            border = BorderStroke(1.dp, tokens.accent.copy(alpha = 0.55f)),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showRcsRoleDialog) {
        AlertDialog(
            onDismissRequest = { showRcsRoleDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = "Unlock Restricted RCS Messages",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Android marks encrypted Google Messages RCS chats as Restricted so only the Default SMS App can read them.\n\n" +
                        "Tap Switch & Sync to temporarily allow A.I.M. Mobile Backup during this delta run. A reminder banner will appear immediately afterward so you can restore Google Messages in one tap.",
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Switch & Sync",
                    onClick = {
                        showRcsRoleDialog = false
                        val intent = RcsRoleHelper.createRequestDefaultSmsIntent(context)
                        if (intent != null) {
                            try {
                                roleSmsLauncher.launch(intent)
                            } catch (_: Exception) {
                                viewModel.syncDeltaNow()
                            }
                        } else {
                            viewModel.syncDeltaNow()
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Sync Without RCS",
                    onClick = {
                        showRcsRoleDialog = false
                        viewModel.syncDeltaNow()
                    }
                )
            }
        )
    }
}

@Composable
private fun StreamMetricCard(
    icon: ImageVector,
    title: String,
    horizon: String,
    badge: String,
    badgeColor: Color,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    AimGlassCard(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = title,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 0.6.sp,
                color = tokens.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = horizon,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = badge,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = badgeColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatEpochShort(epochMs: Long): String {
    if (epochMs <= 0L) return "Not synced"
    return SimpleDateFormat("MMM dd · HH:mm", Locale.getDefault()).format(Date(epochMs))
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

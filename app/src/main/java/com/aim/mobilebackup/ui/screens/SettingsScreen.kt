package com.aim.mobilebackup.ui.screens

import android.Manifest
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aim.mobilebackup.data.auth.OAuthCallbackHandler
import com.aim.mobilebackup.data.auth.OAuthPkceEngine
import com.aim.mobilebackup.data.auth.OAuthProvider
import com.aim.mobilebackup.data.extraction.AudioSourceInspection
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.extraction.TalkerAcrDiffPlanner
import com.aim.mobilebackup.data.extraction.TalkerAcrSyncEngine
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.DeviceIdValidator
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.PortableProfileCodec
import com.aim.mobilebackup.data.state.PortableProfileExportMode
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.data.sync.SovereignTransportSecurityPolicy
import com.aim.mobilebackup.rcs.RcsRoleHelper
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.aim.mobilebackup.ui.components.AimCoffeeSupportCard
import com.aim.mobilebackup.ui.components.AimGlassCard
import com.aim.mobilebackup.ui.components.AimInfoBubble
import com.aim.mobilebackup.ui.components.AimMatrixButton
import com.aim.mobilebackup.ui.components.AimMatrixChip
import com.aim.mobilebackup.ui.components.AimMatrixOutlinedButton
import com.aim.mobilebackup.ui.components.AimMonospacePill
import com.aim.mobilebackup.ui.components.AimSectionLabel
import com.aim.mobilebackup.ui.components.AimSovereignHeroCard
import com.aim.mobilebackup.ui.components.AimThemeSwatchGrid
import com.aim.mobilebackup.ui.theme.AimMatrixBackground
import com.aim.mobilebackup.ui.theme.AimMatrixScramble
import com.aim.mobilebackup.ui.theme.AimScrambleText
import com.aim.mobilebackup.ui.theme.AimUiTheme
import com.aim.mobilebackup.ui.theme.InterFontFamily
import com.aim.mobilebackup.ui.theme.JetBrainsMonoFamily
import com.aim.mobilebackup.ui.theme.LocalAimTokens
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick
import com.aim.mobilebackup.worker.BatteryOptimizationHelper
import com.aim.mobilebackup.worker.ScheduleDelayCalculator
import com.aim.mobilebackup.worker.SyncNotificationHelper
import com.aim.mobilebackup.worker.WorkManagerHelper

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
    onNavigateBack: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToGuide: () -> Unit,
    onNavigateToRestore: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val globalScrambleTick = LocalMatrixScrambleTick.current
    val configStore = remember { SyncConfigStore(context) }
    val watermarkStore = remember { configStore.createWatermarkStore() }
    val oauthTokenStore = remember { configStore.createOAuthTokenStore() }
    val talkerEngine = remember { TalkerAcrSyncEngine(context) }
    val coroutineScope = rememberCoroutineScope()

    var config by remember { mutableStateOf(configStore.loadConfig()) }
    var selectedTabIdx by remember { mutableIntStateOf(0) }
    var showToken by remember { mutableStateOf(false) }
    var showCfSecret by remember { mutableStateOf(false) }
    var showSecondarySecret by remember { mutableStateOf(false) }
    var showEncryptionPass by remember { mutableStateOf(false) }
    var isProbingTlsCert by remember { mutableStateOf(false) }
    var tlsProbeSummary by remember { mutableStateOf("") }
    val oauthRevision by OAuthCallbackHandler.authRevision.collectAsState()
    var showResetDialog by remember { mutableStateOf(false) }
    var showExportProfileDialog by remember { mutableStateOf(false) }
    var exportProfileMode by remember { mutableStateOf(PortableProfileExportMode.FLEET_TEMPLATE) }
    var exportProfilePassphrase by remember { mutableStateOf("") }
    var showExportProfilePass by remember { mutableStateOf(false) }
    var pendingImportProfileUri by remember { mutableStateOf<Uri?>(null) }
    var importProfilePassphrase by remember { mutableStateOf("") }
    var showImportProfilePass by remember { mutableStateOf(false) }
    var importRestoreSameDeviceState by remember { mutableStateOf(true) }
    var profileBusy by remember { mutableStateOf(false) }
    var storageStatus by remember {
        mutableStateOf(talkerEngine.inspectStorageStatus(config.talkerSafTreeUri, config.enabledAudioSources))
    }
    var audioSourceInspections by remember {
        mutableStateOf(talkerEngine.inspectAudioSources(config.enabledAudioSources))
    }
    var moreRecordersExpanded by remember { mutableStateOf(false) }
    var isBatteryExempt by remember { mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)) }
    var hasNotificationPermission by remember { mutableStateOf(SyncNotificationHelper.hasNotificationPermission(context)) }
    val presetIntervals = remember { setOf(15L, 60L, 180L, 360L, 1440L) }
    var customIntervalExpanded by remember { mutableStateOf(config.syncIntervalMinutes !in presetIntervals) }
    var customIntervalUnitIsHours by remember { mutableStateOf(config.syncIntervalMinutes >= 60L && config.syncIntervalMinutes % 60L == 0L) }
    var customIntervalInput by remember {
        mutableStateOf(
            if (config.syncIntervalMinutes >= 60L && config.syncIntervalMinutes % 60L == 0L) {
                (config.syncIntervalMinutes / 60L).toString()
            } else {
                config.syncIntervalMinutes.toString()
            }
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, config.talkerSafTreeUri, config.enabledAudioSources) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                storageStatus = talkerEngine.inspectStorageStatus(config.talkerSafTreeUri, config.enabledAudioSources)
                audioSourceInspections = talkerEngine.inspectAudioSources(config.enabledAudioSources)
                isBatteryExempt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
                hasNotificationPermission = SyncNotificationHelper.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || SyncNotificationHelper.hasNotificationPermission(context)
        if (!hasNotificationPermission) {
            Toast.makeText(
                context,
                "Enable Notifications in Android App Settings to receive failure alerts",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val batteryExemptionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isBatteryExempt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
    }

    fun persistConfig(updated: DeltaSyncConfig, rescheduleWorker: Boolean = false) {
        config = updated
        configStore.saveConfig(updated)
        storageStatus = talkerEngine.inspectStorageStatus(updated.talkerSafTreeUri, updated.enabledAudioSources)
        audioSourceInspections = talkerEngine.inspectAudioSources(updated.enabledAudioSources)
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
        storageStatus = talkerEngine.inspectStorageStatus(config.talkerSafTreeUri, config.enabledAudioSources)
        audioSourceInspections = talkerEngine.inspectAudioSources(config.enabledAudioSources)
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

    val createProfileDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destUri: Uri? ->
        if (destUri == null) return@rememberLauncherForActivityResult
        val pass = exportProfilePassphrase
        val mode = exportProfileMode
        exportProfilePassphrase = ""
        profileBusy = true
        coroutineScope.launch {
            val workDir = File(context.cacheDir, "aim_profile_work")
            val tempOut = File(workDir, "export_${System.currentTimeMillis()}.aimprofile")
            val exportRes = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = PortableProfileCodec.prepareExportPayload(
                        config = config,
                        mode = mode,
                        watermarkStore = watermarkStore,
                        oauthTokenStore = oauthTokenStore,
                        appVersion = com.aim.mobilebackup.AimBuildInfo.resolveVersionName(context)
                    )
                    PortableProfileCodec.exportEncryptedProfile(
                        payload = payload,
                        outputFile = tempOut,
                        passphrase = pass,
                        tempWorkDir = workDir
                    )
                    val outStream = context.contentResolver.openOutputStream(destUri)
                        ?: throw IllegalStateException("Unable to open output stream for .aimprofile")
                    outStream.use { os ->
                        tempOut.inputStream().use { input -> input.copyTo(os) }
                    }
                    payload.exportMode
                }.also {
                    if (tempOut.exists()) tempOut.delete()
                }
            }
            profileBusy = false
            exportRes.onSuccess { savedMode ->
                val modeMsg = if (savedMode == PortableProfileExportMode.FLEET_TEMPLATE) {
                    "Encrypted Fleet Template exported (Device ID stripped)"
                } else {
                    "Encrypted Same-Device Migration profile exported"
                }
                Toast.makeText(context, modeMsg, Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    "Profile export failed: ${err.message ?: err::class.java.simpleName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val openProfileDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { srcUri: Uri? ->
        if (srcUri != null) {
            importProfilePassphrase = ""
            importRestoreSameDeviceState = true
            pendingImportProfileUri = srcUri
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
                        AimScrambleText(
                            text = "SETTINGS",
                            triggerKey = "${currentTheme.key}:$globalScrambleTick",
                            color = tokens.textPrimary,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = 1.0.sp,
                            maxLines = 1,
                            softWrap = false,
                            stepIncrement = AimMatrixScramble.BUTTON_STEP
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            pulseGlobal()
                            onNavigateBack()
                        }) {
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
                        var tabPressNonce by remember { mutableIntStateOf(0) }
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
                                .clickable {
                                    selectedTabIdx = idx
                                    tabPressNonce++
                                    pulseGlobal()
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AimScrambleText(
                                text = tab.label,
                                triggerKey = tabPressNonce,
                                fontFamily = InterFontFamily,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                color = if (active) tokens.accent else tokens.textSecondary,
                                scrambleOnTap = false,
                                scrambleOnMount = false,
                                stepIncrement = AimMatrixScramble.BUTTON_STEP
                            )
                        }
                    }
                }

                // Tab Body — always resets scroll to top when switching Settings tabs
                val tabScrollState = rememberScrollState()
                LaunchedEffect(selectedTabIdx) {
                    tabScrollState.scrollTo(0)
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(tabScrollState)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (SettingsTab.entries[selectedTabIdx]) {
                        SettingsTab.RECEIVER -> {
                            AimSectionLabel("Sync Destination · Pluggable Core")
                            AimGlassCard {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            SyncDestinationType.AIM_HTTP to "A.I.M. API",
                                            SyncDestinationType.WEBDAV to "WebDAV",
                                            SyncDestinationType.S3 to "S3 / R2"
                                        ).forEach { (destType, label) ->
                                            DestinationSelectorPill(
                                                label = label,
                                                selected = config.destinationType == destType,
                                                onClick = {
                                                    persistConfig(
                                                        config.copy(destinationType = destType),
                                                        rescheduleWorker = true
                                                    )
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            SyncDestinationType.GOOGLE_DRIVE to "GDrive",
                                            SyncDestinationType.DROPBOX to "Dropbox",
                                            SyncDestinationType.ONEDRIVE to "OneDrive"
                                        ).forEach { (destType, label) ->
                                            DestinationSelectorPill(
                                                label = label,
                                                selected = config.destinationType == destType,
                                                onClick = {
                                                    persistConfig(
                                                        config.copy(destinationType = destType),
                                                        rescheduleWorker = true
                                                    )
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                when (config.destinationType) {
                                    SyncDestinationType.AIM_HTTP -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "LAN / Tailscale / Cloudflare Pipe",
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = tokens.textPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            AimInfoBubble(
                                                title = "Primary + Failover & Cloudflare 100 MB Cap",
                                                body = "Set Primary URL to your fast Home LAN (http://192.168.x.x:8765) and optional Failover URL to Tailscale or HTTPS Cloudflare Tunnel. When away from home, LAN fails over automatically after 4s.\n\nCloudflare Free/Pro caps uploads at 100 MB (HTTP 413), so use 40 MB MMS / 25-50 MB Audio caps in Streams."
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = "Streams binary delta ZIPs to POST /api/v1/delta with two-phase SHA-256 receipts, dual Bearer/Webhook headers, and optional automatic failover.",
                                            fontFamily = InterFontFamily,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        OutlinedTextField(
                                            value = config.serverUrl,
                                            onValueChange = { persistConfig(config.copy(serverUrl = it), rescheduleWorker = true) },
                                            label = { Text("Primary Receiver URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            placeholder = { Text("http://192.168.4.20:8765") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.secondaryServerUrl,
                                            onValueChange = { persistConfig(config.copy(secondaryServerUrl = it), rescheduleWorker = true) },
                                            label = { Text("Failover URL (Optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            placeholder = { Text("https://sync.yourdomain.com or http://100.x.y.z:8765") },
                                            supportingText = {
                                                Text(
                                                    text = "Optional off-site Tailscale or Cloudflare URL used automatically if Primary LAN is unreachable.",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 10.sp
                                                )
                                            },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.authToken,
                                            onValueChange = { persistConfig(config.copy(authToken = it), rescheduleWorker = true) },
                                            label = { Text("M2M Bearer / Webhook Token", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                                    }

                                    SyncDestinationType.WEBDAV -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "WebDAV (Nextcloud / Synology / NAS)",
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = tokens.textPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            AimInfoBubble(
                                                title = "Pure-OkHttp WebDAV Connector",
                                                body = "Creates <baseUrl>/<device_id>/ via MKCOL and streams delta ZIPs via PUT. Enter Username + App Password for Basic Auth, or leave Username blank to send a Bearer token."
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.webDavUrl,
                                            onValueChange = { persistConfig(config.copy(webDavUrl = it), rescheduleWorker = true) },
                                            label = { Text("WebDAV Folder URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            placeholder = { Text("https://cloud.example.com/remote.php/dav/files/user/aim") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.webDavUsername,
                                            onValueChange = { persistConfig(config.copy(webDavUsername = it), rescheduleWorker = true) },
                                            label = { Text("Username (Blank = Bearer)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.webDavPassword,
                                            onValueChange = { persistConfig(config.copy(webDavPassword = it), rescheduleWorker = true) },
                                            label = { Text("App Password / Token", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            singleLine = true,
                                            colors = inputColors,
                                            visualTransformation = if (showSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                Text(
                                                    text = if (showSecondarySecret) "HIDE" else "SHOW",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.sp,
                                                    color = tokens.accent,
                                                    modifier = Modifier
                                                        .clickable { showSecondarySecret = !showSecondarySecret }
                                                        .padding(horizontal = 12.dp)
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }

                                    SyncDestinationType.S3 -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "S3-Compatible (R2 / B2 / MinIO / AWS)",
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = tokens.textPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            AimInfoBubble(
                                                title = "Pure-OkHttp AWS SigV4 Storage",
                                                body = "Signs path-style PUT uploads with AWS4-HMAC-SHA256 using the exact delta ZIP SHA-256 digest (x-amz-content-sha256) for end-to-end cryptographic verification. Works with Cloudflare R2 (region=auto), Backblaze B2, MinIO, Wasabi, and AWS S3."
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.s3EndpointUrl,
                                            onValueChange = { persistConfig(config.copy(s3EndpointUrl = it), rescheduleWorker = true) },
                                            label = { Text("S3 Endpoint URL", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            placeholder = { Text("https://<acct>.r2.cloudflarestorage.com") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = config.s3Bucket,
                                                onValueChange = { persistConfig(config.copy(s3Bucket = it), rescheduleWorker = true) },
                                                label = { Text("Bucket", maxLines = 1) },
                                                placeholder = { Text("aim-backups") },
                                                singleLine = true,
                                                colors = inputColors,
                                                modifier = Modifier.weight(1.4f)
                                            )
                                            OutlinedTextField(
                                                value = config.s3Region,
                                                onValueChange = { persistConfig(config.copy(s3Region = it), rescheduleWorker = true) },
                                                label = { Text("Region", maxLines = 1) },
                                                placeholder = { Text("auto") },
                                                singleLine = true,
                                                colors = inputColors,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.s3AccessKeyId,
                                            onValueChange = { persistConfig(config.copy(s3AccessKeyId = it), rescheduleWorker = true) },
                                            label = { Text("Access Key ID", maxLines = 1) },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.s3SecretAccessKey,
                                            onValueChange = { persistConfig(config.copy(s3SecretAccessKey = it), rescheduleWorker = true) },
                                            label = { Text("Secret Access Key", maxLines = 1) },
                                            singleLine = true,
                                            colors = inputColors,
                                            visualTransformation = if (showSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                Text(
                                                    text = if (showSecondarySecret) "HIDE" else "SHOW",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.sp,
                                                    color = tokens.accent,
                                                    modifier = Modifier
                                                        .clickable { showSecondarySecret = !showSecondarySecret }
                                                        .padding(horizontal = 12.dp)
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.s3KeyPrefix,
                                            onValueChange = { persistConfig(config.copy(s3KeyPrefix = it), rescheduleWorker = true) },
                                            label = { Text("Key Prefix (Optional)", maxLines = 1) },
                                            placeholder = { Text("mobile-deltas/") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }

                                    SyncDestinationType.GOOGLE_DRIVE,
                                    SyncDestinationType.DROPBOX,
                                    SyncDestinationType.ONEDRIVE -> {
                                        val provider = when (config.destinationType) {
                                            SyncDestinationType.GOOGLE_DRIVE -> OAuthProvider.GOOGLE_DRIVE
                                            SyncDestinationType.DROPBOX -> OAuthProvider.DROPBOX
                                            else -> OAuthProvider.ONEDRIVE
                                        }
                                        val cachedToken = remember(provider, oauthRevision) {
                                            oauthTokenStore.getToken(provider)
                                        }
                                        val isSignedIn = cachedToken != null

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${provider.displayName} PKCE",
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = tokens.textPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            AimInfoBubble(
                                                title = "Pure-REST OAuth 2.0 PKCE (Zero Play Services)",
                                                body = "Connects directly via your system browser using RFC 7636 PKCE with zero Google Play Services SDKs. Register redirect URI ${OAuthPkceEngine.DEFAULT_REDIRECT_URI} in your provider OAuth app, paste your Client ID below, and tap Sign In."
                                            )
                                            AimMonospacePill(
                                                text = if (isSignedIn) "SIGNED IN" else "SIGNED OUT",
                                                accentColor = if (isSignedIn) tokens.statusOnline else tokens.statusWarning
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "Redirect URI: ${OAuthPkceEngine.DEFAULT_REDIRECT_URI}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 10.sp,
                                            color = tokens.textMuted
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.oauthClientId,
                                            onValueChange = { persistConfig(config.copy(oauthClientId = it), rescheduleWorker = true) },
                                            label = { Text("OAuth 2.0 Client ID", maxLines = 1) },
                                            placeholder = { Text("Paste your ${provider.displayName} Client ID") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        OutlinedTextField(
                                            value = config.cloudFolderName,
                                            onValueChange = { persistConfig(config.copy(cloudFolderName = it), rescheduleWorker = true) },
                                            label = { Text("Cloud Folder Name", maxLines = 1) },
                                            placeholder = { Text("AIM-Mobile-Backup") },
                                            singleLine = true,
                                            colors = inputColors,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            AimMatrixButton(
                                                text = if (isSignedIn) "Reconnect PKCE" else "Sign In (PKCE)",
                                                onClick = {
                                                    OAuthCallbackHandler.launchBrowserSignIn(
                                                        context = context,
                                                        provider = provider,
                                                        clientId = config.oauthClientId
                                                    )
                                                },
                                                enabled = config.oauthClientId.isNotBlank(),
                                                shape = RoundedCornerShape(10.dp),
                                                fontSize = 12.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (isSignedIn) {
                                                AimMatrixOutlinedButton(
                                                    text = "Sign Out",
                                                    onClick = {
                                                        oauthTokenStore.clearToken(provider)
                                                        Toast.makeText(context, "Signed out of ${provider.displayName}", Toast.LENGTH_SHORT).show()
                                                        persistConfig(config.copy(), rescheduleWorker = false)
                                                    },
                                                    textColor = tokens.statusError,
                                                    border = BorderStroke(1.dp, tokens.statusError.copy(alpha = 0.5f)),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                            } else {
                                                AimMatrixOutlinedButton(
                                                    text = "Copy URI",
                                                    onClick = {
                                                        copyToClipboard(
                                                            "OAuth Redirect URI",
                                                            OAuthPkceEngine.DEFAULT_REDIRECT_URI,
                                                            "Redirect URI copied"
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Optional Cloudflare Access Zero Trust Service Token (AIM HTTP & WebDAV)
                            if (config.destinationType == SyncDestinationType.AIM_HTTP ||
                                config.destinationType == SyncDestinationType.WEBDAV
                            ) {
                                AimSectionLabel("Cloudflare Access Zero Trust (Optional)")
                                AimGlassCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Service Token Headers",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Cloudflare Access Service Tokens",
                                            body = "If your Cloudflare Tunnel is protected by a Cloudflare Access Zero Trust policy, enter your Service Token here to transmit CF-Access-Client-Id and CF-Access-Client-Secret on every request."
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = config.cfAccessClientId,
                                        onValueChange = { persistConfig(config.copy(cfAccessClientId = it), rescheduleWorker = true) },
                                        label = { Text("CF-Access-Client-Id", maxLines = 1) },
                                        placeholder = { Text("xxxx.access (optional)") },
                                        singleLine = true,
                                        colors = inputColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedTextField(
                                        value = config.cfAccessClientSecret,
                                        onValueChange = { persistConfig(config.copy(cfAccessClientSecret = it), rescheduleWorker = true) },
                                        label = { Text("CF-Access-Client-Secret", maxLines = 1) },
                                        singleLine = true,
                                        colors = inputColors,
                                        visualTransformation = if (showCfSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            Text(
                                                text = if (showCfSecret) "HIDE" else "SHOW",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp,
                                                color = tokens.accent,
                                                modifier = Modifier
                                                    .clickable { showCfSecret = !showCfSecret }
                                                    .padding(horizontal = 12.dp)
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            // CIDR Cleartext Guard + Optional TOFU SHA-256 TLS Pinning (Self-Hosted Endpoints)
                            if (config.destinationType == SyncDestinationType.AIM_HTTP ||
                                config.destinationType == SyncDestinationType.WEBDAV ||
                                config.destinationType == SyncDestinationType.S3
                            ) {
                                val activeHttpsCandidate = when (config.destinationType) {
                                    SyncDestinationType.AIM_HTTP -> listOf(
                                        config.serverUrl.trim(),
                                        config.secondaryServerUrl.trim()
                                    ).firstOrNull { it.startsWith("https://", ignoreCase = true) }.orEmpty()
                                    SyncDestinationType.WEBDAV ->
                                        config.webDavUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
                                    SyncDestinationType.S3 ->
                                        config.s3EndpointUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
                                    else -> ""
                                }
                                val pinNormalized = SovereignTransportSecurityPolicy.normalizeSpkiPinOrNull(config.tlsPinnedSpkiSha256)
                                val pinInvalid = config.tlsPinnedSpkiSha256.isNotBlank() && pinNormalized == null

                                AimSectionLabel("Transport Security & TLS Pinning")
                                AimGlassCard(highlighted = config.tlsPinnedSpkiSha256.isNotBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "CIDR Guard & TOFU Pinning",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        AimInfoBubble(
                                            title = "CIDR Cleartext Guard & TOFU TLS Pinning",
                                            body = "Public WAN http:// URLs (and HTTPS -> HTTP redirect downgrades) are blocked automatically before opening a socket, while RFC-1918 LAN and Tailscale 100.64.0.0/10 mesh links remain open.\n\nIf you run self-signed HTTPS on Caddy, Nginx, Synology, or MinIO, tap Fetch & Pin Cert (TOFU) to cryptographically pin your server's SPKI SHA-256 public key without installing custom root CAs."
                                        )
                                        AimMonospacePill(
                                            text = if (config.tlsPinnedSpkiSha256.isNotBlank()) "PINNED" else "CIDR GUARD",
                                            accentColor = if (config.tlsPinnedSpkiSha256.isNotBlank()) tokens.accent else tokens.statusOnline
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Blocks public WAN cleartext HTTP automatically. Optional SPKI SHA-256 pin locks HTTPS (including self-signed certs) against MITM.",
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    OutlinedTextField(
                                        value = config.tlsPinnedSpkiSha256,
                                        onValueChange = {
                                            tlsProbeSummary = ""
                                            persistConfig(config.copy(tlsPinnedSpkiSha256 = it), rescheduleWorker = true)
                                        },
                                        label = { Text("Pinned TLS Key (Optional)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("sha256/BASE64... (blank = OS CA store)") },
                                        isError = pinInvalid,
                                        supportingText = {
                                            val helperText = when {
                                                pinInvalid -> "Expected sha256/<base64> or 64-char SHA-256 hex fingerprint."
                                                tlsProbeSummary.isNotBlank() -> tlsProbeSummary
                                                activeHttpsCandidate.isNotBlank() -> "Ready to probe $activeHttpsCandidate"
                                                else -> "Enter an https:// endpoint URL above to use 1-tap TOFU certificate pinning."
                                            }
                                            Text(
                                                text = helperText,
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 10.sp
                                            )
                                        },
                                        singleLine = true,
                                        colors = inputColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AimMatrixButton(
                                            text = if (isProbingTlsCert) "Probing TLS..." else "Fetch & Pin Cert (TOFU)",
                                            onClick = {
                                                if (activeHttpsCandidate.isBlank() || isProbingTlsCert) return@AimMatrixButton
                                                isProbingTlsCert = true
                                                coroutineScope.launch {
                                                    val probeRes = withContext(Dispatchers.IO) {
                                                        SovereignTransportSecurityPolicy.probeServerTlsCertificate(activeHttpsCandidate)
                                                    }
                                                    isProbingTlsCert = false
                                                    probeRes.onSuccess { certInfo ->
                                                        persistConfig(
                                                            config.copy(tlsPinnedSpkiSha256 = certInfo.spkiPin),
                                                            rescheduleWorker = true
                                                        )
                                                        val subj = certInfo.subjectDn.ifBlank { "leaf cert" }
                                                        tlsProbeSummary = "Pinned $subj (expires ${certInfo.notAfterIso.ifBlank { "n/a" }})"
                                                        Toast.makeText(
                                                            context,
                                                            "Pinned server TLS key (${certInfo.spkiPin.take(19)}...)",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }.onFailure { err ->
                                                        tlsProbeSummary = "TLS probe failed: ${err.message ?: err::class.java.simpleName}"
                                                        Toast.makeText(
                                                            context,
                                                            tlsProbeSummary,
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            },
                                            enabled = activeHttpsCandidate.isNotBlank() && !isProbingTlsCert,
                                            shape = RoundedCornerShape(10.dp),
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (config.tlsPinnedSpkiSha256.isNotBlank()) {
                                            AimMatrixOutlinedButton(
                                                text = "Clear Pin",
                                                onClick = {
                                                    tlsProbeSummary = ""
                                                    persistConfig(config.copy(tlsPinnedSpkiSha256 = ""), rescheduleWorker = true)
                                                },
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Optional Client-Side AES-256-GCM Envelope Encryption (Recommended for Consumer Clouds)
                            AimSectionLabel("Client-Side Encryption (Optional)")
                            AimGlassCard(highlighted = config.encryptUploads) {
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
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = if (config.encryptUploads) tokens.accent else tokens.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "AES-256-GCM",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Client-Side AES-256-GCM Encryption",
                                        body = "Encrypts each delta ZIP locally into a .zip.aimenc envelope (PBKDF2-HMAC-SHA256 + AES-256-GCM) before uploading. Recommended ON for third-party clouds (Google Drive, Dropbox, OneDrive) and OFF for trusted LAN/Tailscale aim-calendar receivers."
                                    )
                                    AimMonospacePill(
                                        text = if (config.encryptUploads) "AES-256" else "RAW ZIP",
                                        accentColor = if (config.encryptUploads) tokens.accent else tokens.textMuted
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                SettingsToggleRow(
                                    title = "Encrypt Uploads Before Shipping",
                                    subtitle = "Keep OFF for self-hosted aim-calendar ingestion; enable for untrusted consumer clouds.",
                                    checked = config.encryptUploads,
                                    switchColors = switchColors,
                                    onCheckedChange = { persistConfig(config.copy(encryptUploads = it), rescheduleWorker = true) }
                                )
                                if (config.encryptUploads) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    val passTooShort = config.encryptionPassphrase.length < 8
                                    OutlinedTextField(
                                        value = config.encryptionPassphrase,
                                        onValueChange = { persistConfig(config.copy(encryptionPassphrase = it), rescheduleWorker = true) },
                                        label = { Text("Encryption Passphrase (8+ chars)", maxLines = 1) },
                                        isError = passTooShort,
                                        supportingText = {
                                            Text(
                                                text = if (passTooShort) {
                                                    "Minimum 8 characters required. Store this passphrase safely — it cannot be recovered."
                                                } else {
                                                    "Uploads will be saved as <bundle_id>.zip.aimenc (AIMENC1 authenticated format)."
                                                },
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 10.sp
                                            )
                                        },
                                        singleLine = true,
                                        colors = inputColors,
                                        visualTransformation = if (showEncryptionPass) VisualTransformation.None else PasswordVisualTransformation(),
                                        trailingIcon = {
                                            Text(
                                                text = if (showEncryptionPass) "HIDE" else "SHOW",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp,
                                                color = tokens.accent,
                                                modifier = Modifier
                                                    .clickable { showEncryptionPass = !showEncryptionPass }
                                                    .padding(horizontal = 12.dp)
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            // Shared Mandatory Device Isolation Card
                            AimSectionLabel("Device Isolation (Mandatory)")
                            AimGlassCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Device Isolation Slug",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = tokens.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    AimInfoBubble(
                                        title = "Device Isolation (X-AIM-Device-ID)",
                                        body = "Routes every delta bundle into a dedicated per-device folder across AIM HTTP, WebDAV, and S3. Always use a staging slug like dev-phone during testing so production Daily Notes stay untouched."
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = config.deviceId,
                                    onValueChange = { persistConfig(config.copy(deviceId = it), rescheduleWorker = true) },
                                    label = { Text("Device ID (X-AIM-Device-ID)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    placeholder = { Text("dev-phone or prod-primary") },
                                    isError = config.deviceId.isNotBlank() && !deviceIdValid,
                                    supportingText = {
                                        val slug = config.deviceId.trim()
                                        val pathHint = when (config.destinationType) {
                                            SyncDestinationType.AIM_HTTP -> "Staging path: conversations/delta_inbox/$slug/"
                                            SyncDestinationType.WEBDAV -> "WebDAV folder: <base>/$slug/<bundle>.zip"
                                            SyncDestinationType.S3 -> "S3 key: ${config.s3KeyPrefix.trim().trim('/').let { if (it.isBlank()) "" else "$it/" }}$slug/<bundle>.zip"
                                            SyncDestinationType.GOOGLE_DRIVE -> "Drive folder: ${config.cloudFolderName.ifBlank { "AIM-Mobile-Backup" }}/$slug/"
                                            SyncDestinationType.DROPBOX -> "Dropbox path: /${config.cloudFolderName.ifBlank { "AIM-Mobile-Backup" }}/$slug/"
                                            SyncDestinationType.ONEDRIVE -> "OneDrive AppFolder: ${config.cloudFolderName.ifBlank { "AIM-Mobile-Backup" }}/$slug/"
                                        }
                                        Text(
                                            text = if (deviceIdValid) {
                                                pathHint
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
                                            text = "Restricted RCS",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Why Restricted RCS Needs Unlocking",
                                        body = "Android 14/15 hides encrypted 1-on-1 Google Messages RCS rows from non-default SMS apps. Use Option A for manual no-PC switching or Option B (1-time ADB appops) for silent background RCS sync."
                                    )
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
                                AimMatrixOutlinedButton(
                                    text = "Copy ADB Command",
                                    onClick = {
                                        copyToClipboard(
                                            "ADB Restricted RCS Command",
                                            RcsRoleHelper.ADB_UNLOCK_COMMAND,
                                            "ADB command copied to clipboard"
                                        )
                                    },
                                    icon = Icons.Default.ContentCopy,
                                    iconSize = 15.dp,
                                    iconTint = tokens.accentSecondary,
                                    modifier = Modifier.fillMaxWidth()
                                )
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Messages & Calls Baseline Cutoff",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                        color = tokens.textSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    AimInfoBubble(
                                        title = "Messages & Calls Cutoff Date",
                                        body = "Skips SMS, MMS, and Call Logs older than YYYY-MM-DD on your first sync. Useful when closing a recent gap without re-uploading years of archived history."
                                    )
                                }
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
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Max MMS Media per Delta ZIP",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "MMS Media Chunk Cap",
                                            body = "Splits large MMS photo/video histories across sequential SHA-256 ACKed bundles. Use 40 MB behind Cloudflare Tunnel (100 MB edge limit) or 80-120 MB on direct Home LAN / Tailscale."
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(40L, 80L, 120L).forEach { mb ->
                                            val bytes = mb * 1024L * 1024L
                                            AimMatrixChip(
                                                label = "$mb MB",
                                                selected = config.maxMmsMediaBatchBytes == bytes,
                                                onClick = { persistConfig(config.copy(maxMmsMediaBatchBytes = bytes)) }
                                            )
                                        }
                                    }
                                }
                            }

                            // 3. Stream 4: Universal Call & Voice Audio Source Hub
                            AimSectionLabel("Stream 4 · Call & Voice Audio")
                            AimGlassCard(highlighted = config.includeTalkerAudio) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = if (config.includeTalkerAudio) tokens.accent else tokens.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Call & Voice Audio",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Universal Call & Voice Recorder Hub",
                                        body = "Strictly read-only sync from whichever recorder(s) you enable below. Switching from Talker ACR or Cube ACR to A.I.M. Recorder is seamless — synced_audio_manifest.json tracks every previously uploaded file across all sources so nothing duplicates or gets lost."
                                    )
                                    Switch(
                                        checked = config.includeTalkerAudio,
                                        colors = switchColors,
                                        onCheckedChange = {
                                            pulseGlobal()
                                            persistConfig(config.copy(includeTalkerAudio = it))
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Strictly read-only sync from selected recorders.",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )

                                if (config.includeTalkerAudio) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AimMatrixButton(
                                            text = if (talkerEngine.hasAllFilesAccess()) "All Files OK" else "Grant All Files",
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
                                            shape = RoundedCornerShape(10.dp),
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimMatrixOutlinedButton(
                                            text = "Custom SAF",
                                            onClick = {
                                                try {
                                                    safFolderLauncher.launch(null)
                                                } catch (e: Exception) {
                                                    DiagnosticLog.recordError("Settings", "SAF folder picker failed", e)
                                                    Toast.makeText(context, "Unable to open folder picker", Toast.LENGTH_LONG).show()
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    if (!config.talkerSafTreeUri.isNullOrBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tokens.consoleBg)
                                                .border(1.dp, tokens.accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                                .padding(12.dp)
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = storageStatus.resolvedPathLabel,
                                                        fontFamily = InterFontFamily,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 13.sp,
                                                        color = tokens.textPrimary,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    AimMonospacePill(
                                                        text = "SAF OVERRIDE",
                                                        accentColor = tokens.accent
                                                    )
                                                }
                                                AimMatrixOutlinedButton(
                                                    text = "Switch Back to Built-In Recorders",
                                                    onClick = { persistConfig(config.copy(talkerSafTreeUri = null)) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    } else {
                                        val detectedSources = audioSourceInspections.filter { it.isDetected }
                                        val otherSources = audioSourceInspections.filterNot { it.isDetected }
                                        val hasAllFiles = talkerEngine.hasAllFilesAccess()

                                        fun toggleSource(sourceId: String, checked: Boolean) {
                                            val updatedSet = config.enabledAudioSources.toMutableSet()
                                            if (checked) updatedSet.add(sourceId) else updatedSet.remove(sourceId)
                                            persistConfig(
                                                config.copy(
                                                    enabledAudioSources = AudioSourceRegistry.normalizeEnabledIds(updatedSet)
                                                )
                                            )
                                        }

                                        if (!hasAllFiles) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tokens.consoleBg)
                                                    .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                                    .padding(10.dp)
                                            ) {
                                                Text(
                                                    text = "Grant All Files access above to auto-detect installed recorders, or pick a Custom SAF folder.",
                                                    fontFamily = InterFontFamily,
                                                    fontSize = 12.sp,
                                                    color = tokens.textSecondary
                                                )
                                            }
                                        } else if (detectedSources.isNotEmpty()) {
                                            Text(
                                                text = "DETECTED ON DEVICE",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 10.sp,
                                                letterSpacing = 0.8.sp,
                                                color = tokens.accent
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                detectedSources.forEach { inspection ->
                                                    AudioSourceRow(
                                                        inspection = inspection,
                                                        switchColors = switchColors,
                                                        onToggle = { checked -> toggleSource(inspection.profile.id, checked) }
                                                    )
                                                }
                                            }
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tokens.consoleBg)
                                                    .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                                    .padding(10.dp)
                                            ) {
                                                Text(
                                                    text = "No default recorder folders found yet. Pre-enable a recorder below or choose Custom SAF.",
                                                    fontFamily = InterFontFamily,
                                                    fontSize = 12.sp,
                                                    color = tokens.textSecondary
                                                )
                                            }
                                        }

                                        if (otherSources.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            val enabledOtherCount = otherSources.count { it.isEnabled }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tokens.input)
                                                    .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                                    .clickable {
                                                    pulseGlobal()
                                                    moreRecordersExpanded = !moreRecordersExpanded
                                                }
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "More Supported Recorders (${otherSources.size})",
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 12.sp,
                                                    color = tokens.textSecondary,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (enabledOtherCount > 0) {
                                                    AimMonospacePill(
                                                        text = "$enabledOtherCount ON",
                                                        accentColor = tokens.accent
                                                    )
                                                }
                                                Icon(
                                                    imageVector = if (moreRecordersExpanded) {
                                                        Icons.Default.ExpandLess
                                                    } else {
                                                        Icons.Default.ExpandMore
                                                    },
                                                    contentDescription = null,
                                                    tint = tokens.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }

                                            if (moreRecordersExpanded) {
                                                Spacer(modifier = Modifier.height(8.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    otherSources.forEach { inspection ->
                                                        AudioSourceRow(
                                                            inspection = inspection,
                                                            switchColors = switchColors,
                                                            onToggle = { checked -> toggleSource(inspection.profile.id, checked) }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))
                                    HorizontalDivider(color = tokens.borderHairline)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Audio Baseline Cutoff",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Audio Baseline Cutoff",
                                            body = "Prevents flooding the receiver with 15,000+ historical recordings already diarized on aim-calendar. Files are never deleted from your phone."
                                        )
                                    }
                                    OutlinedTextField(
                                        value = config.audioBaselineCutoffDate,
                                        onValueChange = { persistConfig(config.copy(audioBaselineCutoffDate = it)) },
                                        label = { Text("Audio Cutoff (YYYY-MM-DD)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("e.g. 2026-11-09") },
                                        isError = !audioCutoffValid,
                                        supportingText = {
                                            Text(
                                                text = if (audioCutoffValid) {
                                                    "Skips older historical recordings already archived (prevents 15k+ file flood)."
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
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Max Audio Batch Size per ZIP",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Audio Batch Cap",
                                            body = "Bounds each delta ZIP's call audio payload. Choose 25 MB or 50 MB when uploading through Cloudflare Tunnel's 100 MB body limit; 100 MB is safe on direct Home LAN or Tailscale."
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(25L, 50L, 100L).forEach { mb ->
                                            val bytes = mb * 1024L * 1024L
                                            AimMatrixChip(
                                                label = "$mb MB",
                                                selected = config.maxAudioBatchBytes == bytes,
                                                onClick = { persistConfig(config.copy(maxAudioBatchBytes = bytes)) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SettingsTab.SCHEDULE -> {
                            // 1. Instant Event-Driven Auto-Upload (New Call or Text)
                            AimSectionLabel("Instant Event-Driven Auto-Upload")
                            AimGlassCard(highlighted = config.instantSyncEnabled) {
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
                                            imageVector = Icons.Default.Bolt,
                                            contentDescription = null,
                                            tint = if (config.instantSyncEnabled) tokens.accent else tokens.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Instant Auto-Sync",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Instant Event-Driven Sync",
                                        body = "Uses Android's native WorkManager ContentUriTrigger to watch SMS, MMS/RCS, and Call Logs with zero background polling drain. Survives reboots and auto-re-arms after every upload. Sibling A.I.M. Recorder also triggers instant sync automatically when a recording finalizes."
                                    )
                                    AimMonospacePill(
                                        text = if (config.instantSyncEnabled && config.isReadyForSync) "ARMED" else "OFF",
                                        accentColor = if (config.instantSyncEnabled && config.isReadyForSync) tokens.accent else tokens.textMuted,
                                        leadingDot = config.instantSyncEnabled && config.isReadyForSync
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                SettingsToggleRow(
                                    title = "Upload on New Call or Text",
                                    subtitle = if (config.isReadyForSync) {
                                        "Automatically ships a delta ZIP moments after an SMS, MMS/RCS, or phone call completes."
                                    } else {
                                        "Configure Receiver URL, Token, and Device ID in the Receiver tab first."
                                    },
                                    checked = config.instantSyncEnabled,
                                    enabled = config.isReadyForSync,
                                    switchColors = switchColors,
                                    onCheckedChange = {
                                        persistConfig(config.copy(instantSyncEnabled = it), rescheduleWorker = true)
                                    }
                                )
                                if (config.instantSyncEnabled) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    HorizontalDivider(color = tokens.borderHairline)
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Settle Debounce Delay",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Why a Short Debounce Helps",
                                            body = "Waits briefly after a call or text so TalkerACR can finish writing the .amr/.props recording and rapid text bursts coalesce into a single clean ZIP. 30s is recommended."
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(15L to "15s", 30L to "30s", 60L to "60s").forEach { (sec, label) ->
                                            AimMatrixChip(
                                                label = label,
                                                selected = config.instantSyncDebounceSeconds == sec,
                                                onClick = {
                                                    persistConfig(
                                                        config.copy(instantSyncDebounceSeconds = sec),
                                                        rescheduleWorker = true
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            // 2. Custom Periodic Schedule
                            AimSectionLabel("Custom Periodic Schedule")
                            AimGlassCard {
                                SettingsToggleRow(
                                    title = "Periodic Background Delta Sync",
                                    subtitle = if (config.isReadyForSync) {
                                        "Scheduled catch-up sweep (${ScheduleDelayCalculator.formatIntervalLabel(config.syncIntervalMinutes)}). Idle runs upload 0 bytes."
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
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Sync Interval (${ScheduleDelayCalculator.formatIntervalLabel(config.syncIntervalMinutes)})",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Custom Periodic Interval",
                                            body = "Pick a preset or choose Custom to enter any interval in minutes or hours (Android WorkManager requires at least 15 minutes)."
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(15L to "15m", 60L to "1h", 180L to "3h").forEach { (mins, label) ->
                                            AimMatrixChip(
                                                label = label,
                                                selected = !customIntervalExpanded && config.syncIntervalMinutes == mins,
                                                onClick = {
                                                    customIntervalExpanded = false
                                                    persistConfig(config.copy(syncIntervalMinutes = mins), rescheduleWorker = true)
                                                }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(360L to "6h", 1440L to "24h").forEach { (mins, label) ->
                                            AimMatrixChip(
                                                label = label,
                                                selected = !customIntervalExpanded && config.syncIntervalMinutes == mins,
                                                onClick = {
                                                    customIntervalExpanded = false
                                                    persistConfig(config.copy(syncIntervalMinutes = mins), rescheduleWorker = true)
                                                }
                                            )
                                        }
                                        AimMatrixChip(
                                            label = "Custom",
                                            selected = customIntervalExpanded || config.syncIntervalMinutes !in presetIntervals,
                                            onClick = { customIntervalExpanded = true }
                                        )
                                    }

                                    if (customIntervalExpanded || config.syncIntervalMinutes !in presetIntervals) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        val parsedNum = customIntervalInput.trim().toLongOrNull()
                                        val candidateMins = parsedNum?.let { if (customIntervalUnitIsHours) it * 60L else it }
                                        val customValid = candidateMins != null &&
                                            candidateMins >= DeltaSyncConfig.MIN_SYNC_INTERVAL_MINUTES &&
                                            candidateMins <= DeltaSyncConfig.MAX_SYNC_INTERVAL_MINUTES

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = customIntervalInput,
                                                onValueChange = { raw ->
                                                    customIntervalInput = raw.filter { it.isDigit() }.take(5)
                                                },
                                                label = { Text("Every", maxLines = 1) },
                                                singleLine = true,
                                                isError = customIntervalInput.isNotBlank() && !customValid,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                colors = inputColors,
                                                modifier = Modifier.weight(1f)
                                            )
                                            AimMatrixChip(
                                                label = "Min",
                                                selected = !customIntervalUnitIsHours,
                                                onClick = { customIntervalUnitIsHours = false }
                                            )
                                            AimMatrixChip(
                                                label = "Hrs",
                                                selected = customIntervalUnitIsHours,
                                                onClick = { customIntervalUnitIsHours = true }
                                            )
                                            AimMatrixButton(
                                                text = "Set",
                                                onClick = {
                                                    if (candidateMins != null) {
                                                        persistConfig(
                                                            config.copy(syncIntervalMinutes = candidateMins),
                                                            rescheduleWorker = true
                                                        )
                                                        Toast.makeText(
                                                            context,
                                                            "Custom interval set to ${ScheduleDelayCalculator.formatIntervalLabel(candidateMins)}",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                },
                                                enabled = customValid,
                                                shape = RoundedCornerShape(10.dp),
                                                fontSize = 12.sp
                                            )
                                        }
                                        if (customIntervalInput.isNotBlank() && !customValid) {
                                            Text(
                                                text = "Enter between 15 min and 7 days (168 hrs).",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.sp,
                                                color = tokens.statusError
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))
                                    val preferredTimeValid = config.preferredSyncTimeHhMm.isBlank() ||
                                        ScheduleDelayCalculator.parseTimeHhMm(config.preferredSyncTimeHhMm) != null
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Preferred Start Time (Optional)",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimInfoBubble(
                                            title = "Preferred Start / Daily Clock Time",
                                            body = "Optional 24-hour local time (HH:mm, e.g. 22:30 for nightly backups or 08:00 anchor). Aligns WorkManager's initial run delay to that clock time. Leave blank to start immediately."
                                        )
                                    }
                                    OutlinedTextField(
                                        value = config.preferredSyncTimeHhMm,
                                        onValueChange = { next ->
                                            val validOrBlank = next.isBlank() || ScheduleDelayCalculator.parseTimeHhMm(next) != null
                                            persistConfig(
                                                config.copy(preferredSyncTimeHhMm = next),
                                                rescheduleWorker = validOrBlank
                                            )
                                        },
                                        label = { Text("Start Time (HH:mm, 24h)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        placeholder = { Text("e.g. 22:30 (optional)") },
                                        isError = !preferredTimeValid,
                                        supportingText = {
                                            Text(
                                                text = when {
                                                    !preferredTimeValid -> "Use 24-hour HH:mm format (e.g. 08:00 or 22:30)."
                                                    config.preferredSyncTimeHhMm.isNotBlank() ->
                                                        "Aligned to ${config.preferredSyncTimeHhMm.trim()} local clock."
                                                    else -> "Blank = run on interval immediately without clock alignment."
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

                            // 3. Shared Network & Power Constraints (applies to Instant + Periodic)
                            if (config.autoSyncEnabled || config.instantSyncEnabled) {
                                AimSectionLabel("Network & Power Constraints")
                                AimGlassCard {
                                    SettingsToggleRow(
                                        title = "Require Unmetered Wi-Fi",
                                        subtitle = "Disable to allow Tailscale or Cloudflare instant/periodic sync over cellular.",
                                        checked = config.requireUnmeteredWifi,
                                        switchColors = switchColors,
                                        infoTitle = "Unmetered Wi-Fi Constraint",
                                        infoBody = "Applies to both Instant Auto-Upload and Periodic Schedule. Turn OFF if you want calls/texts to upload immediately over cellular via Tailscale or Cloudflare Tunnel.",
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
                                        subtitle = "Only run background sync while plugged in.",
                                        checked = config.requireCharging,
                                        switchColors = switchColors,
                                        onCheckedChange = {
                                            persistConfig(config.copy(requireCharging = it), rescheduleWorker = true)
                                        }
                                    )
                                }
                            }

                            AimSectionLabel("Background Reliability Guardrails")
                            AimGlassCard(
                                accentBorder = if (!isBatteryExempt) tokens.statusWarning.copy(alpha = 0.45f) else null
                            ) {
                                // 1-Tap Samsung / Android Battery Optimization Check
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
                                            imageVector = Icons.Default.BatteryChargingFull,
                                            contentDescription = null,
                                            tint = if (isBatteryExempt) tokens.statusOnline else tokens.statusWarning,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Battery Optimization",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Samsung One UI & Android Doze",
                                        body = "Samsung One UI Deep Sleep can silently freeze WorkManager background syncs. Granting Unrestricted battery exemption keeps scheduled deltas running reliably with 0-byte idle overhead."
                                    )
                                    AimMonospacePill(
                                        text = if (isBatteryExempt) "EXEMPT" else "OPTIMIZED",
                                        accentColor = if (isBatteryExempt) tokens.statusOnline else tokens.statusWarning
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (isBatteryExempt) {
                                        "Unrestricted background execution is active. Samsung Deep Sleep will not stall scheduled syncs."
                                    } else {
                                        "Android battery optimization is active and may defer scheduled WorkManager syncs on Samsung One UI."
                                    },
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                                if (!isBatteryExempt) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    AimMatrixButton(
                                        text = "Disable Battery Optimization (1-Tap)",
                                        onClick = {
                                            try {
                                                batteryExemptionLauncher.launch(
                                                    BatteryOptimizationHelper.createRequestExemptionIntent(context)
                                                )
                                            } catch (e: Exception) {
                                                DiagnosticLog.recordError("Settings", "Direct battery exemption intent failed", e)
                                                try {
                                                    batteryExemptionLauncher.launch(
                                                        BatteryOptimizationHelper.createBatterySettingsFallbackIntent()
                                                    )
                                                } catch (e2: Exception) {
                                                    DiagnosticLog.recordError("Settings", "Fallback battery settings failed", e2)
                                                    Toast.makeText(
                                                        context,
                                                        "Open Android Settings -> Apps -> A.I.M. Mobile Backup -> Battery -> Unrestricted",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        fontSize = 12.sp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                HorizontalDivider(color = tokens.borderHairline)
                                Spacer(modifier = Modifier.height(12.dp))

                                // Failure Alert Notification Permission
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
                                            imageVector = Icons.Default.NotificationsActive,
                                            contentDescription = null,
                                            tint = if (hasNotificationPermission) tokens.statusOnline else tokens.statusWarning,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Failure Alert Notifications",
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AimInfoBubble(
                                        title = "Silent-Success Failure Alerts",
                                        body = "A.I.M. Mobile Backup never spams success notifications. It posts a local alert ONLY when a scheduled background sync fails (such as offline receiver or HTTP 401/413/500) and clears it once a sync succeeds."
                                    )
                                    AimMonospacePill(
                                        text = if (hasNotificationPermission) "READY" else "MUTED",
                                        accentColor = if (hasNotificationPermission) tokens.statusOnline else tokens.statusWarning
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (hasNotificationPermission) {
                                        "Alerts will fire only if a scheduled WorkManager sync fails and auto-clear on recovery."
                                    } else {
                                        "Grant notification access so silent background failures (offline host, HTTP 401/413/500) alert you immediately."
                                    },
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                                if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    AimMatrixOutlinedButton(
                                        text = "Enable Failure Alert Notifications",
                                        onClick = {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        SettingsTab.SYSTEM -> {
                            fun openExternalUrl(url: String) {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: Exception) {
                                    Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
                                }
                            }

                            // 0. Signature A.I.M. Sovereign Hero Banner
                            AimSovereignHeroCard(
                                badgeText = "100% OPEN SOURCE · ZERO PAYWALLS",
                                subtitle = "Sovereign 4-stream Android delta backup — zero ads, zero Play Services, zero subscriptions.",
                                triggerKey = currentTheme.key
                            )

                            // 1. Appearance — 6 Canonical A.I.M. Color Schemes (aim-grammar / aim-connect unified)
                            AimSectionLabel("Appearance · 6 A.I.M. Color Schemes")
                            AimGlassCard {
                                AimThemeSwatchGrid(
                                    selectedTheme = currentTheme,
                                    onSelect = { nextTheme ->
                                        persistConfig(config.copy(uiTheme = nextTheme.key))
                                        onThemeChanged(nextTheme)
                                    }
                                )
                            }

                            // 2. Sovereign Restore, User Guide & Audit Ledger
                            AimSectionLabel("Restore · Handbook · Ledger")
                            AimGlassCard {
                                AimMatrixButton(
                                    text = "Sovereign Restore Engine",
                                    onClick = onNavigateToRestore,
                                    icon = Icons.Default.Restore,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                AimMatrixOutlinedButton(
                                    text = "Sovereign User Guide",
                                    onClick = onNavigateToGuide,
                                    icon = Icons.AutoMirrored.Filled.MenuBook,
                                    iconTint = tokens.accent,
                                    border = BorderStroke(1.dp, tokens.accent.copy(alpha = 0.55f)),
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                AimMatrixOutlinedButton(
                                    text = "Sync History Ledger",
                                    onClick = onNavigateToHistory,
                                    icon = Icons.Default.History,
                                    iconTint = tokens.accentSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // 2b. Encrypted Portable Setup & Migration Profile (.aimprofile)
                            AimSectionLabel("Portable Fleet & Migration Profile")
                            AimGlassCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "AIMENC1 Setup Profile (.aimprofile)",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    AimInfoBubble(
                                        title = "AIMENC1 Portable Profiles & Device ID Guard",
                                        body = "Wraps receiver/cloud credentials, TLS pins, schedule, and theme in an AES-256-GCM (PBKDF2 210k) .aimprofile file.\n\n• Fleet Template (Default): Strips Device ID and watermarks so onboarding a new phone can NEVER accidentally impersonate prod-primary.\n• Same-Device Migration: Bundles Device ID, watermarks, synced_audio_manifest.json, and OAuth tokens for 15-second signing-key cutovers or same-slug phone swaps."
                                    )
                                    AimMonospacePill(
                                        text = "AES-256",
                                        accentColor = tokens.accent
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Export an encrypted Fleet Template (strips Device ID) or a Same-Device Migration snapshot (includes watermarks & audio manifest).",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textSecondary
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AimMatrixButton(
                                        text = "Export Profile",
                                        onClick = {
                                            exportProfileMode = PortableProfileExportMode.FLEET_TEMPLATE
                                            exportProfilePassphrase = ""
                                            showExportProfileDialog = true
                                        },
                                        enabled = !profileBusy,
                                        fontSize = 12.sp,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                    AimMatrixOutlinedButton(
                                        text = "Import Profile",
                                        onClick = { openProfileDocumentLauncher.launch(arrayOf("*/*")) },
                                        enabled = !profileBusy,
                                        fontSize = 12.sp,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // 3. Security & Diagnostics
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
                                AimMatrixOutlinedButton(
                                    text = "Copy Diagnostic Report",
                                    onClick = {
                                        val report = DiagnosticLog.buildReport(
                                            config = config,
                                            watermarks = watermarkStore.readWatermarks(),
                                            storageSummary = "${storageStatus.mode} (${storageStatus.resolvedPathLabel})",
                                            appVersion = com.aim.mobilebackup.AimBuildInfo.resolveVersionName(context)
                                        )
                                        copyToClipboard(
                                            "AIM Mobile Backup Diagnostics",
                                            report,
                                            "Diagnostic report copied to clipboard (token redacted)"
                                        )
                                    },
                                    icon = Icons.Default.ContentCopy,
                                    iconTint = tokens.accent,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                AimMatrixOutlinedButton(
                                    text = "Reset Local Watermarks",
                                    onClick = { showResetDialog = true },
                                    textColor = tokens.statusError,
                                    border = BorderStroke(1.dp, tokens.statusError.copy(alpha = 0.5f)),
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // 4. Sovereign Open-Source & Buy Me a Coffee Support Card
                            AimSectionLabel("Support Open Source")
                            AimCoffeeSupportCard(
                                appTitleAndVersion = "A.I.M. MOBILE BACKUP v${com.aim.mobilebackup.AimBuildInfo.VERSION_NAME} · APACHE-2.0 LICENSE",
                                description = "Proudly 100% ad-free and open-source. If this tool helps you own your mobile data, consider buying me a coffee to keep the A.I.M. stack humming.",
                                onOpenCoffee = { openExternalUrl("https://buymeacoffee.com/brianv1981") },
                                onOpenGithub = { openExternalUrl("https://github.com/BrianV1981/aim-mobile-backup") },
                                onOpenEcosystem = { openExternalUrl("https://github.com/BrianV1981/aim-ecosystem") }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showExportProfileDialog) {
        val passValid = exportProfilePassphrase.length >= PortableProfileCodec.MIN_PASSPHRASE_LENGTH
        AlertDialog(
            onDismissRequest = { showExportProfileDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("Export Encrypted .aimprofile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AimMatrixChip(
                            label = "Fleet Template",
                            selected = exportProfileMode == PortableProfileExportMode.FLEET_TEMPLATE,
                            onClick = { exportProfileMode = PortableProfileExportMode.FLEET_TEMPLATE },
                            modifier = Modifier.weight(1f)
                        )
                        AimMatrixChip(
                            label = "Same-Device",
                            selected = exportProfileMode == PortableProfileExportMode.SAME_DEVICE_MIGRATION,
                            onClick = { exportProfileMode = PortableProfileExportMode.SAME_DEVICE_MIGRATION },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = if (exportProfileMode == PortableProfileExportMode.FLEET_TEMPLATE) {
                            "Fleet Template (Safe Default): Exports endpoints, secrets, TLS pin, and schedule while stripping Device ID = \"\" and watermarks so a new phone cannot collide with prod-primary."
                        } else {
                            "Same-Device Migration: Includes Device ID '${config.deviceId.ifBlank { "unset" }}', stream watermarks, synced_audio_manifest.json, and OAuth tokens for release-key cutovers."
                        },
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = if (exportProfileMode == PortableProfileExportMode.FLEET_TEMPLATE) tokens.textSecondary else tokens.statusWarning
                    )
                    OutlinedTextField(
                        value = exportProfilePassphrase,
                        onValueChange = { exportProfilePassphrase = it },
                        label = { Text("Profile Passphrase (8+ chars)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        isError = exportProfilePassphrase.isNotEmpty() && !passValid,
                        visualTransformation = if (showExportProfilePass) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Text(
                                text = if (showExportProfilePass) "HIDE" else "SHOW",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = tokens.accent,
                                modifier = Modifier
                                    .clickable { showExportProfilePass = !showExportProfilePass }
                                    .padding(horizontal = 10.dp)
                            )
                        },
                        colors = inputColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Save .aimprofile",
                    onClick = {
                        showExportProfileDialog = false
                        val suggested = PortableProfileCodec.buildSuggestedFileName(config, exportProfileMode)
                        createProfileDocumentLauncher.launch(suggested)
                    },
                    enabled = passValid,
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = {
                        exportProfilePassphrase = ""
                        showExportProfileDialog = false
                    }
                )
            }
        )
    }

    if (pendingImportProfileUri != null) {
        val importUri = pendingImportProfileUri!!
        AlertDialog(
            onDismissRequest = {
                importProfilePassphrase = ""
                pendingImportProfileUri = null
            },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("Import Encrypted .aimprofile", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the passphrase used when exporting this .aimprofile file.",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = importProfilePassphrase,
                        onValueChange = { importProfilePassphrase = it },
                        label = { Text("Profile Passphrase", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        visualTransformation = if (showImportProfilePass) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Text(
                                text = if (showImportProfilePass) "HIDE" else "SHOW",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                color = tokens.accent,
                                modifier = Modifier
                                    .clickable { showImportProfilePass = !showImportProfilePass }
                                    .padding(horizontal = 10.dp)
                            )
                        },
                        colors = inputColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SettingsToggleRow(
                        title = "Restore Same-Device State",
                        subtitle = "If this file is a Same-Device Migration backup, restore its Device ID, watermarks & audio manifest. Turn OFF when setting up a different phone.",
                        checked = importRestoreSameDeviceState,
                        switchColors = switchColors,
                        onCheckedChange = { importRestoreSameDeviceState = it }
                    )
                }
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Unlock & Import",
                    onClick = {
                        val pass = importProfilePassphrase
                        val allowMigrationState = importRestoreSameDeviceState
                        importProfilePassphrase = ""
                        pendingImportProfileUri = null
                        profileBusy = true
                        coroutineScope.launch {
                            val workDir = File(context.cacheDir, "aim_profile_work")
                            val stagedIn = File(workDir, "import_${System.currentTimeMillis()}.aimprofile")
                            val importRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (!workDir.exists()) workDir.mkdirs()
                                    val inStream = context.contentResolver.openInputStream(importUri)
                                        ?: throw IllegalStateException("Unable to read selected .aimprofile")
                                    inStream.use { s ->
                                        FileOutputStream(stagedIn).use { fos -> s.copyTo(fos) }
                                    }
                                    val payload = PortableProfileCodec.decryptAndReadProfile(
                                        encryptedFile = stagedIn,
                                        passphrase = pass,
                                        tempWorkDir = workDir
                                    )
                                    val applied = PortableProfileCodec.applyImportedProfile(
                                        payload = payload,
                                        applySameDeviceMigrationState = allowMigrationState,
                                        saveConfig = { cfg -> configStore.saveConfig(cfg) },
                                        watermarkStore = watermarkStore,
                                        oauthTokenStore = oauthTokenStore
                                    )
                                    payload to applied
                                }.also {
                                    if (stagedIn.exists()) stagedIn.delete()
                                }
                            }
                            profileBusy = false
                            importRes.onSuccess { (payload, applied) ->
                                config = applied
                                onThemeChanged(AimUiTheme.fromKey(applied.uiTheme))
                                storageStatus = talkerEngine.inspectStorageStatus(applied.talkerSafTreeUri, applied.enabledAudioSources)
                                audioSourceInspections = talkerEngine.inspectAudioSources(applied.enabledAudioSources)
                                WorkManagerHelper.scheduleDeltaSync(context, applied)
                                val msg = if (applied.deviceId.isBlank()) {
                                    "Fleet Template imported — set unique Device ID in Streams tab before syncing"
                                } else {
                                    val audioCnt = payload.syncedAudioManifest?.entries?.size ?: 0
                                    "Same-Device Migration restored (${applied.deviceId} · $audioCnt synced audio entries)"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Profile import failed: ${err.message ?: "wrong passphrase or corrupt file"}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    enabled = importProfilePassphrase.isNotBlank() && !profileBusy,
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = {
                        importProfilePassphrase = ""
                        pendingImportProfileUri = null
                    }
                )
            }
        )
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
                AimMatrixButton(
                    text = "Reset Watermarks",
                    onClick = {
                        watermarkStore.resetAllState()
                        showResetDialog = false
                        Toast.makeText(context, "Local watermarks reset", Toast.LENGTH_SHORT).show()
                    },
                    containerColor = tokens.statusError,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = { showResetDialog = false }
                )
            }
        )
    }
}

@Composable
private fun AudioSourceRow(
    inspection: AudioSourceInspection,
    switchColors: androidx.compose.material3.SwitchColors,
    onToggle: (Boolean) -> Unit
) {
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val activeBorder = if (inspection.isEnabled) {
        tokens.accent.copy(alpha = 0.55f)
    } else {
        tokens.borderHairline
    }
    val metaLine = if (inspection.isDetected) {
        val countLabel = if (inspection.audioFileCount == 1) "1 file" else "${inspection.audioFileCount} files"
        "$countLabel · ${inspection.profile.formatHint}"
    } else {
        "Not found · ${inspection.profile.relativeSubpaths.first()}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tokens.consoleBg)
            .border(1.dp, activeBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = inspection.profile.displayName,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (inspection.isEnabled) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = metaLine,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = if (inspection.isDetected && inspection.isEnabled) tokens.accent else tokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = inspection.isEnabled,
            colors = switchColors,
            onCheckedChange = {
                pulseGlobal()
                onToggle(it)
            }
        )
    }
}

@Composable
private fun DestinationSelectorPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    var pressNonce by remember { mutableIntStateOf(0) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) tokens.cardActive else tokens.input)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) tokens.accent.copy(alpha = 0.7f) else tokens.borderStrong,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable {
                pressNonce++
                pulseGlobal()
                onClick()
            }
            .padding(horizontal = 6.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        AimScrambleText(
            text = label,
            triggerKey = pressNonce,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            color = if (selected) tokens.accent else tokens.textSecondary,
            scrambleOnTap = false,
            scrambleOnMount = false,
            stepIncrement = AimMatrixScramble.BUTTON_STEP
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
    infoTitle: String? = null,
    infoBody: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = if (enabled) tokens.textPrimary else tokens.textMuted,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (infoTitle != null && infoBody != null) {
                    AimInfoBubble(title = infoTitle, body = infoBody)
                }
            }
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
            onCheckedChange = {
                pulseGlobal()
                onCheckedChange(it)
            }
        )
    }
}

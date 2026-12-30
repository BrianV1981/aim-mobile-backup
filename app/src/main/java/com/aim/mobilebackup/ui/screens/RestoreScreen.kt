package com.aim.mobilebackup.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.rcs.RcsRoleHelper
import com.aim.mobilebackup.ui.components.AimGlassCard
import com.aim.mobilebackup.ui.components.AimInfoBubble
import com.aim.mobilebackup.ui.components.AimMatrixButton
import com.aim.mobilebackup.ui.components.AimMatrixChip
import com.aim.mobilebackup.ui.components.AimMatrixOutlinedButton
import com.aim.mobilebackup.ui.components.AimMonospacePill
import com.aim.mobilebackup.ui.components.AimSectionLabel
import com.aim.mobilebackup.ui.theme.AimMatrixBackground
import com.aim.mobilebackup.ui.theme.AimMatrixScramble
import com.aim.mobilebackup.ui.theme.AimScrambleText
import com.aim.mobilebackup.ui.theme.InterFontFamily
import com.aim.mobilebackup.ui.theme.JetBrainsMonoFamily
import com.aim.mobilebackup.ui.theme.LocalAimTokens
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick
import com.aim.mobilebackup.ui.viewmodel.RemoteCatalogState
import com.aim.mobilebackup.ui.viewmodel.RemoteRestoreScope
import com.aim.mobilebackup.ui.viewmodel.RestoreRunState
import com.aim.mobilebackup.ui.viewmodel.RestoreSourceMode
import com.aim.mobilebackup.ui.viewmodel.RestoreViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestoreScreen(
    onNavigateBack: () -> Unit,
    viewModel: RestoreViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val globalScrambleTick = LocalMatrixScrambleTick.current

    var isHoldingDefaultSms by remember { mutableStateOf(RcsRoleHelper.isHoldingDefaultSmsRole(context)) }
    var hasCallWritePerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var showPassphrase by remember { mutableStateOf(false) }
    var showRoleDialog by remember { mutableStateOf(false) }
    var showDeepScrubConfirmDialog by remember { mutableStateOf(false) }

    fun isActiveNetworkMetered(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.isActiveNetworkMetered == true
        } catch (_: Exception) {
            false
        }
    }

    fun copyReceiptToClipboard(receipt: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("AIM Archive Verification Receipt", receipt))
        Toast.makeText(context, "Verification receipt copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun refreshGuards() {
        isHoldingDefaultSms = RcsRoleHelper.isHoldingDefaultSmsRole(context)
        hasCallWritePerm =
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.refreshDestinationConfig()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshGuards()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.selectBundleUri(uri)
        }
    }

    val roleSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshGuards()
    }

    val callPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshGuards()
    }

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = tokens.accentFg,
        checkedTrackColor = tokens.accent,
        uncheckedThumbColor = tokens.textSecondary,
        uncheckedTrackColor = tokens.input,
        uncheckedBorderColor = tokens.borderStrong
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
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

    val isRemoteMode = uiState.sourceMode == RestoreSourceMode.REMOTE_SERVER
    val resolvedRemote = uiState.resolvedRemoteBundles()
    val inspection = uiState.inspection
    val isBusy = uiState.runState is RestoreRunState.Restoring ||
        uiState.runState is RestoreRunState.Verifying ||
        uiState.runState is RestoreRunState.LoadingBundle ||
        uiState.remoteCatalog is RemoteCatalogState.Fetching

    val needsSmsRole = if (isRemoteMode) {
        uiState.options.restoreSms || uiState.options.restoreMms
    } else {
        (uiState.options.restoreSms && (inspection?.smsCount ?: 0) > 0) ||
            (uiState.options.restoreMms && (inspection?.mmsCount ?: 0) > 0)
    }
    val needsCallPerm = if (isRemoteMode) {
        uiState.options.restoreCalls
    } else {
        uiState.options.restoreCalls && (inspection?.callCount ?: 0) > 0
    }

    val hasValidSourceReady = if (isRemoteMode) {
        resolvedRemote.isNotEmpty() && (!uiState.remoteRequiresPassphrase || uiState.passphrase.isNotBlank())
    } else {
        inspection != null && !inspection.requiresPassphrase
    }

    val canExecuteNow = !isBusy &&
        hasValidSourceReady &&
        uiState.options.anySelected &&
        (!needsSmsRole || isHoldingDefaultSms) &&
        (!needsCallPerm || hasCallWritePerm)

    AimMatrixBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = tokens.textPrimary,
                        navigationIconContentColor = tokens.textPrimary,
                        actionIconContentColor = tokens.textSecondary
                    ),
                    title = {
                        Column {
                            AimScrambleText(
                                text = "SOVEREIGN RESTORE ENGINE",
                                triggerKey = globalScrambleTick,
                                color = tokens.textPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 0.8.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                stepIncrement = AimMatrixScramble.BUTTON_STEP
                            )
                            Text(
                                text = "SERVER & CLOUD PULL · DUPLICATE-SAFE · v${AimBuildInfo.VERSION_NAME}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = tokens.accent,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            pulseGlobal()
                            onNavigateBack()
                        }) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (isRemoteMode) {
                            IconButton(
                                onClick = {
                                    pulseGlobal()
                                    viewModel.fetchRemoteBundles()
                                },
                                enabled = !isBusy
                            ) {
                                Icon(imageVector = Icons.Default.Refresh, contentDescription = "Refresh Server Bundles")
                            }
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
                    val primaryButtonText = when {
                        uiState.runState is RestoreRunState.Restoring -> "Restoring Timeline..."
                        uiState.runState is RestoreRunState.Verifying -> "Verifying Archive Integrity..."
                        uiState.remoteCatalog is RemoteCatalogState.Fetching -> "Fetching Server Catalog..."
                        uiState.runState is RestoreRunState.LoadingBundle -> "Inspecting Bundle..."
                        isRemoteMode && uiState.remoteCatalog !is RemoteCatalogState.Loaded -> "Fetch Server Bundles"
                        isRemoteMode && resolvedRemote.isEmpty() -> "No Remote Bundles Selected"
                        isRemoteMode && uiState.remoteRequiresPassphrase && uiState.passphrase.isBlank() -> "Enter Passphrase Above"
                        !isRemoteMode && inspection == null -> "Select Local Backup File"
                        !isRemoteMode && inspection?.requiresPassphrase == true -> "Unlock Bundle Above"
                        needsSmsRole && !isHoldingDefaultSms -> "Grant Temp SMS Role to Restore"
                        needsCallPerm && !hasCallWritePerm -> "Grant Call Log Permission"
                        isRemoteMode -> "Pull & Restore (${resolvedRemote.size} Bundles)"
                        else -> "Restore Local Bundle"
                    }

                    val primaryEnabled = when {
                        isBusy -> false
                        isRemoteMode && uiState.remoteCatalog !is RemoteCatalogState.Loaded -> true
                        !isRemoteMode && inspection == null -> true
                        else -> hasValidSourceReady && uiState.options.anySelected
                    }

                    AimMatrixButton(
                        text = primaryButtonText,
                        onClick = {
                            when {
                                isRemoteMode && uiState.remoteCatalog !is RemoteCatalogState.Loaded -> viewModel.fetchRemoteBundles()
                                !isRemoteMode && inspection == null -> documentPicker.launch(arrayOf("*/*"))
                                needsSmsRole && !isHoldingDefaultSms -> showRoleDialog = true
                                needsCallPerm && !hasCallWritePerm -> callPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CALL_LOG,
                                        Manifest.permission.WRITE_CALL_LOG
                                    )
                                )
                                isRemoteMode -> viewModel.startRemoteRestore()
                                else -> viewModel.startLocalRestore()
                            }
                        },
                        enabled = primaryEnabled,
                        icon = if (isRemoteMode) Icons.Default.CloudDownload else Icons.Default.Restore,
                        iconSize = 20.dp,
                        shape = RoundedCornerShape(14.dp),
                        fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    )

                    Text(
                        text = "CHRONOLOGICAL OLDEST -> NEWEST · ZERO-DELETION · 1-BUNDLE TEMP CACHE",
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
                // 0. Temporary ROLE_SMS reminder banner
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
                                text = "Temporary Default SMS Role Active",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = tokens.statusWarning
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Ready to insert SMS & MMS messages. When your restore finishes, switch Default SMS back to Google/Samsung Messages.",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = tokens.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        AimMatrixOutlinedButton(
                            text = "Switch Back to Default Messenger",
                            onClick = { RcsRoleHelper.openDefaultAppsSettings(context) },
                            textColor = tokens.statusWarning,
                            border = BorderStroke(1.dp, tokens.statusWarning.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Mode Switcher: Server / Cloud Pull (Primary) vs Local File Fallback
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AimMatrixChip(
                        label = "Server / Cloud Pull",
                        selected = isRemoteMode,
                        onClick = { viewModel.setSourceMode(RestoreSourceMode.REMOTE_SERVER) },
                        modifier = Modifier.weight(1f)
                    )
                    AimMatrixChip(
                        label = "Offline Local File",
                        selected = !isRemoteMode,
                        onClick = { viewModel.setSourceMode(RestoreSourceMode.LOCAL_FILE) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (isRemoteMode) {
                    // 1. Server / Cloud Source Card
                    AimSectionLabel("1 · Remote Destination & Source Device")
                    AimGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = uiState.destinationDisplay,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                color = if (uiState.isDestinationConfigured) tokens.textPrimary else tokens.statusWarning,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            AimInfoBubble(
                                title = "Read-Only Server & Cloud Pull",
                                body = "Connects directly to your configured A.I.M. Receiver (with LAN -> Tailscale/Cloudflare failover), WebDAV, S3/R2, Google Drive, Dropbox, or OneDrive. Downloads one bundle at a time, restores in chronological order, and deletes temporary files immediately."
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = uiState.sourceDeviceId,
                            onValueChange = { viewModel.updateSourceDeviceId(it) },
                            label = { Text("Source Device ID to Restore", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            enabled = !isBusy,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AimMatrixChip(
                                label = "dev-phone",
                                selected = uiState.sourceDeviceId == "dev-phone",
                                onClick = {
                                    viewModel.updateSourceDeviceId("dev-phone")
                                    viewModel.fetchRemoteBundles()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            AimMatrixChip(
                                label = "prod-primary",
                                selected = uiState.sourceDeviceId == "prod-primary",
                                onClick = {
                                    viewModel.updateSourceDeviceId("prod-primary")
                                    viewModel.fetchRemoteBundles()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            AimMatrixOutlinedButton(
                                text = "Fetch",
                                onClick = { viewModel.fetchRemoteBundles() },
                                enabled = !isBusy,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        when (val cat = uiState.remoteCatalog) {
                            is RemoteCatalogState.Idle -> {
                                Text(
                                    text = "Tap Fetch to list backup bundles stored on your server.",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = tokens.textMuted
                                )
                            }
                            is RemoteCatalogState.Fetching -> {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = tokens.accent,
                                    trackColor = tokens.borderStrong
                                )
                            }
                            is RemoteCatalogState.Error -> {
                                Text(
                                    text = cat.reason,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = tokens.statusError
                                )
                            }
                            is RemoteCatalogState.Loaded -> {
                                val totalBytes = cat.bundles.sumOf { it.sizeBytes }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tokens.consoleBg)
                                        .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                        .padding(10.dp)
                                ) {
                                    if (cat.bundles.isEmpty()) {
                                        Text(
                                            text = "0 bundles found on ${cat.endpointLabel} for '${cat.deviceId}'",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = tokens.statusWarning
                                        )
                                    } else {
                                        Text(
                                            text = "found=${cat.bundles.size} bundles (${formatRestoreBytes(totalBytes)}) via ${cat.endpointLabel}\n" +
                                                "oldest=${cat.bundles.first().bundleId}\n" +
                                                "newest=${cat.bundles.last().bundleId}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            color = tokens.accent
                                        )
                                    }
                                }

                                if (cat.bundles.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AimMatrixChip(
                                            label = "All (${cat.bundles.size})",
                                            selected = uiState.remoteScope == RemoteRestoreScope.ALL_BUNDLES,
                                            onClick = { viewModel.setRemoteScope(RemoteRestoreScope.ALL_BUNDLES) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimMatrixChip(
                                            label = "Latest (1)",
                                            selected = uiState.remoteScope == RemoteRestoreScope.LATEST_ONLY,
                                            onClick = { viewModel.setRemoteScope(RemoteRestoreScope.LATEST_ONLY) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        AimMatrixChip(
                                            label = "Select",
                                            selected = uiState.remoteScope == RemoteRestoreScope.CUSTOM_SELECTION,
                                            onClick = { viewModel.setRemoteScope(RemoteRestoreScope.CUSTOM_SELECTION) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    if (uiState.remoteScope == RemoteRestoreScope.CUSTOM_SELECTION) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            cat.bundles.asReversed().take(25).forEach { b ->
                                                val checked = b.fileName in uiState.selectedRemoteFileNames
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (checked) tokens.cardActive else tokens.consoleBg)
                                                        .border(
                                                            1.dp,
                                                            if (checked) tokens.accent.copy(alpha = 0.55f) else tokens.borderHairline,
                                                            RoundedCornerShape(8.dp)
                                                        )
                                                        .clickable(enabled = !isBusy) {
                                                            pulseGlobal()
                                                            viewModel.toggleRemoteBundleSelection(b.fileName)
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                                        contentDescription = null,
                                                        tint = if (checked) tokens.accent else tokens.textMuted,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Text(
                                                        text = b.bundleId,
                                                        fontFamily = JetBrainsMonoFamily,
                                                        fontSize = 11.sp,
                                                        color = tokens.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Text(
                                                        text = formatRestoreBytes(b.sizeBytes),
                                                        fontFamily = JetBrainsMonoFamily,
                                                        fontSize = 10.sp,
                                                        color = tokens.textSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.remoteRequiresPassphrase) {
                        AimSectionLabel("2 · AIMENC1 Decryption Key")
                        AimGlassCard(
                            highlighted = true,
                            accentBorder = tokens.accentSecondary.copy(alpha = 0.6f)
                        ) {
                            OutlinedTextField(
                                value = uiState.passphrase,
                                onValueChange = { viewModel.updatePassphrase(it) },
                                label = { Text("AIMENC1 Passphrase", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                        Icon(
                                            imageVector = if (showPassphrase) Icons.Default.LockOpen else Icons.Default.Lock,
                                            contentDescription = "Toggle passphrase",
                                            tint = tokens.textSecondary
                                        )
                                    }
                                },
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (resolvedRemote.isNotEmpty()) {
                        val selectedBytes = resolvedRemote.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                        val canDeepScrub = !isBusy && (!uiState.remoteRequiresPassphrase || uiState.passphrase.isNotBlank())
                        AimSectionLabel("Archive Integrity Verifier (Zero Writes)")
                        AimGlassCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = tokens.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Restic-Style Non-Destructive Check",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                AimInfoBubble(
                                    title = "Non-Destructive Archive Verification",
                                    body = "Quick Audit checks catalog continuity, bundle timestamps, and encryption posture in < 2s (0 B downloaded).\n\nDeep Scrub streams selected bundles one at a time (O(1) temp disk space) to verify outer SHA-256, AIMENC1 AES-256-GCM tags, ZIP CRC-32s, SAX XML syntax, and manifest record counts with ZERO writes to your handset."
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Selected: ${resolvedRemote.size} bundle(s) · ${formatRestoreBytes(selectedBytes)} · 0 handset writes (no SMS role needed).",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = tokens.textSecondary
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AimMatrixOutlinedButton(
                                    text = "Quick Audit",
                                    onClick = { viewModel.runQuickCatalogAudit() },
                                    enabled = !isBusy,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                AimMatrixButton(
                                    text = "Deep Scrub",
                                    onClick = {
                                        if (selectedBytes >= 50L * 1024L * 1024L || isActiveNetworkMetered()) {
                                            showDeepScrubConfirmDialog = true
                                        } else {
                                            viewModel.startDeepArchiveScrub()
                                        }
                                    },
                                    enabled = canDeepScrub,
                                    fontSize = 12.sp,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else {
                    // Offline Local File Fallback Mode
                    AimSectionLabel("1 · Offline Local Bundle (.zip / .aimenc)")
                    AimGlassCard {
                        Text(
                            text = uiState.stagedFileName ?: "No local file selected",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = if (uiState.stagedFileName != null) tokens.textPrimary else tokens.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        AimMatrixOutlinedButton(
                            text = if (uiState.stagedFileName == null) "Select Local .zip / .aimenc File" else "Choose Different File",
                            onClick = { documentPicker.launch(arrayOf("*/*")) },
                            enabled = !isBusy,
                            icon = Icons.Default.FolderOpen,
                            iconTint = tokens.accent,
                            border = BorderStroke(1.dp, tokens.accent.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (inspection != null && !inspection.requiresPassphrase) {
                            Spacer(modifier = Modifier.height(8.dp))
                            AimMatrixOutlinedButton(
                                text = "Verify Local Bundle Integrity (Zero Writes)",
                                onClick = { viewModel.verifyLocalStagedBundle() },
                                enabled = !isBusy,
                                icon = Icons.Default.VerifiedUser,
                                iconTint = tokens.accentSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (inspection != null && inspection.requiresPassphrase) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = uiState.passphrase,
                                onValueChange = { viewModel.updatePassphrase(it) },
                                label = { Text("AIMENC1 Passphrase", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            AimMatrixButton(
                                text = "Decrypt & Inspect",
                                onClick = { viewModel.inspectStagedBundle() },
                                enabled = !isBusy && uiState.passphrase.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Streams & Permissions (shown whenever remote bundles exist or local file inspected)
                if ((isRemoteMode && resolvedRemote.isNotEmpty()) || (!isRemoteMode && inspection != null && !inspection.requiresPassphrase)) {
                    AimSectionLabel("2 · Streams to Restore")
                    AimGlassCard {
                        RestoreStreamToggle(
                            title = "SMS Messages",
                            detail = if (isRemoteMode) "Chronological replay · duplicate-safe" else "${inspection?.smsCount ?: 0} messages · duplicate-safe",
                            checked = uiState.options.restoreSms,
                            enabled = !isBusy,
                            switchColors = switchColors,
                            onCheckedChange = { checked -> viewModel.updateOptions { it.copy(restoreSms = checked) } }
                        )
                        HorizontalDivider(color = tokens.borderHairline, modifier = Modifier.padding(vertical = 8.dp))
                        RestoreStreamToggle(
                            title = "MMS & Binary Media",
                            detail = if (isRemoteMode) "Raw binary photos & attachments" else "${inspection?.mmsCount ?: 0} MMS · ${inspection?.mediaEntryCount ?: 0} media parts",
                            checked = uiState.options.restoreMms,
                            enabled = !isBusy,
                            switchColors = switchColors,
                            onCheckedChange = { checked -> viewModel.updateOptions { it.copy(restoreMms = checked) } }
                        )
                        HorizontalDivider(color = tokens.borderHairline, modifier = Modifier.padding(vertical = 8.dp))
                        RestoreStreamToggle(
                            title = "Call History",
                            detail = if (isRemoteMode) "Incoming, outgoing & missed calls" else "${inspection?.callCount ?: 0} call records",
                            checked = uiState.options.restoreCalls,
                            enabled = !isBusy,
                            switchColors = switchColors,
                            onCheckedChange = { checked -> viewModel.updateOptions { it.copy(restoreCalls = checked) } }
                        )
                        HorizontalDivider(color = tokens.borderHairline, modifier = Modifier.padding(vertical = 8.dp))
                        RestoreStreamToggle(
                            title = "Call Recordings & Metadata",
                            detail = "Non-destructive extract into Documents/AIMRestoredAudio/",
                            checked = uiState.options.restoreAudio,
                            enabled = !isBusy,
                            switchColors = switchColors,
                            onCheckedChange = { checked -> viewModel.updateOptions { it.copy(restoreAudio = checked) } }
                        )
                    }

                    AimSectionLabel("3 · Handset Write Guards")
                    AimGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = if (canExecuteNow) tokens.statusOnline else tokens.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Android Restore Permissions",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AimMonospacePill(
                                text = if (canExecuteNow) "READY" else "ACTION",
                                accentColor = if (canExecuteNow) tokens.statusOnline else tokens.statusWarning
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AimMonospacePill(
                                text = if (isHoldingDefaultSms) "ROLE_SMS: ACTIVE" else "ROLE_SMS: NEEDED",
                                accentColor = if (isHoldingDefaultSms || !needsSmsRole) tokens.statusOnline else tokens.statusWarning
                            )
                            AimMonospacePill(
                                text = if (hasCallWritePerm) "CALL LOG: READY" else "CALL LOG: NEEDED",
                                accentColor = if (hasCallWritePerm || !needsCallPerm) tokens.statusOnline else tokens.statusWarning
                            )
                        }

                        if ((needsSmsRole && !isHoldingDefaultSms) || (needsCallPerm && !hasCallWritePerm)) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (needsSmsRole && !isHoldingDefaultSms) {
                                    AimMatrixOutlinedButton(
                                        text = "Grant SMS Role",
                                        onClick = { showRoleDialog = true },
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (needsCallPerm && !hasCallWritePerm) {
                                    AimMatrixOutlinedButton(
                                        text = "Grant Call Perm",
                                        onClick = {
                                            callPermLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.READ_CALL_LOG,
                                                    Manifest.permission.WRITE_CALL_LOG
                                                )
                                            )
                                        },
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Execution Telemetry / Receipt Console
                when (val run = uiState.runState) {
                    is RestoreRunState.LoadingBundle -> {
                        AimGlassCard {
                            Text(
                                text = "Reading and verifying bundle manifest...",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = tokens.accent
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = tokens.accent,
                                trackColor = tokens.borderStrong
                            )
                        }
                    }

                    is RestoreRunState.Verifying -> {
                        AimGlassCard(highlighted = true) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = run.progress.stage.uppercase(),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = tokens.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                AimMatrixOutlinedButton(
                                    text = "Cancel",
                                    onClick = { viewModel.cancelVerification() },
                                    textColor = tokens.statusWarning,
                                    border = BorderStroke(1.dp, tokens.statusWarning),
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = run.progress.detail,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = tokens.textPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (run.progress.total > 0) {
                                val fraction = (run.progress.processed.toFloat() / run.progress.total.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = tokens.accent,
                                    trackColor = tokens.borderStrong
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = tokens.accent,
                                    trackColor = tokens.borderStrong
                                )
                            }
                        }
                    }

                    is RestoreRunState.Verified -> {
                        val rep = run.report
                        val receiptText = remember(rep) { rep.formatReceiptText() }
                        val headerColor = if (rep.isHealthy) tokens.statusOnline else tokens.statusError
                        AimGlassCard(
                            highlighted = true,
                            accentBorder = headerColor.copy(alpha = 0.6f)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (rep.isHealthy) Icons.Default.CheckCircle else Icons.Default.Error,
                                    contentDescription = null,
                                    tint = headerColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (rep.isHealthy) {
                                        "ARCHIVE VERIFIED · ${rep.passedBundles}/${rep.totalBundles} HEALTHY (${rep.durationMs}ms)"
                                    } else {
                                        "ARCHIVE ANOMALY · ${rep.failedBundles}/${rep.totalBundles} FAILED"
                                    },
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = headerColor
                                )
                            }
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
                                    text = receiptText,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    lineHeight = 15.sp,
                                    color = tokens.textPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            AimMatrixOutlinedButton(
                                text = "Copy Verification Receipt",
                                onClick = { copyReceiptToClipboard(receiptText) },
                                icon = Icons.Default.ContentCopy,
                                iconTint = tokens.accent,
                                fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    is RestoreRunState.Restoring -> {
                        AimGlassCard(highlighted = true) {
                            Text(
                                text = run.progress.stage.uppercase(),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = tokens.accent
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = run.progress.detail,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = tokens.textPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (run.progress.total > 0) {
                                val fraction = (run.progress.processed.toFloat() / run.progress.total.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = tokens.accent,
                                    trackColor = tokens.borderStrong
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = tokens.accent,
                                    trackColor = tokens.borderStrong
                                )
                            }
                        }
                    }

                    is RestoreRunState.Completed -> {
                        val s = run.summary
                        AimGlassCard(
                            highlighted = true,
                            accentBorder = if (s.errors.isEmpty()) tokens.statusOnline.copy(alpha = 0.6f) else tokens.statusWarning
                        ) {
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
                                    text = "RESTORE COMPLETE · ${s.bundlesRestored} BUNDLE(S) (${s.durationMs}ms)",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = tokens.statusOnline
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tokens.consoleBg)
                                    .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                val lines = buildString {
                                    if (s.bytesDownloaded > 0L) {
                                        append("pulled: ${formatRestoreBytes(s.bytesDownloaded)} from '${s.deviceId}' (temp wiped)\n")
                                    }
                                    append("sms:    +${s.smsInserted} inserted · ${s.smsSkippedDuplicate} skipped\n")
                                    append("mms:    +${s.mmsInserted} inserted (${s.mmsMediaRestored} media) · ${s.mmsSkippedDuplicate} skipped\n")
                                    append("calls:  +${s.callsInserted} inserted · ${s.callsSkippedDuplicate} skipped\n")
                                    append("audio:  +${s.audioExtracted} extracted · ${s.audioSkippedExisting} existing")
                                    if (s.errors.isNotEmpty()) {
                                        append("\nwarnings: ${s.errors.size} (${s.errors.first()})")
                                    }
                                }
                                Text(
                                    text = lines,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = tokens.textPrimary
                                )
                            }
                        }
                    }

                    is RestoreRunState.Error -> {
                        AimGlassCard(accentBorder = tokens.statusError.copy(alpha = 0.6f)) {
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
                                    text = "RESTORE ERROR",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = tokens.statusError
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = run.message,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = tokens.statusError
                            )
                        }
                    }

                    is RestoreRunState.Idle -> Unit
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showDeepScrubConfirmDialog) {
        val selectedBytes = resolvedRemote.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val metered = isActiveNetworkMetered()
        AlertDialog(
            onDismissRequest = { showDeepScrubConfirmDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = "Run Deep Cryptographic Scrub?",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val meteredWarn = if (metered) {
                    "\n\nWarning: Active network appears to be METERED cellular. Connect to Wi-Fi first if you want to avoid mobile data usage."
                } else ""
                Text(
                    text = "Streams and verifies ${resolvedRemote.size} bundle(s) (${formatRestoreBytes(selectedBytes)} total) one bundle at a time, checking outer SHA-256, AIMENC1 AES-256-GCM tags, ZIP CRC-32s, and XML/manifest record counts.\n\nTemp files are wiped immediately and ZERO changes are written to your handset.$meteredWarn",
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Start Deep Scrub",
                    onClick = {
                        showDeepScrubConfirmDialog = false
                        viewModel.startDeepArchiveScrub()
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = { showDeepScrubConfirmDialog = false }
                )
            }
        )
    }

    if (showRoleDialog) {
        AlertDialog(
            onDismissRequest = { showRoleDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = "Temporary Default SMS Role",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Android only allows the active Default SMS app to insert restored SMS and MMS messages.\n\n" +
                        "Tap Grant Role to temporarily enable SMS/MMS restore. No existing messages will be deleted, and a 1-tap banner stays visible so you can switch back to Google/Samsung Messages right after.",
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Grant Role",
                    onClick = {
                        showRoleDialog = false
                        val intent = RcsRoleHelper.createRequestDefaultSmsIntent(context)
                        if (intent != null) {
                            try {
                                roleSmsLauncher.launch(intent)
                            } catch (_: Exception) {
                                RcsRoleHelper.openDefaultAppsSettings(context)
                            }
                        } else {
                            RcsRoleHelper.openDefaultAppsSettings(context)
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = { showRoleDialog = false }
                )
            }
        )
    }
}

@Composable
private fun RestoreStreamToggle(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean,
    switchColors: androidx.compose.material3.SwitchColors,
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
            Text(
                text = title,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = if (enabled) tokens.textPrimary else tokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = if (enabled && checked) tokens.accent else tokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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

private fun formatRestoreBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

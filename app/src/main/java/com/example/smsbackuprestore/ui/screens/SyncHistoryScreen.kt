package com.example.smsbackuprestore.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.smsbackuprestore.data.model.SyncHistoryEntry
import com.example.smsbackuprestore.data.model.SyncOutcomeStatus
import com.example.smsbackuprestore.data.model.SyncTrigger
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.ui.components.AimGlassCard
import com.example.smsbackuprestore.ui.components.AimMatrixButton
import com.example.smsbackuprestore.ui.components.AimMatrixChip
import com.example.smsbackuprestore.ui.components.AimMatrixOutlinedButton
import com.example.smsbackuprestore.ui.components.AimMonospacePill
import com.example.smsbackuprestore.ui.theme.AimMatrixBackground
import com.example.smsbackuprestore.ui.theme.AimMatrixScramble
import com.example.smsbackuprestore.ui.theme.AimScrambleText
import com.example.smsbackuprestore.ui.theme.InterFontFamily
import com.example.smsbackuprestore.ui.theme.JetBrainsMonoFamily
import com.example.smsbackuprestore.ui.theme.LocalAimTokens
import com.example.smsbackuprestore.ui.theme.LocalMatrixScramblePulse
import com.example.smsbackuprestore.ui.theme.LocalMatrixScrambleTick
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    SYNCED("Synced"),
    UP_TO_DATE("Up-to-Date"),
    FAILED("Failed")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncHistoryScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val globalScrambleTick = LocalMatrixScrambleTick.current
    val historyStore = remember { SyncConfigStore(context).createSyncHistoryStore() }

    var entries by remember { mutableStateOf(historyStore.readEntries()) }
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showClearDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                entries = historyStore.readEntries()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val filteredEntries = remember(entries, selectedFilter) {
        when (selectedFilter) {
            HistoryFilter.ALL -> entries
            HistoryFilter.SYNCED -> entries.filter { it.outcome == SyncOutcomeStatus.SYNCED }
            HistoryFilter.UP_TO_DATE -> entries.filter { it.outcome == SyncOutcomeStatus.UP_TO_DATE }
            HistoryFilter.FAILED -> entries.filter { it.outcome == SyncOutcomeStatus.FAILED }
        }
    }

    val syncedCount = remember(entries) { entries.count { it.outcome == SyncOutcomeStatus.SYNCED } }
    val failedCount = remember(entries) { entries.count { it.outcome == SyncOutcomeStatus.FAILED } }
    val totalBytes = remember(entries) { entries.sumOf { it.bytesSent } }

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
                                text = "SYNC HISTORY LEDGER",
                                triggerKey = globalScrambleTick,
                                color = tokens.textPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 0.9.sp,
                                maxLines = 1,
                                softWrap = false,
                                stepIncrement = AimMatrixScramble.BUTTON_STEP
                            )
                            Text(
                                text = "LAST ${entries.size} OF 200 RUNS · sync_history.json",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = tokens.accent,
                                maxLines = 1,
                                softWrap = false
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
                        if (entries.isNotEmpty()) {
                            IconButton(onClick = {
                                pulseGlobal()
                                showClearDialog = true
                            }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Clear History"
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
            ) {
                // Summary bar
                AimGlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        HistoryStatCell("RUNS", "${entries.size}", tokens.textPrimary)
                        HistoryStatCell("SYNCED", "$syncedCount", tokens.statusOnline)
                        HistoryStatCell("FAILED", "$failedCount", if (failedCount > 0) tokens.statusError else tokens.textMuted)
                        HistoryStatCell("SHIPPED", formatHistoryBytes(totalBytes), tokens.accentSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HistoryFilter.entries.forEach { filter ->
                        AimMatrixChip(
                            label = filter.label,
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (filteredEntries.isEmpty()) {
                    AimGlassCard(modifier = Modifier.padding(top = 8.dp)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = tokens.textMuted,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = if (entries.isEmpty()) "No sync runs recorded yet" else "No runs match filter",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                color = tokens.textPrimary
                            )
                            Text(
                                text = "Every manual and scheduled WorkManager delta sync is logged here with verified SHA-256 receipts, byte totals, duration, and failure details.",
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp,
                                color = tokens.textSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredEntries, key = { it.id }) { entry ->
                            HistoryEntryCard(entry = entry)
                        }
                        item { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = "Clear Sync History?",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Deletes the local sync_history.json audit log. Your sync watermarks and handset data are not affected.",
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                AimMatrixButton(
                    text = "Clear Ledger",
                    onClick = {
                        historyStore.clear()
                        entries = emptyList()
                        showClearDialog = false
                    },
                    containerColor = tokens.statusError,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(10.dp)
                )
            },
            dismissButton = {
                AimMatrixOutlinedButton(
                    text = "Cancel",
                    onClick = { showClearDialog = false }
                )
            }
        )
    }
}

@Composable
private fun HistoryStatCell(label: String, value: String, valueColor: Color) {
    val tokens = LocalAimTokens.current
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 9.sp,
            color = tokens.textMuted,
            letterSpacing = 0.7.sp
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = valueColor,
            maxLines = 1
        )
    }
}

@Composable
private fun HistoryEntryCard(entry: SyncHistoryEntry) {
    val tokens = LocalAimTokens.current
    val outcomeColor = when (entry.outcome) {
        SyncOutcomeStatus.SYNCED -> tokens.statusOnline
        SyncOutcomeStatus.UP_TO_DATE -> tokens.accentSecondary
        SyncOutcomeStatus.FAILED -> tokens.statusError
    }
    val outcomeLabel = when (entry.outcome) {
        SyncOutcomeStatus.SYNCED -> "SYNCED"
        SyncOutcomeStatus.UP_TO_DATE -> "UP TO DATE"
        SyncOutcomeStatus.FAILED -> "FAILED"
    }
    val triggerLabel = when (entry.trigger) {
        SyncTrigger.MANUAL -> "MANUAL"
        SyncTrigger.SCHEDULED -> "SCHEDULED"
        SyncTrigger.INSTANT -> "INSTANT"
    }
    val triggerColor = when (entry.trigger) {
        SyncTrigger.INSTANT -> tokens.accent
        else -> tokens.textSecondary
    }

    AimGlassCard(
        accentBorder = if (entry.outcome == SyncOutcomeStatus.FAILED) tokens.statusError.copy(alpha = 0.45f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AimMonospacePill(text = outcomeLabel, accentColor = outcomeColor, leadingDot = true)
            AimMonospacePill(text = triggerLabel, accentColor = triggerColor)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = formatHistoryDuration(entry.durationMs),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                color = tokens.textMuted,
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatHistoryTimestamp(entry.timestampMs),
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = tokens.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${entry.deviceId} · ${formatHistoryBytes(entry.bytesSent)}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                color = tokens.textSecondary,
                maxLines = 1
            )
        }

        if (entry.outcome == SyncOutcomeStatus.SYNCED) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.consoleBg)
                    .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                val shaPrefix = entry.sha256?.take(16) ?: "-"
                val c = entry.counts
                Text(
                    text = "bundle=${entry.bundleId ?: "-"} (batches=${entry.batchesSent})\n" +
                        "sha256=${shaPrefix}...\n" +
                        "sms=${c.sms}  mms=${c.mms}(${c.media} media)  calls=${c.calls}  audio=${c.audio}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = tokens.textPrimary
                )
            }
        } else if (entry.outcome == SyncOutcomeStatus.UP_TO_DATE) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "0 bytes uploaded · all 4 streams already at watermark horizon",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.sp,
                color = tokens.textMuted
            )
        } else if (!entry.errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.consoleBg)
                    .border(1.dp, tokens.statusError.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = entry.errorMessage,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = tokens.statusError
                )
            }
        }
    }
}

private fun formatHistoryTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    return SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()).format(Date(epochMs))
}

private fun formatHistoryDuration(ms: Long): String {
    if (ms < 1000L) return "${ms}ms"
    val sec = ms / 1000.0
    return if (sec < 60.0) String.format(Locale.US, "%.1fs", sec) else String.format(Locale.US, "%.1fm", sec / 60.0)
}

private fun formatHistoryBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

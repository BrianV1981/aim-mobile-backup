package com.example.smsbackuprestore.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smsbackuprestore.rcs.RcsRoleHelper
import com.example.smsbackuprestore.ui.components.AimGlassCard
import com.example.smsbackuprestore.ui.components.AimSectionLabel
import com.example.smsbackuprestore.ui.theme.AimMatrixBackground
import com.example.smsbackuprestore.ui.theme.InterFontFamily
import com.example.smsbackuprestore.ui.theme.JetBrainsMonoFamily
import com.example.smsbackuprestore.ui.theme.LocalAimTokens

private const val WSL_FIREWALL_CMD =
    "New-NetFirewallRule -DisplayName \"AIMDeltaReceiver8765\" -Direction Inbound -LocalPort 8765 -Protocol TCP -Action Allow -Profile Any"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserGuideScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalAimTokens.current

    fun copyCommand(label: String, command: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, command))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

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
                        Column {
                            Text(
                                text = "SOVEREIGN USER GUIDE",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 0.9.sp
                            )
                            Text(
                                text = "OFFLINE HANDBOOK · docs/USER_GUIDE.md",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = tokens.accent
                            )
                        }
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AimSectionLabel("1 · Device Isolation (X-AIM-Device-ID)")
                AimGlassCard {
                    GuideBodyText(
                        "Every upload is tagged with X-AIM-Device-ID so multiple handsets stay isolated under conversations/delta_inbox/<device_id>/.\n\n" +
                            "• dev-phone: Use for testing so production Daily Notes and LanceDB tables are never touched.\n" +
                            "• prod-primary: Use for your primary production phone once verified."
                    )
                }

                AimSectionLabel("2 · Home LAN & WSL2 Firewall")
                AimGlassCard {
                    GuideTitleText("Fastest Path for Large Catch-Ups")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Point Receiver Base URL to http://<LAN-IP>:8765 (for example http://192.168.4.20:8765). " +
                            "On Windows 11 + WSL2 Mirrored Networking, open inbound TCP port 8765 once in an elevated PowerShell window:"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    GuideCodeBox(WSL_FIREWALL_CMD)
                    Spacer(modifier = Modifier.height(8.dp))
                    CopyCommandButton(
                        label = "Copy PowerShell Firewall Rule",
                        onClick = { copyCommand("PowerShell rule", WSL_FIREWALL_CMD) }
                    )
                }

                AimSectionLabel("3 · Tailscale & Cloudflare Tunnel (100 MB Cap)")
                AimGlassCard(highlighted = true) {
                    GuideTitleText("Tailscale Mesh VPN (http://100.x.y.z:8765)")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Works from anywhere without opening home router ports. Disable 'Require Unmetered Wi-Fi' in Schedule if you want Tailscale syncing over cellular."
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    GuideTitleText("Cloudflare Tunnel (https://...) — 100 MB Upload Cap")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Cloudflare Free and Pro plans reject request bodies larger than 100 MB with HTTP 413 Payload Too Large.\n\n" +
                            "Recommended Streams settings behind Cloudflare:\n" +
                            "• Max MMS Media per Delta ZIP: 40 MB\n" +
                            "• Max Audio Batch Size per ZIP: 25 MB or 50 MB\n\n" +
                            "Watermarks never advance on HTTP 413, so lowering batch caps and retrying is always lossless."
                    )
                }

                AimSectionLabel("4 · Restricted Android-to-Android RCS")
                AimGlassCard {
                    GuideBodyText(
                        "Encrypted 1-on-1 Google Messages RCS rows are flagged Restricted by Android 14/15:\n\n" +
                            "• Option A (No PC): Enable 'Temporary Default SMS Switch' in Streams to temporarily switch during manual syncs, then restore Google Messages in 1 tap.\n" +
                            "• Option B (Recommended for Background Sync): Run this command once over USB or Wireless ADB so Google Messages stays default and RCS stays ON permanently:"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    GuideCodeBox(RcsRoleHelper.ADB_UNLOCK_COMMAND)
                    Spacer(modifier = Modifier.height(8.dp))
                    CopyCommandButton(
                        label = "Copy ADB RCS Unlock Command",
                        onClick = { copyCommand("ADB command", RcsRoleHelper.ADB_UNLOCK_COMMAND) }
                    )
                }

                AimSectionLabel("5 · TalkerACR Storage & Cutoff Dates")
                AimGlassCard {
                    GuideBodyText(
                        "• All Files Access: Fastest native path for /storage/emulated/0/TalkerACR/All (.amr recordings + .props JSON sidecars).\n" +
                            "• SAF Folder: Scoped read-only alternative for custom directories.\n" +
                            "• Baseline Cutoff Dates (YYYY-MM-DD): Set Messages Cutoff or Audio Cutoff before your first sync to skip thousands of historical files already archived on aim-calendar."
                    )
                }

                AimSectionLabel("6 · Instant Auto-Upload, Custom Schedule & Samsung Reliability")
                AimGlassCard {
                    GuideBodyText(
                        "• Instant Auto-Upload: Enable 'Upload on New Call or Text' in Schedule to arm Android's native ContentUriTrigger watcher. A 30s debounce lets TalkerACR finish saving .amr/.props audio and bundles rapid texts together.\n" +
                            "• Custom Schedule: Pick a preset (15m–24h) or tap Custom to enter any interval (>= 15 min) plus an optional 24h HH:mm Preferred Start Time.\n" +
                            "• Samsung One UI Deep Sleep: Tap 'Disable Battery Optimization' until the pill shows EXEMPT, and enable 'Failure Alert Notifications' (Android 13+) for silent-success alerts."
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun GuideTitleText(text: String) {
    val tokens = LocalAimTokens.current
    Text(
        text = text,
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        color = tokens.textPrimary
    )
}

@Composable
private fun GuideBodyText(text: String) {
    val tokens = LocalAimTokens.current
    Text(
        text = text,
        fontFamily = InterFontFamily,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = tokens.textSecondary
    )
}

@Composable
private fun GuideCodeBox(code: String) {
    val tokens = LocalAimTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tokens.consoleBg)
            .border(1.dp, tokens.borderHairline, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Text(
            text = code,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = tokens.accent
        )
    }
}

@Composable
private fun CopyCommandButton(label: String, onClick: () -> Unit) {
    val tokens = LocalAimTokens.current
    OutlinedButton(
        onClick = onClick,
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
            text = label,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = tokens.textPrimary
        )
    }
}

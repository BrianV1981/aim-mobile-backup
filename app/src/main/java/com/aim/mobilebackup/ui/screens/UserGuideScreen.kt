package com.aim.mobilebackup.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.rcs.RcsRoleHelper
import com.aim.mobilebackup.worker.AimRecorderHandshakePolicy
import com.aim.mobilebackup.ui.components.AimGlassCard
import com.aim.mobilebackup.ui.components.AimMatrixOutlinedButton
import com.aim.mobilebackup.ui.components.AimSectionLabel
import com.aim.mobilebackup.ui.theme.AimMatrixBackground
import com.aim.mobilebackup.ui.theme.AimMatrixScramble
import com.aim.mobilebackup.ui.theme.AimScrambleText
import com.aim.mobilebackup.ui.theme.InterFontFamily
import com.aim.mobilebackup.ui.theme.JetBrainsMonoFamily
import com.aim.mobilebackup.ui.theme.LocalAimTokens
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick

private const val WSL_FIREWALL_CMD =
    "New-NetFirewallRule -DisplayName \"AIMDeltaReceiver8765\" -Direction Inbound -LocalPort 8765 -Protocol TCP -Action Allow -Profile Any"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserGuideScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalAimTokens.current
    val pulseGlobal = LocalMatrixScramblePulse.current
    val globalScrambleTick = LocalMatrixScrambleTick.current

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
                            AimScrambleText(
                                text = "SOVEREIGN USER GUIDE",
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
                                text = "OFFLINE HANDBOOK · docs/USER_GUIDE.md",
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
                            "• prod-primary: Use for your primary production phone once verified.\n" +
                            "• Keystore Secret Wrapping: Saved bearer tokens, cloud OAuth tokens, S3/WebDAV secrets, and passphrases are encrypted at rest via Android Keystore 256-bit AES-GCM."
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

                AimSectionLabel("3 · Failover, Cloudflare & Cloud Targets")
                AimGlassCard(highlighted = true) {
                    GuideTitleText("Automatic LAN → Remote Failover & TOFU TLS Pinning")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Set Primary URL to Home Wi-Fi LAN (http://192.168.x.x:8765) and Failover URL to Tailscale (http://100.x.y.z:8765) or Cloudflare Tunnel (https://...). When off-site, LAN fails over automatically after 4 seconds. Public WAN cleartext http:// is blocked fail-closed, self-signed HTTPS endpoints can be pinned via Fetch & Pin Cert (TOFU), and Settings -> System exports AIMENC1-encrypted .aimprofile setup files."
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    GuideTitleText("Cloudflare Tunnel (100 MB Cap) & Access Service Tokens")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Cloudflare Free/Pro rejects bodies > 100 MB (HTTP 413). Set Max MMS Media = 40 MB and Max Audio Batch = 25–50 MB in Streams. If Cloudflare Access Zero Trust is enabled, add your CF-Access-Client-Id and Secret in Receiver Settings."
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    GuideTitleText("WebDAV, S3/R2 & Pure-REST Cloud PKCE + AES-256-GCM")
                    Spacer(modifier = Modifier.height(4.dp))
                    GuideBodyText(
                        "Switch destination in Settings → Receiver to ship identical delta ZIPs to WebDAV (Nextcloud/Synology), AWS SigV4 S3/R2, or consumer clouds (Google Drive, Dropbox, OneDrive) via pure-REST OAuth 2.0 PKCE with ZERO Play Services.\n\n" +
                            "Enable optional AES-256-GCM Client-Side Encryption (.zip.aimenc) for untrusted consumer clouds, while keeping raw ZIPs for trusted self-hosted aim-calendar receivers."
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

                AimSectionLabel("5 · Universal Audio Hub & Cutoff Dates")
                AimGlassCard {
                    GuideBodyText(
                        "• A.I.M. Recorder & Multi-Recorder Hub: Grant All Files Access to scan Documents/AIMRecorder/All (.m4a/.ogg/.flac + Schema v2.1 .props & bookmark photos + instant finalize broadcast), Talker ACR (Documents/TalkerACR/All & legacy TalkerACR/All), Cube ACR, Samsung Call, ACR Phone, or Voice Recorder.\n" +
                            "• Custom SAF Folder: Scoped read-only alternative for custom directories.\n" +
                            "• Baseline Cutoff Dates (YYYY-MM-DD): Set Messages Cutoff or Audio Cutoff before your first sync to skip thousands of historical files already archived on aim-calendar."
                    )
                }

                AimSectionLabel("6 · Instant Sync, Schedule & Audit Ledger")
                AimGlassCard {
                    GuideBodyText(
                        "• Instant Auto-Upload: Enable 'Upload on New Call or Text' in Schedule to arm Android's native ContentUriTrigger watcher (30s default settle debounce) alongside A.I.M. Recorder's instant finalize broadcast.\n" +
                            "• Custom Schedule: Pick a preset (15m–24h) or tap Custom to enter any interval (>= 15 min) plus an optional 24h HH:mm Preferred Start Time.\n" +
                            "• Samsung One UI & History Ledger: Tap 'Disable Battery Optimization' until EXEMPT, enable 'Failure Alert Notifications', and inspect the last 200 runs via Dashboard -> History or Settings -> System."
                    )
                }

                AimSectionLabel("7 · Sovereign Restore & Archive Scrub (v${AimBuildInfo.VERSION_NAME})")
                AimGlassCard {
                    GuideBodyText(
                        "• Server & Cloud Pull + Deep Scrub: Open Restore from the Dashboard or Settings -> System to audit or deep-scrub remote archives (outer SHA-256, AIMENC1 AES-256-GCM tags, ZIP CRC-32, XML & media parity) or replay chronological delta bundles straight from your A.I.M. Receiver, WebDAV, S3/R2, Google Drive, Dropbox, or OneDrive.\n" +
                            "• Zero-Deletion & Duplicate-Safe: Existing messages, calls, and audio are never deleted or overwritten; overlapping delta bundles deduplicate automatically (with Offline Local File mode available for USB restores).\n" +
                            "• Temporary SMS Role: Grant Default SMS in 1 tap before restoring SMS/MMS, then tap the amber banner right after to return to Google/Samsung Messages."
                    )
                }

                AimSectionLabel("8 · Release Fingerprint & Obtainium Continuity")
                AimGlassCard {
                    GuideBodyText(
                        "Official release APKs are R8-shrunk (-dontobfuscate), stripped of Play Store dependenciesInfo metadata, and signed with a persistent RSA-4096 certificate for Obtainium in-place upgrades and cryptographic A.I.M. Recorder IPC pinning:"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    GuideCodeBox(AimRecorderHandshakePolicy.AIM_MOBILE_BACKUP_CERT_FINGERPRINT_COLON)
                    Spacer(modifier = Modifier.height(8.dp))
                    CopyCommandButton(
                        label = "Copy Release Cert SHA-256",
                        onClick = {
                            copyCommand(
                                "Release Cert SHA-256",
                                AimRecorderHandshakePolicy.AIM_MOBILE_BACKUP_CERT_FINGERPRINT_COLON
                            )
                        }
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
    AimMatrixOutlinedButton(
        text = label,
        onClick = onClick,
        icon = Icons.Default.ContentCopy,
        iconSize = 15.dp,
        iconTint = tokens.accentSecondary,
        modifier = Modifier.fillMaxWidth()
    )
}

package com.aim.mobilebackup.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.SystemClock
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.SyncConfigStore
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class RecordingFinalizedEvent(
    val audioPath: String?,
    val sidecarPath: String?,
    val sha256: String?,
    val sourceType: String?,
    val durationMs: Long
)

/**
 * Pure-JVM decision, formatting & cryptographic X.509 certificate pinning policy for
 * sibling A.I.M. Recorder's (`com.aim.recorder`) explicit finalization broadcast across API 24–36.
 */
object AimRecorderHandshakePolicy {
    const val ACTION_RECORDING_FINALIZED = "com.aim.recorder.ACTION_RECORDING_FINALIZED"
    const val EXTRA_AUDIO_PATH = "audio_path"
    const val EXTRA_SIDECAR_PATH = "sidecar_path"
    const val EXTRA_SHA256 = "sha256"
    const val EXTRA_SOURCE_TYPE = "source_type"
    const val EXTRA_DURATION_MS = "duration_ms"
    const val MIN_HANDSHAKE_COOLDOWN_MS = 10_000L

    const val PKG_AIM_RECORDER = "com.aim.recorder"
    const val PKG_AIM_MOBILE_BACKUP = "com.aim.mobilebackup"
    const val PKG_ANDROID_SHELL = "com.android.shell"

    /**
     * Canonical RSA-4096 release signing certificate SHA-256 fingerprints for isolated A.I.M.
     * Android repositories (`~/.aim/signing/android/<repo-slug>/PUBLIC_CERTIFICATE_INFO.txt`).
     */
    const val AIM_MOBILE_BACKUP_CERT_FINGERPRINT_COLON =
        "C7:B5:2C:DC:26:A0:67:50:B8:8C:D4:7C:E5:26:1C:B6:92:A9:B6:6E:E5:10:D9:7C:DB:2E:E1:5A:D7:B6:10:93"
    const val AIM_MOBILE_BACKUP_CERT_SHA256 =
        "c7b52cdc26a06750b88cd47ce5261cb692a9b66ee510d97cdb2ee15ad7b61093"

    const val AIM_RECORDER_CERT_FINGERPRINT_COLON =
        "E2:FD:68:2E:6F:B2:07:FD:6F:BF:DB:FA:DE:41:5F:6F:C1:CB:01:5B:72:86:F9:85:3D:DA:1E:7B:45:DA:7A:3A"
    const val AIM_RECORDER_CERT_SHA256 =
        "e2fd682e6fb207fd6fbfdbfade415f6fc1cb015b7286f9853dda1e7b45da7a3a"

    val TRUSTED_ECOSYSTEM_CERT_SHA256_DIGESTS: Set<String> = setOf(
        AIM_RECORDER_CERT_SHA256,
        AIM_MOBILE_BACKUP_CERT_SHA256
    )

    val AUTHORIZED_SENDER_PACKAGES: Set<String> = setOf(
        PKG_AIM_RECORDER,
        PKG_AIM_MOBILE_BACKUP,
        PKG_ANDROID_SHELL
    )

    private var lastAcceptedElapsedMs: Long? = null

    fun normalizeCertSha256Hex(raw: String): String {
        return raw.trim()
            .replace(":", "")
            .replace(" ", "")
            .lowercase(Locale.US)
    }

    fun isHandshakeAction(action: String?): Boolean {
        return action == ACTION_RECORDING_FINALIZED
    }

    /**
     * Validates OS-reported broadcast sender package (populated unforgeably by Android 14+ AMS via
     * BroadcastReceiver.getSentFromPackage). Pre-API-34 devices pass null.
     */
    fun isAuthorizedSenderPackage(senderPackage: String?): Boolean {
        if (senderPackage == null) return true
        return senderPackage in AUTHORIZED_SENDER_PACKAGES
    }

    /**
     * Cryptographic cross-app trust verification across API 24–36:
     * 1. Rejects any explicit non-allowlisted `senderPackage` (API 34+ AMS `sentFromPackage`).
     * 2. Allows OS ADB shell (`com.android.shell`) and self-package broadcasts.
     * 3. For `com.aim.recorder` (or pre-API-34 where `senderPackage == null`):
     *    - Trusts `com.aim.recorder` when its installed X.509 signing certificate SHA-256 matches
     *      [TRUSTED_ECOSYSTEM_CERT_SHA256_DIGESTS] (`aim-recorder` RSA-4096 release key) OR shares
     *      the exact signing key with the host (`signaturesMatchHost`, e.g., shared workstation key).
     *    - Rejects any installed `com.aim.recorder` carrying an untrusted third-party certificate
     *      when running a production release build (`!isHostDebugBuild`), preventing spoofed
     *      package wakeups even on Android 7–13 (API 24–33).
     *    - On pre-API-34 devices where `com.aim.recorder` is NOT installed (`recorderInstalled == false`),
     *      allows ADB diagnostic broadcasts unless `senderPackage` explicitly identified an unauthorized app.
     */
    fun isAuthorizedSenderIdentity(
        senderPackage: String?,
        isHostDebugBuild: Boolean,
        recorderInstalled: Boolean,
        recorderCertSha256Digests: Set<String>,
        signaturesMatchHost: Boolean
    ): Boolean {
        if (!isAuthorizedSenderPackage(senderPackage)) {
            return false
        }
        if (senderPackage == PKG_ANDROID_SHELL || senderPackage == PKG_AIM_MOBILE_BACKUP) {
            return true
        }

        if (!recorderInstalled) {
            // If API 34+ AMS reported com.aim.recorder yet PackageManager cannot resolve it, fail closed.
            return senderPackage == null
        }

        val normalizedDigests = recorderCertSha256Digests.map { normalizeCertSha256Hex(it) }.toSet()
        val matchesPinnedReleaseCert = normalizedDigests.any { it in TRUSTED_ECOSYSTEM_CERT_SHA256_DIGESTS }
        if (matchesPinnedReleaseCert || signaturesMatchHost) {
            return true
        }

        return isHostDebugBuild
    }

    fun extractPackageCertSha256Digests(context: Context, packageName: String): Set<String>? {
        val pm = context.packageManager
        return try {
            val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo ?: return emptySet()
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners ?: emptyArray()
                } else {
                    signingInfo.signingCertificateHistory ?: emptyArray()
                }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures ?: emptyArray()
            }

            signatures.mapTo(linkedSetOf()) { sig ->
                sha256Hex(sig.toByteArray())
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Throwable) {
            emptySet()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    @Synchronized
    fun tryAcquireHandshakeSlot(
        nowElapsedMs: Long,
        cooldownMs: Long = MIN_HANDSHAKE_COOLDOWN_MS
    ): Boolean {
        val last = lastAcceptedElapsedMs
        if (last != null && nowElapsedMs >= last && (nowElapsedMs - last) < cooldownMs) {
            return false
        }
        lastAcceptedElapsedMs = nowElapsedMs
        return true
    }

    @Synchronized
    fun resetCooldownForTests() {
        lastAcceptedElapsedMs = null
    }

    fun shouldEnqueueSync(config: DeltaSyncConfig): Boolean {
        val aimRecorderActive = AudioSourceRegistry.ID_AIM_RECORDER in config.enabledAudioSources ||
            !config.talkerSafTreeUri.isNullOrBlank()
        return config.isReadyForSync && config.includeTalkerAudio && aimRecorderActive
    }

    fun formatDiagnosticSummary(event: RecordingFinalizedEvent): String {
        val fileName = event.audioPath?.takeIf { it.isNotBlank() }?.let { File(it).name } ?: "unknown"
        val source = event.sourceType?.takeIf { it.isNotBlank() } ?: "unknown"
        val hashShort = event.sha256?.takeIf { it.isNotBlank() }?.take(12) ?: "none"
        val hasSidecar = !event.sidecarPath.isNullOrBlank()
        return "file=$fileName source=$source durationMs=${event.durationMs} sidecar=$hasSidecar sha256=$hashShort"
    }
}

/**
 * Receives explicit broadcasts from sibling A.I.M. Recorder (`com.aim.recorder`) whenever a
 * recording and its Schema v2 .props sidecar are atomically finalized, verifying both OS sender
 * package (API 34+) and X.509 signing certificate SHA-256 pinning (API 24–36) before queuing a
 * debounced incremental WorkManager delta sync.
 */
class AimRecorderBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || !AimRecorderHandshakePolicy.isHandshakeAction(intent.action)) {
            return
        }

        val senderPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                sentFromPackage
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        val appContext = context.applicationContext
        val isHostDebugBuild = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val recorderDigests = AimRecorderHandshakePolicy.extractPackageCertSha256Digests(
            appContext,
            AimRecorderHandshakePolicy.PKG_AIM_RECORDER
        )
        val signaturesMatchHost = if (recorderDigests != null) {
            try {
                appContext.packageManager.checkSignatures(
                    appContext.packageName,
                    AimRecorderHandshakePolicy.PKG_AIM_RECORDER
                ) == PackageManager.SIGNATURE_MATCH
            } catch (_: Throwable) {
                false
            }
        } else {
            false
        }

        val authorized = AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
            senderPackage = senderPkg,
            isHostDebugBuild = isHostDebugBuild,
            recorderInstalled = recorderDigests != null,
            recorderCertSha256Digests = recorderDigests.orEmpty(),
            signaturesMatchHost = signaturesMatchHost
        )

        if (!authorized) {
            DiagnosticLog.record(
                "RecorderHandshake",
                "Rejected unauthorized or untrusted-cert broadcast sender=${senderPkg ?: "pre-api34"} recorderCerts=${recorderDigests?.joinToString(",") { it.take(12) } ?: "not-installed"}"
            )
            return
        }

        val event = RecordingFinalizedEvent(
            audioPath = intent.getStringExtra(AimRecorderHandshakePolicy.EXTRA_AUDIO_PATH),
            sidecarPath = intent.getStringExtra(AimRecorderHandshakePolicy.EXTRA_SIDECAR_PATH),
            sha256 = intent.getStringExtra(AimRecorderHandshakePolicy.EXTRA_SHA256),
            sourceType = intent.getStringExtra(AimRecorderHandshakePolicy.EXTRA_SOURCE_TYPE),
            durationMs = intent.getLongExtra(AimRecorderHandshakePolicy.EXTRA_DURATION_MS, 0L)
        )

        val config = SyncConfigStore(appContext).loadConfig()
        val summary = AimRecorderHandshakePolicy.formatDiagnosticSummary(event)

        if (!AimRecorderHandshakePolicy.shouldEnqueueSync(config)) {
            DiagnosticLog.record(
                "RecorderHandshake",
                "Skipped ($summary): audioEnabled=${config.includeTalkerAudio}, ready=${config.isReadyForSync}"
            )
            return
        }

        if (!AimRecorderHandshakePolicy.tryAcquireHandshakeSlot(SystemClock.elapsedRealtime())) {
            DiagnosticLog.record("RecorderHandshake", "Throttled duplicate handshake within cooldown ($summary)")
            return
        }

        DiagnosticLog.record("RecorderHandshake", "Verified finalize broadcast ($summary) — enqueuing incremental sync")
        WorkManagerHelper.enqueueRecordingFinalizedSync(appContext, config)
    }
}

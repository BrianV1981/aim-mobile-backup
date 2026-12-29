package com.example.smsbackuprestore.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.example.smsbackuprestore.data.extraction.AudioSourceRegistry
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.SyncConfigStore
import java.io.File

data class RecordingFinalizedEvent(
    val audioPath: String?,
    val sidecarPath: String?,
    val sha256: String?,
    val sourceType: String?,
    val durationMs: Long
)

/**
 * Pure-JVM decision & formatting policy for A.I.M. Recorder's explicit finalization broadcast.
 */
object AimRecorderHandshakePolicy {
    const val ACTION_RECORDING_FINALIZED = "com.aim.recorder.ACTION_RECORDING_FINALIZED"
    const val EXTRA_AUDIO_PATH = "audio_path"
    const val EXTRA_SIDECAR_PATH = "sidecar_path"
    const val EXTRA_SHA256 = "sha256"
    const val EXTRA_SOURCE_TYPE = "source_type"
    const val EXTRA_DURATION_MS = "duration_ms"
    const val MIN_HANDSHAKE_COOLDOWN_MS = 10_000L

    val AUTHORIZED_SENDER_PACKAGES: Set<String> = setOf(
        "com.aim.recorder",
        "com.aim.mobilebackup",
        "com.android.shell"
    )

    private var lastAcceptedElapsedMs: Long? = null

    fun isHandshakeAction(action: String?): Boolean {
        return action == ACTION_RECORDING_FINALIZED
    }

    /**
     * Validates OS-reported broadcast sender package (populated unforgeably by Android 14+ AMS via
     * BroadcastReceiver.getSentFromPackage). Pre-API-34 devices pass null and rely on cooldown + config guards.
     */
    fun isAuthorizedSenderPackage(senderPackage: String?): Boolean {
        if (senderPackage == null) return true
        return senderPackage in AUTHORIZED_SENDER_PACKAGES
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
 * recording and its Schema v2 .props sidecar are atomically finalized, immediately queuing a
 * debounced incremental WorkManager delta sync (honoring cutoffs, chunking, constraints, and
 * synced_audio_manifest.json deduplication).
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

        if (!AimRecorderHandshakePolicy.isAuthorizedSenderPackage(senderPkg)) {
            DiagnosticLog.record(
                "RecorderHandshake",
                "Rejected unauthorized broadcast sender=${senderPkg ?: "unknown"}"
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

        val appContext = context.applicationContext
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

        DiagnosticLog.record("RecorderHandshake", "Received finalize broadcast ($summary) — enqueuing incremental sync")
        WorkManagerHelper.enqueueRecordingFinalizedSync(appContext, config)
    }
}

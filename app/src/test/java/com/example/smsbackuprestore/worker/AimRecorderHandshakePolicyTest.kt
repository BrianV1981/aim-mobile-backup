package com.example.smsbackuprestore.worker

import com.example.smsbackuprestore.data.extraction.AudioSourceRegistry
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AimRecorderHandshakePolicyTest {

    private fun validConfig(includeAudio: Boolean = true): DeltaSyncConfig = DeltaSyncConfig(
        serverUrl = "http://192.168.4.20:8765",
        authToken = "secret-token-12345",
        deviceId = "dev-phone",
        includeTalkerAudio = includeAudio
    )

    @Test
    fun isHandshakeAction_matchesCanonicalAimRecorderActionOnly() {
        assertTrue(AimRecorderHandshakePolicy.isHandshakeAction("com.aim.recorder.ACTION_RECORDING_FINALIZED"))
        assertFalse(AimRecorderHandshakePolicy.isHandshakeAction(null))
        assertFalse(AimRecorderHandshakePolicy.isHandshakeAction(""))
        assertFalse(AimRecorderHandshakePolicy.isHandshakeAction("com.aim.recorder.OTHER"))
    }

    @Test
    fun shouldEnqueueSync_requiresReadyConfigAndEnabledAudioStream() {
        assertTrue(AimRecorderHandshakePolicy.shouldEnqueueSync(validConfig(includeAudio = true)))
        assertFalse(AimRecorderHandshakePolicy.shouldEnqueueSync(validConfig(includeAudio = false)))
        assertFalse(
            AimRecorderHandshakePolicy.shouldEnqueueSync(
                validConfig(includeAudio = true).copy(
                    enabledAudioSources = setOf(AudioSourceRegistry.ID_TALKER_ACR)
                )
            )
        )
        assertTrue(
            AimRecorderHandshakePolicy.shouldEnqueueSync(
                validConfig(includeAudio = true).copy(
                    enabledAudioSources = setOf(AudioSourceRegistry.ID_AIM_RECORDER)
                )
            )
        )
        assertFalse(
            AimRecorderHandshakePolicy.shouldEnqueueSync(
                validConfig(includeAudio = true).copy(deviceId = "")
            )
        )
        assertFalse(
            AimRecorderHandshakePolicy.shouldEnqueueSync(
                validConfig(includeAudio = true).copy(serverUrl = "")
            )
        )
    }

    @Test
    fun formatDiagnosticSummary_handlesFullAndMissingExtrasCleanly() {
        val full = AimRecorderHandshakePolicy.formatDiagnosticSummary(
            RecordingFinalizedEvent(
                audioPath = "/storage/emulated/0/Documents/AIMRecorder/All/phone_20261228-140000_17275550199.m4a",
                sidecarPath = "/storage/emulated/0/Documents/AIMRecorder/All/.props/phone_20261228-140000_17275550199.json",
                sha256 = "abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890",
                sourceType = "cellular",
                durationMs = 42_500L
            )
        )
        assertTrue(full.contains("file=phone_20261228-140000_17275550199.m4a"))
        assertTrue(full.contains("source=cellular"))
        assertTrue(full.contains("durationMs=42500"))
        assertTrue(full.contains("sidecar=true"))
        assertTrue(full.contains("sha256=abcdef123456"))

        val minimal = AimRecorderHandshakePolicy.formatDiagnosticSummary(
            RecordingFinalizedEvent(
                audioPath = null,
                sidecarPath = null,
                sha256 = null,
                sourceType = null,
                durationMs = 0L
            )
        )
        assertTrue(minimal.contains("file=unknown"))
        assertTrue(minimal.contains("source=unknown"))
        assertTrue(minimal.contains("sidecar=false"))
        assertTrue(minimal.contains("sha256=none"))
    }

    @Test
    fun isAuthorizedSenderPackage_allowsAimRecorderSelfAndAdbShellWhileRejectingUntrustedPackages() {
        // Android 14+ (API 34+) OS-populated sender packages
        assertTrue(AimRecorderHandshakePolicy.isAuthorizedSenderPackage("com.aim.recorder"))
        assertTrue(AimRecorderHandshakePolicy.isAuthorizedSenderPackage("com.aim.mobilebackup"))
        assertTrue(AimRecorderHandshakePolicy.isAuthorizedSenderPackage("com.android.shell"))
        // Pre-API-34 fallback (sentFromPackage unavailable -> null)
        assertTrue(AimRecorderHandshakePolicy.isAuthorizedSenderPackage(null))

        // Untrusted third-party packages are rejected
        assertFalse(AimRecorderHandshakePolicy.isAuthorizedSenderPackage("com.untrusted.spammer"))
        assertFalse(AimRecorderHandshakePolicy.isAuthorizedSenderPackage(""))
    }

    @Test
    fun tryAcquireHandshakeSlot_enforcesCooldownWindowAgainstNuisanceBroadcastBursts() {
        AimRecorderHandshakePolicy.resetCooldownForTests()
        try {
            assertTrue(AimRecorderHandshakePolicy.tryAcquireHandshakeSlot(nowElapsedMs = 100_000L, cooldownMs = 10_000L))
            // Duplicate bursts within 10s are throttled
            assertFalse(AimRecorderHandshakePolicy.tryAcquireHandshakeSlot(nowElapsedMs = 100_500L, cooldownMs = 10_000L))
            assertFalse(AimRecorderHandshakePolicy.tryAcquireHandshakeSlot(nowElapsedMs = 109_999L, cooldownMs = 10_000L))
            // Allowed again once cooldown elapses
            assertTrue(AimRecorderHandshakePolicy.tryAcquireHandshakeSlot(nowElapsedMs = 110_000L, cooldownMs = 10_000L))
        } finally {
            AimRecorderHandshakePolicy.resetCooldownForTests()
        }
    }
}

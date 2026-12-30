package com.aim.mobilebackup.data.state

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aim.mobilebackup.data.crypto.AndroidKeystoreSecretCipher
import com.aim.mobilebackup.data.crypto.AtRestSecretCodec
import com.aim.mobilebackup.data.crypto.JvmAesGcmSecretCipher
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncDestinationType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncConfigStoreRobolectricTest {

    private lateinit var context: Context
    private lateinit var testCodec: AtRestSecretCodec

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SyncConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        testCodec = AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())
        AndroidKeystoreSecretCipher.setTestCodecOverride(testCodec)
    }

    @After
    fun tearDown() {
        AndroidKeystoreSecretCipher.setTestCodecOverride(null)
    }

    @Test
    fun legacyPlaintextPrefs_autoMigratesAllFiveSecretsToAimKs1InPlaceAndIsIdempotent() {
        val rawPrefs = context.getSharedPreferences(SyncConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putString("sync_destination_type", "s3")
            .putString("aim_connect_url", "http://192.168.4.20:8765")
            .putString("aim_connect_token", "legacy-plaintext-m2m-token")
            .putString("cf_access_client_id", "cf-id.access")
            .putString("cf_access_client_secret", "legacy-plaintext-cf-secret")
            .putString("webdav_password", "legacy-plaintext-webdav-pass")
            .putString("s3_secret_access_key", "legacy-plaintext-s3-secret")
            .putBoolean("encrypt_uploads", true)
            .putString("encryption_passphrase", "legacy-plaintext-aimenc-passphrase")
            .putString("aim_device_id", "dev-phone")
            .putString("enabled_audio_sources", "aim_recorder,talker_acr,cube_acr")
            .putString("aim_ui_theme", "cyber")
            .commit()

        val store = SyncConfigStore(context)
        val migrated = store.loadConfig()

        // 1. Returned config transparently unwraps all 5 legacy plaintext secrets
        assertEquals(SyncDestinationType.S3, migrated.destinationType)
        assertEquals("legacy-plaintext-m2m-token", migrated.authToken)
        assertEquals("legacy-plaintext-cf-secret", migrated.cfAccessClientSecret)
        assertEquals("legacy-plaintext-webdav-pass", migrated.webDavPassword)
        assertEquals("legacy-plaintext-s3-secret", migrated.s3SecretAccessKey)
        assertEquals("legacy-plaintext-aimenc-passphrase", migrated.encryptionPassphrase)
        assertEquals(
            setOf(
                AudioSourceRegistry.ID_AIM_RECORDER,
                AudioSourceRegistry.ID_TALKER_ACR,
                AudioSourceRegistry.ID_CUBE_ACR
            ),
            migrated.enabledAudioSources
        )
        assertEquals("cyber", migrated.uiTheme)

        // 2. Underlying SharedPreferences XML now holds aimks1: AES-256-GCM envelopes (zero plaintext left on disk)
        val secretKeys = listOf(
            "aim_connect_token",
            "cf_access_client_secret",
            "webdav_password",
            "s3_secret_access_key",
            "encryption_passphrase"
        )
        for (key in secretKeys) {
            val rawStored = rawPrefs.getString(key, "").orEmpty()
            assertTrue("Expected key '$key' to be rewritten as aimks1: envelope, got '$rawStored'", AtRestSecretCodec.isEncryptedEnvelope(rawStored))
            assertFalse("Plaintext leaked in SharedPreferences for '$key'", rawStored.contains("legacy-plaintext"))
        }

        // 3. Subsequent loadConfig() unwraps aimks1: envelopes cleanly without double-encrypting
        val secondRead = SyncConfigStore(context).loadConfig()
        assertEquals(migrated, secondRead)
    }

    @Test
    fun saveAndLoadConfig_roundTripsAllFieldsNormalizesSpkiPinAndWrapsSecretsAtRest() {
        val rawBase64Spki = "A".repeat(43) + "="
        val input = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = " https://sync.aim.internal:8765 ",
            secondaryServerUrl = " https://failover.aim.example.com ",
            authToken = "bearer-token-alpha",
            cfAccessClientId = "cf-client-id",
            cfAccessClientSecret = "cf-client-secret-beta",
            webDavUrl = "https://nas.aim.example.com/remote.php/dav/files/brian",
            webDavUsername = "brian",
            webDavPassword = "webdav-secret-password",
            s3EndpointUrl = "https://s3.us-east-1.amazonaws.com",
            s3Bucket = "aim-sovereign-vault",
            s3Region = "us-east-1",
            s3AccessKeyId = "AKIA_SOVEREIGN",
            s3SecretAccessKey = "s3-super-secret-key",
            s3KeyPrefix = "mobile/s23",
            tlsPinnedSpkiSha256 = rawBase64Spki, // omit "sha256/" prefix to verify canonical normalization
            oauthClientId = "oauth-pkce-client",
            cloudFolderName = "AIM-Custom-Vault",
            encryptUploads = true,
            encryptionPassphrase = "aimenc1-vault-passphrase",
            deviceId = "dev-phone",
            includeMmsMedia = true,
            includeTalkerAudio = true,
            enabledAudioSources = setOf(AudioSourceRegistry.ID_AIM_RECORDER, AudioSourceRegistry.ID_SAMSUNG_CALL),
            talkerSafTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
            telemetryBaselineCutoffDate = "2026-01-01",
            audioBaselineCutoffDate = "2026-02-15",
            maxMmsMediaBatchBytes = 40L * 1024L * 1024L,
            maxAudioBatchBytes = 30L * 1024L * 1024L,
            maxAudioBatchCount = 15,
            autoSyncEnabled = true,
            syncIntervalMinutes = 180L,
            preferredSyncTimeHhMm = "03:15",
            instantSyncEnabled = true,
            instantSyncDebounceSeconds = 45L,
            requireUnmeteredWifi = false,
            requireBatteryNotLow = true,
            requireCharging = true,
            biometricEnabled = true,
            uiTheme = "amber",
            manualDefaultSmsForRcs = true
        )

        val writerStore = SyncConfigStore(context)
        writerStore.saveConfig(input)

        val rawPrefs = context.getSharedPreferences(SyncConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue(AtRestSecretCodec.isEncryptedEnvelope(rawPrefs.getString("aim_connect_token", "").orEmpty()))
        assertTrue(AtRestSecretCodec.isEncryptedEnvelope(rawPrefs.getString("encryption_passphrase", "").orEmpty()))

        val loaded = SyncConfigStore(context).loadConfig()
        assertEquals("https://sync.aim.internal:8765", loaded.serverUrl)
        assertEquals("https://failover.aim.example.com", loaded.secondaryServerUrl)
        assertEquals("sha256/$rawBase64Spki", loaded.tlsPinnedSpkiSha256)
        assertEquals("bearer-token-alpha", loaded.authToken)
        assertEquals("cf-client-secret-beta", loaded.cfAccessClientSecret)
        assertEquals("webdav-secret-password", loaded.webDavPassword)
        assertEquals("s3-super-secret-key", loaded.s3SecretAccessKey)
        assertEquals("aimenc1-vault-passphrase", loaded.encryptionPassphrase)
        assertEquals("dev-phone", loaded.deviceId)
        assertEquals(setOf(AudioSourceRegistry.ID_AIM_RECORDER, AudioSourceRegistry.ID_SAMSUNG_CALL), loaded.enabledAudioSources)
        assertEquals("2026-01-01", loaded.telemetryBaselineCutoffDate)
        assertEquals("2026-02-15", loaded.audioBaselineCutoffDate)
        assertEquals(40L * 1024L * 1024L, loaded.maxMmsMediaBatchBytes)
        assertEquals(30L * 1024L * 1024L, loaded.maxAudioBatchBytes)
        assertEquals(15, loaded.maxAudioBatchCount)
        assertTrue(loaded.autoSyncEnabled)
        assertEquals(180L, loaded.syncIntervalMinutes)
        assertEquals("03:15", loaded.preferredSyncTimeHhMm)
        assertTrue(loaded.instantSyncEnabled)
        assertEquals(45L, loaded.instantSyncDebounceSeconds)
        assertFalse(loaded.requireUnmeteredWifi)
        assertTrue(loaded.requireBatteryNotLow)
        assertTrue(loaded.requireCharging)
        assertTrue(loaded.biometricEnabled)
        assertEquals("amber", loaded.uiTheme)
        assertTrue(loaded.manualDefaultSmsForRcs)
    }
}

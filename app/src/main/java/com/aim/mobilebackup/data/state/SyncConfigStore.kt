package com.aim.mobilebackup.data.state

import android.content.Context
import android.content.SharedPreferences
import com.aim.mobilebackup.data.auth.OAuthTokenStore
import com.aim.mobilebackup.data.crypto.AndroidKeystoreSecretCipher
import com.aim.mobilebackup.data.crypto.AtRestSecretCodec
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.sync.SovereignTransportSecurityPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

class SyncConfigStore(
    private val context: Context,
    private val secretCodec: AtRestSecretCodec = AndroidKeystoreSecretCipher.createCodec()
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun readSecretWithAutoMigration(
        key: String,
        migrationEditor: SharedPreferences.Editor,
        migratedCount: IntArray
    ): String {
        val stored = prefs.getString(key, "") ?: ""
        if (stored.isEmpty()) return ""
        return try {
            val decoded = secretCodec.decode(stored)
            if (decoded.wasLegacyPlaintext && decoded.plaintext.isNotEmpty()) {
                migrationEditor.putString(key, secretCodec.encode(decoded.plaintext))
                migratedCount[0]++
            }
            decoded.plaintext
        } catch (e: Exception) {
            DiagnosticLog.recordError("ConfigStore", "Failed to unwrap at-rest secret for key=$key", e)
            ""
        }
    }

    private fun encodeSecretSafely(key: String, plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return try {
            secretCodec.encode(plaintext)
        } catch (e: Exception) {
            DiagnosticLog.recordError("ConfigStore", "Failed to encrypt at-rest secret for key=$key", e)
            plaintext
        }
    }

    fun loadConfig(): DeltaSyncConfig {
        val destKey = prefs.getString(KEY_DESTINATION_TYPE, "aim_http") ?: "aim_http"
        val destType = when (destKey.lowercase()) {
            "webdav" -> SyncDestinationType.WEBDAV
            "s3" -> SyncDestinationType.S3
            "google_drive" -> SyncDestinationType.GOOGLE_DRIVE
            "dropbox" -> SyncDestinationType.DROPBOX
            "onedrive" -> SyncDestinationType.ONEDRIVE
            else -> SyncDestinationType.AIM_HTTP
        }
        val migrationEditor = prefs.edit()
        val migratedCount = intArrayOf(0)
        val authToken = readSecretWithAutoMigration(KEY_AUTH_TOKEN, migrationEditor, migratedCount)
        val cfAccessSecret = readSecretWithAutoMigration(KEY_CF_ACCESS_CLIENT_SECRET, migrationEditor, migratedCount)
        val webDavPassword = readSecretWithAutoMigration(KEY_WEBDAV_PASSWORD, migrationEditor, migratedCount)
        val s3SecretKey = readSecretWithAutoMigration(KEY_S3_SECRET_ACCESS_KEY, migrationEditor, migratedCount)
        val encryptionPassphrase = readSecretWithAutoMigration(KEY_ENCRYPTION_PASSPHRASE, migrationEditor, migratedCount)
        if (migratedCount[0] > 0) {
            migrationEditor.apply()
            DiagnosticLog.record("ConfigStore", "Migrated ${migratedCount[0]} legacy secret(s) to Keystore AES-GCM")
        }

        return DeltaSyncConfig(
            destinationType = destType,
            serverUrl = prefs.getString(KEY_SERVER_URL, "") ?: "",
            secondaryServerUrl = prefs.getString(KEY_SECONDARY_SERVER_URL, "") ?: "",
            authToken = authToken,
            cfAccessClientId = prefs.getString(KEY_CF_ACCESS_CLIENT_ID, "") ?: "",
            cfAccessClientSecret = cfAccessSecret,
            webDavUrl = prefs.getString(KEY_WEBDAV_URL, "") ?: "",
            webDavUsername = prefs.getString(KEY_WEBDAV_USERNAME, "") ?: "",
            webDavPassword = webDavPassword,
            s3EndpointUrl = prefs.getString(KEY_S3_ENDPOINT_URL, "") ?: "",
            s3Bucket = prefs.getString(KEY_S3_BUCKET, "") ?: "",
            s3Region = prefs.getString(KEY_S3_REGION, "auto") ?: "auto",
            s3AccessKeyId = prefs.getString(KEY_S3_ACCESS_KEY_ID, "") ?: "",
            s3SecretAccessKey = s3SecretKey,
            s3KeyPrefix = prefs.getString(KEY_S3_KEY_PREFIX, "") ?: "",
            tlsPinnedSpkiSha256 = prefs.getString(KEY_TLS_PINNED_SPKI_SHA256, "") ?: "",
            oauthClientId = prefs.getString(KEY_OAUTH_CLIENT_ID, "") ?: "",
            cloudFolderName = prefs.getString(KEY_CLOUD_FOLDER_NAME, "AIM-Mobile-Backup") ?: "AIM-Mobile-Backup",
            encryptUploads = prefs.getBoolean(KEY_ENCRYPT_UPLOADS, false),
            encryptionPassphrase = encryptionPassphrase,
            deviceId = prefs.getString(KEY_DEVICE_ID, "") ?: "",
            includeMmsMedia = prefs.getBoolean(KEY_INCLUDE_MMS_MEDIA, true),
            includeTalkerAudio = prefs.getBoolean(KEY_INCLUDE_TALKER_AUDIO, true),
            enabledAudioSources = if (prefs.contains(KEY_ENABLED_AUDIO_SOURCES)) {
                AudioSourceRegistry.decodeEnabledIdsCsv(prefs.getString(KEY_ENABLED_AUDIO_SOURCES, ""))
            } else {
                AudioSourceRegistry.DEFAULT_ENABLED_IDS
            },
            talkerSafTreeUri = prefs.getString(KEY_TALKER_SAF_URI, null)?.takeIf { it.isNotBlank() },
            telemetryBaselineCutoffDate = prefs.getString(KEY_TELEMETRY_CUTOFF_DATE, "") ?: "",
            audioBaselineCutoffDate = prefs.getString(KEY_AUDIO_CUTOFF_DATE, "") ?: "",
            maxMmsMediaBatchBytes = prefs.getLong(
                KEY_MAX_MMS_MEDIA_BATCH_BYTES,
                DeltaSyncConfig.DEFAULT_MAX_MMS_MEDIA_BATCH_BYTES
            ),
            maxAudioBatchBytes = prefs.getLong(
                KEY_MAX_AUDIO_BATCH_BYTES,
                DeltaSyncConfig.DEFAULT_MAX_AUDIO_BATCH_BYTES
            ),
            maxAudioBatchCount = prefs.getInt(
                KEY_MAX_AUDIO_BATCH_COUNT,
                DeltaSyncConfig.DEFAULT_MAX_AUDIO_BATCH_COUNT
            ),
            autoSyncEnabled = prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false),
            syncIntervalMinutes = prefs.getLong(KEY_SYNC_INTERVAL_MINUTES, 60L),
            preferredSyncTimeHhMm = prefs.getString(KEY_PREFERRED_SYNC_TIME, "") ?: "",
            instantSyncEnabled = prefs.getBoolean(KEY_INSTANT_SYNC_ENABLED, false),
            instantSyncDebounceSeconds = prefs.getLong(
                KEY_INSTANT_SYNC_DEBOUNCE_SECONDS,
                DeltaSyncConfig.DEFAULT_INSTANT_SYNC_DEBOUNCE_SECONDS
            ),
            requireUnmeteredWifi = prefs.getBoolean(KEY_REQUIRE_WIFI, true),
            requireBatteryNotLow = prefs.getBoolean(KEY_REQUIRE_BATTERY_NOT_LOW, true),
            requireCharging = prefs.getBoolean(KEY_REQUIRE_CHARGING, false),
            biometricEnabled = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false),
            uiTheme = prefs.getString(KEY_UI_THEME, "emerald") ?: "emerald",
            manualDefaultSmsForRcs = prefs.getBoolean(KEY_MANUAL_DEFAULT_SMS_RCS, false)
        )
    }

    fun saveConfig(config: DeltaSyncConfig) {
        val destKey = when (config.destinationType) {
            SyncDestinationType.AIM_HTTP -> "aim_http"
            SyncDestinationType.WEBDAV -> "webdav"
            SyncDestinationType.S3 -> "s3"
            SyncDestinationType.GOOGLE_DRIVE -> "google_drive"
            SyncDestinationType.DROPBOX -> "dropbox"
            SyncDestinationType.ONEDRIVE -> "onedrive"
        }
        prefs.edit()
            .putString(KEY_DESTINATION_TYPE, destKey)
            .putString(KEY_SERVER_URL, config.serverUrl.trim())
            .putString(KEY_SECONDARY_SERVER_URL, config.secondaryServerUrl.trim())
            .putString(KEY_AUTH_TOKEN, encodeSecretSafely(KEY_AUTH_TOKEN, config.authToken.trim()))
            .putString(KEY_CF_ACCESS_CLIENT_ID, config.cfAccessClientId.trim())
            .putString(KEY_CF_ACCESS_CLIENT_SECRET, encodeSecretSafely(KEY_CF_ACCESS_CLIENT_SECRET, config.cfAccessClientSecret.trim()))
            .putString(KEY_WEBDAV_URL, config.webDavUrl.trim())
            .putString(KEY_WEBDAV_USERNAME, config.webDavUsername.trim())
            .putString(KEY_WEBDAV_PASSWORD, encodeSecretSafely(KEY_WEBDAV_PASSWORD, config.webDavPassword.trim()))
            .putString(KEY_S3_ENDPOINT_URL, config.s3EndpointUrl.trim())
            .putString(KEY_S3_BUCKET, config.s3Bucket.trim())
            .putString(KEY_S3_REGION, config.s3Region.trim().ifBlank { "auto" })
            .putString(KEY_S3_ACCESS_KEY_ID, config.s3AccessKeyId.trim())
            .putString(KEY_S3_SECRET_ACCESS_KEY, encodeSecretSafely(KEY_S3_SECRET_ACCESS_KEY, config.s3SecretAccessKey.trim()))
            .putString(KEY_S3_KEY_PREFIX, config.s3KeyPrefix.trim())
            .putString(
                KEY_TLS_PINNED_SPKI_SHA256,
                SovereignTransportSecurityPolicy.normalizeSpkiPinOrNull(config.tlsPinnedSpkiSha256)
                    ?: config.tlsPinnedSpkiSha256.trim()
            )
            .putString(KEY_OAUTH_CLIENT_ID, config.oauthClientId.trim())
            .putString(KEY_CLOUD_FOLDER_NAME, config.cloudFolderName.trim().ifBlank { "AIM-Mobile-Backup" })
            .putBoolean(KEY_ENCRYPT_UPLOADS, config.encryptUploads)
            .putString(KEY_ENCRYPTION_PASSPHRASE, encodeSecretSafely(KEY_ENCRYPTION_PASSPHRASE, config.encryptionPassphrase))
            .putString(KEY_DEVICE_ID, config.deviceId.trim())
            .putBoolean(KEY_INCLUDE_MMS_MEDIA, config.includeMmsMedia)
            .putBoolean(KEY_INCLUDE_TALKER_AUDIO, config.includeTalkerAudio)
            .putString(KEY_ENABLED_AUDIO_SOURCES, AudioSourceRegistry.encodeEnabledIdsCsv(config.enabledAudioSources))
            .putString(KEY_TALKER_SAF_URI, config.talkerSafTreeUri ?: "")
            .putString(KEY_TELEMETRY_CUTOFF_DATE, config.telemetryBaselineCutoffDate.trim())
            .putString(KEY_AUDIO_CUTOFF_DATE, config.audioBaselineCutoffDate.trim())
            .putLong(KEY_MAX_MMS_MEDIA_BATCH_BYTES, config.maxMmsMediaBatchBytes)
            .putLong(KEY_MAX_AUDIO_BATCH_BYTES, config.maxAudioBatchBytes)
            .putInt(KEY_MAX_AUDIO_BATCH_COUNT, config.maxAudioBatchCount)
            .putBoolean(KEY_AUTO_SYNC_ENABLED, config.autoSyncEnabled)
            .putLong(KEY_SYNC_INTERVAL_MINUTES, config.syncIntervalMinutes)
            .putString(KEY_PREFERRED_SYNC_TIME, config.preferredSyncTimeHhMm.trim())
            .putBoolean(KEY_INSTANT_SYNC_ENABLED, config.instantSyncEnabled)
            .putLong(KEY_INSTANT_SYNC_DEBOUNCE_SECONDS, config.instantSyncDebounceSeconds)
            .putBoolean(KEY_REQUIRE_WIFI, config.requireUnmeteredWifi)
            .putBoolean(KEY_REQUIRE_BATTERY_NOT_LOW, config.requireBatteryNotLow)
            .putBoolean(KEY_REQUIRE_CHARGING, config.requireCharging)
            .putBoolean(KEY_BIOMETRIC_ENABLED, config.biometricEnabled)
            .putString(KEY_UI_THEME, config.uiTheme)
            .putBoolean(KEY_MANUAL_DEFAULT_SMS_RCS, config.manualDefaultSmsForRcs)
            .apply()
        _configRevision.update { it + 1L }
    }

    fun createWatermarkStore(): WatermarkStore {
        return WatermarkStore(File(context.filesDir, STATE_DIR_NAME))
    }

    fun createSyncHistoryStore(): SyncHistoryStore {
        return SyncHistoryStore(File(context.filesDir, STATE_DIR_NAME))
    }

    fun createOAuthTokenStore(): OAuthTokenStore {
        return OAuthTokenStore(File(context.filesDir, STATE_DIR_NAME), secretCodec)
    }

    companion object {
        const val PREFS_NAME = "sms_prefs"
        const val STATE_DIR_NAME = "aim_delta_state"

        private val _configRevision = MutableStateFlow(0L)
        val configRevision: StateFlow<Long> = _configRevision.asStateFlow()

        // Preserves existing aim_connect_url / aim_connect_token keys for smooth upgrade
        private const val KEY_DESTINATION_TYPE = "sync_destination_type"
        private const val KEY_SERVER_URL = "aim_connect_url"
        private const val KEY_SECONDARY_SERVER_URL = "aim_secondary_server_url"
        private const val KEY_AUTH_TOKEN = "aim_connect_token"
        private const val KEY_CF_ACCESS_CLIENT_ID = "cf_access_client_id"
        private const val KEY_CF_ACCESS_CLIENT_SECRET = "cf_access_client_secret"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USERNAME = "webdav_username"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_S3_ENDPOINT_URL = "s3_endpoint_url"
        private const val KEY_S3_BUCKET = "s3_bucket"
        private const val KEY_S3_REGION = "s3_region"
        private const val KEY_S3_ACCESS_KEY_ID = "s3_access_key_id"
        private const val KEY_S3_SECRET_ACCESS_KEY = "s3_secret_access_key"
        private const val KEY_S3_KEY_PREFIX = "s3_key_prefix"
        private const val KEY_TLS_PINNED_SPKI_SHA256 = "tls_pinned_spki_sha256"
        private const val KEY_OAUTH_CLIENT_ID = "oauth_client_id"
        private const val KEY_CLOUD_FOLDER_NAME = "cloud_folder_name"
        private const val KEY_ENCRYPT_UPLOADS = "encrypt_uploads"
        private const val KEY_ENCRYPTION_PASSPHRASE = "encryption_passphrase"
        private const val KEY_DEVICE_ID = "aim_device_id"
        private const val KEY_INCLUDE_MMS_MEDIA = "include_mms_media"
        private const val KEY_INCLUDE_TALKER_AUDIO = "include_talker_audio"
        private const val KEY_ENABLED_AUDIO_SOURCES = "enabled_audio_sources"
        private const val KEY_TALKER_SAF_URI = "talker_saf_tree_uri"
        private const val KEY_TELEMETRY_CUTOFF_DATE = "telemetry_baseline_cutoff_date"
        private const val KEY_AUDIO_CUTOFF_DATE = "audio_baseline_cutoff_date"
        private const val KEY_MAX_MMS_MEDIA_BATCH_BYTES = "max_mms_media_batch_bytes"
        private const val KEY_MAX_AUDIO_BATCH_BYTES = "max_audio_batch_bytes"
        private const val KEY_MAX_AUDIO_BATCH_COUNT = "max_audio_batch_count"
        private const val KEY_AUTO_SYNC_ENABLED = "auto_backup_enabled"
        private const val KEY_SYNC_INTERVAL_MINUTES = "auto_sync_interval_minutes"
        private const val KEY_PREFERRED_SYNC_TIME = "preferred_sync_time_hhmm"
        private const val KEY_INSTANT_SYNC_ENABLED = "instant_sync_enabled"
        private const val KEY_INSTANT_SYNC_DEBOUNCE_SECONDS = "instant_sync_debounce_seconds"
        private const val KEY_REQUIRE_WIFI = "auto_backup_wifi"
        private const val KEY_REQUIRE_BATTERY_NOT_LOW = "auto_backup_battery_not_low"
        private const val KEY_REQUIRE_CHARGING = "auto_backup_charging"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_UI_THEME = "aim_ui_theme"
        private const val KEY_MANUAL_DEFAULT_SMS_RCS = "manual_default_sms_for_rcs"
    }
}

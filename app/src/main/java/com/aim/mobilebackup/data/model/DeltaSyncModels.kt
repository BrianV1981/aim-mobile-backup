package com.aim.mobilebackup.data.model

import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.sync.EndpointSecurityProfile
import com.aim.mobilebackup.data.sync.SovereignTransportSecurityPolicy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object DeviceIdValidator {
    private val SLUG_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}$")

    fun isValid(deviceId: String): Boolean = SLUG_REGEX.matches(deviceId.trim())

    fun sanitizeOrNull(deviceId: String): String? {
        val trimmed = deviceId.trim()
        return if (isValid(trimmed)) trimmed else null
    }
}

@Serializable
enum class SyncDestinationType {
    @SerialName("aim_http") AIM_HTTP,
    @SerialName("webdav") WEBDAV,
    @SerialName("s3") S3,
    @SerialName("google_drive") GOOGLE_DRIVE,
    @SerialName("dropbox") DROPBOX,
    @SerialName("onedrive") ONEDRIVE
}

@Serializable
data class DeltaSyncConfig(
    val destinationType: SyncDestinationType = SyncDestinationType.AIM_HTTP,
    val serverUrl: String = "",
    val secondaryServerUrl: String = "",
    val authToken: String = "",
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    val webDavUrl: String = "",
    val webDavUsername: String = "",
    val webDavPassword: String = "",
    val s3EndpointUrl: String = "",
    val s3Bucket: String = "",
    val s3Region: String = "auto",
    val s3AccessKeyId: String = "",
    val s3SecretAccessKey: String = "",
    val s3KeyPrefix: String = "",
    val tlsPinnedSpkiSha256: String = "",
    val oauthClientId: String = "",
    val cloudFolderName: String = "AIM-Mobile-Backup",
    val encryptUploads: Boolean = false,
    val encryptionPassphrase: String = "",
    val deviceId: String = "",
    val includeMmsMedia: Boolean = true,
    val includeTalkerAudio: Boolean = true,
    val enabledAudioSources: Set<String> = AudioSourceRegistry.DEFAULT_ENABLED_IDS,
    val talkerSafTreeUri: String? = null,
    val telemetryBaselineCutoffDate: String = "",
    val audioBaselineCutoffDate: String = "",
    val maxMmsMediaBatchBytes: Long = DEFAULT_MAX_MMS_MEDIA_BATCH_BYTES,
    val maxAudioBatchBytes: Long = DEFAULT_MAX_AUDIO_BATCH_BYTES,
    val maxAudioBatchCount: Int = DEFAULT_MAX_AUDIO_BATCH_COUNT,
    val autoSyncEnabled: Boolean = false,
    val syncIntervalMinutes: Long = 60L,
    val preferredSyncTimeHhMm: String = "",
    val instantSyncEnabled: Boolean = false,
    val instantSyncDebounceSeconds: Long = DEFAULT_INSTANT_SYNC_DEBOUNCE_SECONDS,
    val requireUnmeteredWifi: Boolean = true,
    val requireBatteryNotLow: Boolean = true,
    val requireCharging: Boolean = false,
    val biometricEnabled: Boolean = false,
    val uiTheme: String = "emerald",
    val manualDefaultSmsForRcs: Boolean = false
) {
    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        when (destinationType) {
            SyncDestinationType.AIM_HTTP -> {
                val trimmedUrl = serverUrl.trim()
                if (trimmedUrl.isBlank() || (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://"))) {
                    errors.add("Server URL must start with http:// or https://")
                } else {
                    SovereignTransportSecurityPolicy.validateUrlErrorMessage(
                        trimmedUrl,
                        EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
                    )?.let { errors.add(it) }
                }
                val trimmedSecondary = secondaryServerUrl.trim()
                if (trimmedSecondary.isNotBlank()) {
                    if (!trimmedSecondary.startsWith("http://") && !trimmedSecondary.startsWith("https://")) {
                        errors.add("Failover URL must start with http:// or https://")
                    } else {
                        SovereignTransportSecurityPolicy.validateUrlErrorMessage(
                            trimmedSecondary,
                            EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
                        )?.let { errors.add("Failover URL: $it") }
                    }
                }
                if (authToken.isBlank()) {
                    errors.add("Auth token is required")
                }
                val hasCfId = cfAccessClientId.isNotBlank()
                val hasCfSecret = cfAccessClientSecret.isNotBlank()
                if (hasCfId != hasCfSecret) {
                    errors.add("Cloudflare Access requires both Client ID and Client Secret")
                }
            }
            SyncDestinationType.WEBDAV -> {
                val trimmedDav = webDavUrl.trim()
                if (trimmedDav.isBlank() || (!trimmedDav.startsWith("http://") && !trimmedDav.startsWith("https://"))) {
                    errors.add("WebDAV URL must start with http:// or https://")
                } else {
                    SovereignTransportSecurityPolicy.validateUrlErrorMessage(
                        trimmedDav,
                        EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
                    )?.let { errors.add(it) }
                }
                if (webDavPassword.isBlank()) {
                    errors.add("WebDAV password or bearer token is required")
                }
            }
            SyncDestinationType.S3 -> {
                val trimmedEndpoint = s3EndpointUrl.trim()
                if (trimmedEndpoint.isBlank() || (!trimmedEndpoint.startsWith("http://") && !trimmedEndpoint.startsWith("https://"))) {
                    errors.add("S3 Endpoint URL must start with http:// or https://")
                } else {
                    SovereignTransportSecurityPolicy.validateUrlErrorMessage(
                        trimmedEndpoint,
                        EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
                    )?.let { errors.add(it) }
                }
                if (s3Bucket.isBlank()) {
                    errors.add("S3 Bucket name is required")
                }
                if (s3AccessKeyId.isBlank() || s3SecretAccessKey.isBlank()) {
                    errors.add("S3 Access Key ID and Secret Access Key are required")
                }
            }
            SyncDestinationType.GOOGLE_DRIVE,
            SyncDestinationType.DROPBOX,
            SyncDestinationType.ONEDRIVE -> {
                if (oauthClientId.isBlank()) {
                    errors.add("OAuth 2.0 Client ID is required for ${destinationType.name.lowercase().replace('_', ' ')}")
                }
            }
        }
        if (tlsPinnedSpkiSha256.isNotBlank() &&
            SovereignTransportSecurityPolicy.normalizeSpkiPinOrNull(tlsPinnedSpkiSha256) == null
        ) {
            errors.add("Invalid TLS SPKI SHA-256 pin (expected sha256/<base64> or 64-char SHA-256 hex)")
        }
        if (encryptUploads && encryptionPassphrase.length < 8) {
            errors.add("Encryption passphrase must be at least 8 characters when AES-256-GCM encryption is enabled")
        }
        if (!DeviceIdValidator.isValid(deviceId)) {
            errors.add("Device ID slug is required (e.g. dev-phone or prod-primary)")
        }
        return errors
    }

    fun activeEndpointDisplay(): String = when (destinationType) {
        SyncDestinationType.AIM_HTTP -> serverUrl.trim()
        SyncDestinationType.WEBDAV -> webDavUrl.trim()
        SyncDestinationType.S3 -> {
            val ep = s3EndpointUrl.trim().trimEnd('/')
            val bucket = s3Bucket.trim()
            if (ep.isNotBlank() && bucket.isNotBlank()) "$ep/$bucket" else ep
        }
        SyncDestinationType.GOOGLE_DRIVE -> "Google Drive / ${cloudFolderName.trim().ifBlank { "AIM-Mobile-Backup" }}"
        SyncDestinationType.DROPBOX -> "Dropbox / ${cloudFolderName.trim().ifBlank { "AIM-Mobile-Backup" }}"
        SyncDestinationType.ONEDRIVE -> "OneDrive AppFolder / ${cloudFolderName.trim().ifBlank { "AIM-Mobile-Backup" }}"
    }

    val isReadyForSync: Boolean
        get() = validationErrors().isEmpty()

    companion object {
        const val DEFAULT_MAX_MMS_MEDIA_BATCH_BYTES = 80L * 1024L * 1024L // 80 MB (safe headroom below 250 MB HTTP 413)
        const val DEFAULT_MAX_AUDIO_BATCH_BYTES = 50L * 1024L * 1024L // 50 MB
        const val MAX_SINGLE_AUDIO_ITEM_BYTES = 200L * 1024L * 1024L // Guard below server 250 MB HTTP 413
        const val DEFAULT_MAX_AUDIO_BATCH_COUNT = 200
        const val DEFAULT_INSTANT_SYNC_DEBOUNCE_SECONDS = 30L
        const val MIN_SYNC_INTERVAL_MINUTES = 15L
        const val MAX_SYNC_INTERVAL_MINUTES = 7L * 24L * 60L // 7 days
    }
}

@Serializable
data class SyncWatermarks(
    @SerialName("last_sms_ts_ms") val lastSmsTsMs: Long = 0L,
    @SerialName("last_mms_ts_sec") val lastMmsTsSec: Long = 0L,
    @SerialName("last_call_ts_ms") val lastCallTsMs: Long = 0L,
    @SerialName("last_sync_at") val lastSyncAtIso: String? = null,
    @SerialName("last_bundle_id") val lastBundleId: String? = null,
    @SerialName("last_bundle_sha256") val lastBundleSha256: String? = null,
    @SerialName("last_bundle_bytes") val lastBundleBytes: Long = 0L,
    @SerialName("last_counts") val lastCounts: DeltaCounts? = null
)

@Serializable
data class SyncedAudioEntry(
    @SerialName("relative_path") val relativePath: String,
    @SerialName("size_bytes") val sizeBytes: Long,
    @SerialName("last_modified_ms") val lastModifiedMs: Long,
    @SerialName("synced_at") val syncedAtIso: String,
    @SerialName("bundle_id") val bundleId: String
)

@Serializable
data class SyncedAudioManifest(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val entries: Map<String, SyncedAudioEntry> = emptyMap()
)

@Serializable
data class DeltaQueryWindow(
    @SerialName("overlap_buffer_ms") val overlapBufferMs: Long,
    @SerialName("sms_since_ts_ms") val smsSinceTsMs: Long,
    @SerialName("mms_since_ts_sec") val mmsSinceTsSec: Long,
    @SerialName("call_since_ts_ms") val callSinceTsMs: Long
)

@Serializable
data class DeltaWatermarksPayload(
    @SerialName("sms_max_ts_ms") val smsMaxTsMs: Long,
    @SerialName("mms_max_ts_sec") val mmsMaxTsSec: Long,
    @SerialName("call_max_ts_ms") val callMaxTsMs: Long
)

@Serializable
data class DeltaCounts(
    val sms: Int = 0,
    val mms: Int = 0,
    val media: Int = 0,
    val calls: Int = 0,
    val audio: Int = 0
) {
    val totalItems: Int
        get() = sms + mms + calls + audio
}

@Serializable
data class DeltaManifest(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("device_id") val deviceId: String,
    @SerialName("bundle_id") val bundleId: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("query_window") val queryWindow: DeltaQueryWindow,
    val watermarks: DeltaWatermarksPayload,
    val counts: DeltaCounts,
    @SerialName("audio_files") val audioFiles: List<String> = emptyList()
)

@Serializable
data class ReceiverHealthResponse(
    val status: String = "",
    val service: String = "",
    val version: String = ""
)

@Serializable
data class DeltaAckReceipt(
    val status: String = "",
    @SerialName("bundle_id") val bundleId: String = "",
    @SerialName("device_id") val deviceId: String = "",
    val sha256: String = "",
    @SerialName("bytes_received") val bytesReceived: Long = 0L,
    val duplicate: Boolean = false,
    @SerialName("received_at") val receivedAt: String = ""
)

@Serializable
enum class SyncTrigger {
    @SerialName("manual") MANUAL,
    @SerialName("scheduled") SCHEDULED,
    @SerialName("instant") INSTANT
}

@Serializable
enum class SyncOutcomeStatus {
    @SerialName("synced") SYNCED,
    @SerialName("up_to_date") UP_TO_DATE,
    @SerialName("failed") FAILED
}

@Serializable
data class SyncHistoryEntry(
    val id: String,
    @SerialName("timestamp_ms") val timestampMs: Long,
    @SerialName("timestamp_iso") val timestampIso: String,
    val trigger: SyncTrigger,
    @SerialName("device_id") val deviceId: String,
    val outcome: SyncOutcomeStatus,
    @SerialName("batches_sent") val batchesSent: Int = 0,
    @SerialName("bundle_id") val bundleId: String? = null,
    val sha256: String? = null,
    @SerialName("bytes_sent") val bytesSent: Long = 0L,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    val counts: DeltaCounts = DeltaCounts(),
    @SerialName("error_message") val errorMessage: String? = null
)

@Serializable
data class SyncHistoryLedger(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val entries: List<SyncHistoryEntry> = emptyList()
)

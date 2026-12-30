package com.aim.mobilebackup.data.state

import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.data.auth.OAuthProvider
import com.aim.mobilebackup.data.auth.OAuthTokenRecord
import com.aim.mobilebackup.data.auth.OAuthTokenStore
import com.aim.mobilebackup.data.crypto.BundleEncryptor
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncWatermarks
import com.aim.mobilebackup.data.model.SyncedAudioManifest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
enum class PortableProfileExportMode {
    /**
     * Default fleet-onboarding mode: exports connection, destination credentials, TLS pin,
     * encryption settings, schedule, and theme, while **stripping `deviceId = ""`** and omitting
     * watermarks so a newly onboarded handset can never accidentally impersonate `prod-primary`.
     */
    @SerialName("fleet_template")
    FLEET_TEMPLATE,

    /**
     * Explicit opt-in migration backup for the **same physical device** (such as transitioning
     * from a debug-signed APK to the permanent A.I.M. Ecosystem release signing key or replacing
     * a lost handset under the same slug): preserves `deviceId`, `SyncWatermarks`,
     * `SyncedAudioManifest`, and cached OAuth 2.0 tokens inside the `AIMENC1` envelope.
     */
    @SerialName("same_device_migration")
    SAME_DEVICE_MIGRATION
}

@Serializable
data class PortableSetupProfilePayload(
    val schema: String = PortableProfileCodec.SCHEMA_V1,
    @SerialName("exported_at") val exportedAtIso: String,
    @SerialName("app_version") val appVersion: String = AimBuildInfo.VERSION_NAME,
    @SerialName("export_mode") val exportMode: PortableProfileExportMode = PortableProfileExportMode.FLEET_TEMPLATE,
    val config: DeltaSyncConfig,
    val watermarks: SyncWatermarks? = null,
    @SerialName("synced_audio_manifest") val syncedAudioManifest: SyncedAudioManifest? = null,
    @SerialName("oauth_tokens") val oauthTokens: List<OAuthTokenRecord> = emptyList()
)

data class EncryptedProfileExportResult(
    val outputFile: File,
    val sha256Hex: String,
    val sizeBytes: Long,
    val exportMode: PortableProfileExportMode,
    val syncedAudioEntryCount: Int
)

/**
 * Pure-JVM codec for `AIMENC1` (`PBKDF2-HMAC-SHA256` 210,000 iters + `AES-256-GCM`) encrypted
 * portable `.aimprofile` setup & migration files.
 */
object PortableProfileCodec {
    const val SCHEMA_V1 = "aim-profile-v1"
    const val FILE_EXTENSION = ".aimprofile"
    const val MIN_PASSPHRASE_LENGTH = 8

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun buildSuggestedFileName(
        config: DeltaSyncConfig,
        mode: PortableProfileExportMode,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(nowMs))
        return when (mode) {
            PortableProfileExportMode.FLEET_TEMPLATE -> "aim-fleet-template-$dateStamp$FILE_EXTENSION"
            PortableProfileExportMode.SAME_DEVICE_MIGRATION -> {
                val slug = config.deviceId.trim().ifBlank { "device" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                "aim-migration-$slug-$dateStamp$FILE_EXTENSION"
            }
        }
    }

    fun prepareExportPayload(
        config: DeltaSyncConfig,
        mode: PortableProfileExportMode,
        watermarkStore: WatermarkStore? = null,
        oauthTokenStore: OAuthTokenStore? = null,
        appVersion: String = AimBuildInfo.VERSION_NAME,
        exportedAtIso: String = nowUtcIso()
    ): PortableSetupProfilePayload {
        // Always strip talkerSafTreeUri because Android SAF URI grants are scoped to local UID/install
        val sanitizedConfig = when (mode) {
            PortableProfileExportMode.FLEET_TEMPLATE -> config.copy(
                deviceId = "",
                talkerSafTreeUri = null
            )
            PortableProfileExportMode.SAME_DEVICE_MIGRATION -> config.copy(
                deviceId = config.deviceId.trim(),
                talkerSafTreeUri = null
            )
        }

        val watermarks = if (mode == PortableProfileExportMode.SAME_DEVICE_MIGRATION) {
            watermarkStore?.readWatermarks()
        } else {
            null
        }
        val audioManifest = if (mode == PortableProfileExportMode.SAME_DEVICE_MIGRATION) {
            watermarkStore?.readSyncedAudioManifest()
        } else {
            null
        }
        val tokens = if (mode == PortableProfileExportMode.SAME_DEVICE_MIGRATION && oauthTokenStore != null) {
            OAuthProvider.entries.mapNotNull { provider -> oauthTokenStore.getToken(provider) }
        } else {
            emptyList()
        }

        return PortableSetupProfilePayload(
            schema = SCHEMA_V1,
            exportedAtIso = exportedAtIso,
            appVersion = appVersion,
            exportMode = mode,
            config = sanitizedConfig,
            watermarks = watermarks,
            syncedAudioManifest = audioManifest,
            oauthTokens = tokens
        )
    }

    fun exportEncryptedProfile(
        payload: PortableSetupProfilePayload,
        outputFile: File,
        passphrase: String,
        tempWorkDir: File,
        iterations: Int = BundleEncryptor.DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedProfileExportResult {
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Profile passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()

        // Enforce sacred Device ID isolation invariant on FLEET_TEMPLATE exports even if caller constructed payload manually
        val enforcedPayload = if (payload.exportMode == PortableProfileExportMode.FLEET_TEMPLATE) {
            payload.copy(
                config = payload.config.copy(deviceId = "", talkerSafTreeUri = null),
                watermarks = null,
                syncedAudioManifest = null,
                oauthTokens = emptyList()
            )
        } else {
            payload
        }

        val plainTemp = File.createTempFile("aim_profile_plain_", ".json", tempWorkDir)
        try {
            plainTemp.writeText(json.encodeToString(enforcedPayload), StandardCharsets.UTF_8)
            val encrypted = BundleEncryptor.encryptFile(
                inputFile = plainTemp,
                outputFile = outputFile,
                passphrase = passphrase,
                iterations = iterations
            )
            return EncryptedProfileExportResult(
                outputFile = encrypted.encryptedFile,
                sha256Hex = encrypted.sha256Hex,
                sizeBytes = encrypted.sizeBytes,
                exportMode = enforcedPayload.exportMode,
                syncedAudioEntryCount = enforcedPayload.syncedAudioManifest?.entries?.size ?: 0
            )
        } finally {
            if (plainTemp.exists()) {
                plainTemp.delete()
            }
        }
    }

    fun decryptAndReadProfile(
        encryptedFile: File,
        passphrase: String,
        tempWorkDir: File
    ): PortableSetupProfilePayload {
        require(encryptedFile.exists() && encryptedFile.isFile) { "Profile file does not exist" }
        require(passphrase.isNotBlank()) { "Enter the profile passphrase to unlock" }
        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()

        val plainTemp = File.createTempFile("aim_profile_dec_", ".json", tempWorkDir)
        try {
            BundleEncryptor.decryptFile(
                encryptedFile = encryptedFile,
                outputFile = plainTemp,
                passphrase = passphrase
            )
            val text = plainTemp.readText(StandardCharsets.UTF_8)
            val parsed = json.decodeFromString<PortableSetupProfilePayload>(text)
            if (parsed.schema != SCHEMA_V1) {
                throw IllegalArgumentException("Unsupported setup profile schema '${parsed.schema}'")
            }
            // Enforce Device ID stripping on import if marked FLEET_TEMPLATE
            return if (parsed.exportMode == PortableProfileExportMode.FLEET_TEMPLATE) {
                parsed.copy(
                    config = parsed.config.copy(deviceId = "", talkerSafTreeUri = null),
                    watermarks = null,
                    syncedAudioManifest = null,
                    oauthTokens = emptyList()
                )
            } else {
                parsed.copy(config = parsed.config.copy(talkerSafTreeUri = null))
            }
        } finally {
            if (plainTemp.exists()) {
                plainTemp.delete()
            }
        }
    }

    /**
     * Applies a decrypted [PortableSetupProfilePayload] onto local stores.
     * When [applySameDeviceMigrationState] is `false` (or when importing a [PortableProfileExportMode.FLEET_TEMPLATE]),
     * `deviceId` is stripped to `""` and local watermarks are reset so the phone cannot impersonate `prod-primary`.
     */
    fun applyImportedProfile(
        payload: PortableSetupProfilePayload,
        applySameDeviceMigrationState: Boolean,
        saveConfig: (DeltaSyncConfig) -> Unit,
        watermarkStore: WatermarkStore? = null,
        oauthTokenStore: OAuthTokenStore? = null
    ): DeltaSyncConfig {
        val canRestoreMigration = payload.exportMode == PortableProfileExportMode.SAME_DEVICE_MIGRATION &&
            applySameDeviceMigrationState

        val appliedConfig = if (canRestoreMigration) {
            payload.config.copy(talkerSafTreeUri = null)
        } else {
            payload.config.copy(deviceId = "", talkerSafTreeUri = null)
        }

        saveConfig(appliedConfig)

        if (canRestoreMigration) {
            val wm = payload.watermarks ?: SyncWatermarks()
            val manifest = payload.syncedAudioManifest ?: SyncedAudioManifest()
            watermarkStore?.restoreMigrationState(wm, manifest)
            if (oauthTokenStore != null) {
                payload.oauthTokens.forEach { token -> oauthTokenStore.saveToken(token) }
            }
        } else {
            watermarkStore?.resetAllState()
        }

        return appliedConfig
    }

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())
}

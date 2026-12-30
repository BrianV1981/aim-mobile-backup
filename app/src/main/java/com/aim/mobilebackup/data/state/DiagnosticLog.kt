package com.aim.mobilebackup.data.state

import com.aim.mobilebackup.AimBuildInfo
import com.aim.mobilebackup.data.extraction.AudioSourceRegistry
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncWatermarks
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Lightweight thread-safe diagnostic ring buffer + last-crash capture.
 * Never records raw auth tokens (tokens are always redacted).
 */
object DiagnosticLog {
    private const val MAX_ENTRIES = 80
    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    @Volatile
    private var crashFile: File? = null
    @Volatile
    private var crashHandlerInstalled = false

    fun installCrashHandler(stateDir: File) {
        if (!stateDir.exists()) stateDir.mkdirs()
        crashFile = File(stateDir, "last_crash.txt")
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val report = "Crash at ${timestampUtc()} on thread ${thread.name}:\n$sw"
                crashFile?.writeText(report, StandardCharsets.UTF_8)
            } catch (_: Exception) {
                // Best effort only
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    @Synchronized
    fun record(tag: String, message: String) {
        if (entries.size >= MAX_ENTRIES) {
            entries.removeFirst()
        }
        entries.addLast("${timestampUtc()} [$tag] $message")
    }

    @Synchronized
    fun recordError(tag: String, message: String, throwable: Throwable) {
        record(tag, "$message -> ${throwable::class.java.simpleName}: ${throwable.message}")
    }

    @Synchronized
    fun buildReport(
        config: DeltaSyncConfig,
        watermarks: SyncWatermarks,
        storageSummary: String,
        appVersion: String = AimBuildInfo.VERSION_NAME
    ): String {
        val activeRecorders = AudioSourceRegistry.formatActiveSourcesLabel(
            enabledIds = config.enabledAudioSources,
            hasSafOverride = !config.talkerSafTreeUri.isNullOrBlank()
        )
        val sb = StringBuilder()
        sb.appendLine("=== A.I.M. Mobile Backup Diagnostic Report ===")
        sb.appendLine("App Version: $appVersion")
        sb.appendLine("Destination Type: ${config.destinationType}")
        sb.appendLine("Active Endpoint: ${config.activeEndpointDisplay().ifBlank { "<empty>" }}")
        sb.appendLine("Failover URL Configured: ${config.secondaryServerUrl.isNotBlank()}")
        sb.appendLine("Cloudflare Access Token Configured: ${config.cfAccessClientId.isNotBlank() && config.cfAccessClientSecret.isNotBlank()}")
        sb.appendLine("TLS SPKI Pin Configured: ${config.tlsPinnedSpkiSha256.isNotBlank()}")
        sb.appendLine("Client-Side AES-256-GCM Encryption: ${config.encryptUploads}")
        sb.appendLine("UI Theme: ${config.uiTheme}")
        sb.appendLine("Instant Auto-Upload: ${config.instantSyncEnabled} (debounce=${config.instantSyncDebounceSeconds}s)")
        sb.appendLine("Periodic Schedule: ${config.autoSyncEnabled} (interval=${config.syncIntervalMinutes}m, preferredTime=${config.preferredSyncTimeHhMm.ifBlank { "<none>" }})")
        sb.appendLine("Manual Default SMS for RCS: ${config.manualDefaultSmsForRcs}")
        sb.appendLine("Generated: ${timestampUtc()}")
        sb.appendLine("Server URL: ${config.serverUrl.ifBlank { "<empty>" }}")
        sb.appendLine("Device ID: ${config.deviceId.ifBlank { "<empty>" }}")
        sb.appendLine("Token Present: ${config.authToken.isNotBlank()} (length=${config.authToken.length}, hasWhitespace=${config.authToken.any { it.isWhitespace() }})")
        sb.appendLine("Include MMS Media: ${config.includeMmsMedia} (cap=${config.maxMmsMediaBatchBytes / (1024 * 1024)} MB)")
        sb.appendLine("Telemetry Cutoff Date: ${config.telemetryBaselineCutoffDate.ifBlank { "<none>" }}")
        sb.appendLine("Include Call & Voice Audio: ${config.includeTalkerAudio} (sources=$activeRecorders)")
        sb.appendLine("Audio Storage: $storageSummary")
        sb.appendLine("Audio Cutoff Date: ${config.audioBaselineCutoffDate.ifBlank { "<none>" }}")
        sb.appendLine("Watermarks: sms=${watermarks.lastSmsTsMs}, mmsSec=${watermarks.lastMmsTsSec}, calls=${watermarks.lastCallTsMs}")
        sb.appendLine("Last Bundle: ${watermarks.lastBundleId ?: "<none>"} (${watermarks.lastSyncAtIso ?: "-"})")
        sb.appendLine()
        sb.appendLine("--- Recent Events (${entries.size}) ---")
        if (entries.isEmpty()) {
            sb.appendLine("(no events recorded yet)")
        } else {
            entries.forEach { sb.appendLine(it) }
        }
        val savedCrash = crashFile?.takeIf { it.exists() }?.let {
            try {
                it.readText(StandardCharsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }
        if (!savedCrash.isNullOrBlank()) {
            sb.appendLine()
            sb.appendLine("--- Last Uncaught Crash ---")
            sb.appendLine(savedCrash.take(3000))
        }
        return sb.toString()
    }

    @Synchronized
    fun clearLastCrash() {
        crashFile?.takeIf { it.exists() }?.delete()
    }

    private fun timestampUtc(): String {
        return SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
    }
}

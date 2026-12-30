package com.aim.mobilebackup.data.sync

import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.state.DiagnosticLog
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A.I.M. Calendar HTTP destination supporting:
 * 1. Primary LAN URL with fast connect timeout when a secondary URL is configured
 * 2. Automatic failover to Secondary / Remote URL (Tailscale or Cloudflare Tunnel) on unreachable / 5xx
 * 3. Optional Cloudflare Access Zero Trust headers (CF-Access-Client-Id / CF-Access-Client-Secret)
 */
class AimHttpDestination(
    private val primaryUrl: String,
    private val secondaryUrl: String = "",
    private val authToken: String,
    private val cfAccessClientId: String = "",
    private val cfAccessClientSecret: String = "",
    private val pinnedSpkiSha256: String = "",
    private val primaryEngine: AimCalendarSyncEngine = AimCalendarSyncEngine(
        if (secondaryUrl.isNotBlank()) {
            fastFailoverPrimaryClient(pinnedSpkiSha256)
        } else {
            AimCalendarSyncEngine.defaultOkHttpClient(pinnedSpkiSha256)
        }
    ),
    private val secondaryEngine: AimCalendarSyncEngine = AimCalendarSyncEngine(
        AimCalendarSyncEngine.defaultOkHttpClient(pinnedSpkiSha256)
    )
) : SyncDestination {

    override val id: String = "aim_http_primary"
    override val name: String = "A.I.M. Calendar Receiver"
    override val type: SyncDestinationType = SyncDestinationType.AIM_HTTP

    private fun buildExtraHeaders(): Map<String, String> {
        val idVal = cfAccessClientId.trim()
        val secretVal = cfAccessClientSecret.trim()
        if (idVal.isBlank() || secretVal.isBlank()) return emptyMap()
        return mapOf(
            HEADER_CF_ACCESS_CLIENT_ID to idVal,
            HEADER_CF_ACCESS_CLIENT_SECRET to secretVal
        )
    }

    override fun testHealth(): HealthCheckResult {
        val headers = buildExtraHeaders()
        val primaryResult = primaryEngine.checkHealth(primaryUrl, authToken, headers)
        if (primaryResult is HealthCheckResult.Online) {
            return primaryResult.copy(endpointLabel = "Primary")
        }

        val fallback = secondaryUrl.trim()
        if (fallback.isBlank()) {
            return primaryResult
        }

        DiagnosticLog.record("Failover", "Primary health failed (${(primaryResult as HealthCheckResult.Offline).reason}); probing failover URL")
        return when (val secondaryResult = secondaryEngine.checkHealth(fallback, authToken, headers)) {
            is HealthCheckResult.Online -> secondaryResult.copy(endpointLabel = "Failover")
            is HealthCheckResult.Offline -> HealthCheckResult.Offline(
                httpCode = secondaryResult.httpCode ?: primaryResult.httpCode,
                reason = "Primary failed (${primaryResult.reason}); Failover failed (${secondaryResult.reason})"
            )
        }
    }

    override fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult {
        val headers = buildExtraHeaders()
        val primaryResult = primaryEngine.uploadDeltaBundle(
            serverUrl = primaryUrl,
            authToken = authToken,
            deviceId = deviceId,
            bundleId = bundleId,
            sha256Hex = sha256Hex,
            zipFile = zipFile,
            extraHeaders = headers
        )

        if (primaryResult is DeltaUploadResult.Accepted) {
            return primaryResult
        }

        val rejected = primaryResult as DeltaUploadResult.Rejected
        val fallback = secondaryUrl.trim()
        val shouldFailover = fallback.isNotBlank() && rejected.retryable
        if (!shouldFailover) {
            return rejected
        }

        DiagnosticLog.record("Failover", "Primary upload failed (${rejected.reason}); failing over to secondary URL")
        return when (
            val secondaryResult = secondaryEngine.uploadDeltaBundle(
                serverUrl = fallback,
                authToken = authToken,
                deviceId = deviceId,
                bundleId = bundleId,
                sha256Hex = sha256Hex,
                zipFile = zipFile,
                extraHeaders = headers
            )
        ) {
            is DeltaUploadResult.Accepted -> secondaryResult
            is DeltaUploadResult.Rejected -> DeltaUploadResult.Rejected(
                httpCode = secondaryResult.httpCode ?: rejected.httpCode,
                reason = "Primary failed (${rejected.reason}); Failover failed (${secondaryResult.reason})",
                retryable = secondaryResult.retryable || rejected.retryable
            )
        }
    }

    override fun listRemoteBundles(sourceDeviceId: String): RemoteBundleListResult {
        val headers = buildExtraHeaders()
        val primaryRes = primaryEngine.listDeltaBundles(primaryUrl, authToken, sourceDeviceId, headers)
        if (primaryRes is RemoteBundleListResult.Success) {
            return primaryRes.copy(endpointLabel = "Primary")
        }
        val failed = primaryRes as RemoteBundleListResult.Failure
        val fallback = secondaryUrl.trim()
        if (fallback.isBlank() || !failed.retryable) {
            return failed
        }
        return when (val secRes = secondaryEngine.listDeltaBundles(fallback, authToken, sourceDeviceId, headers)) {
            is RemoteBundleListResult.Success -> secRes.copy(endpointLabel = "Failover")
            is RemoteBundleListResult.Failure -> RemoteBundleListResult.Failure(
                httpCode = secRes.httpCode ?: failed.httpCode,
                reason = "Primary failed (${failed.reason}); Failover failed (${secRes.reason})",
                retryable = secRes.retryable || failed.retryable
            )
        }
    }

    override fun downloadRemoteBundle(
        sourceDeviceId: String,
        bundle: RemoteBundleDescriptor,
        destFile: File
    ): RemoteBundleDownloadResult {
        val headers = buildExtraHeaders()
        val primaryRes = primaryEngine.downloadDeltaBundle(
            serverUrl = primaryUrl,
            authToken = authToken,
            sourceDeviceId = sourceDeviceId,
            bundle = bundle,
            destFile = destFile,
            extraHeaders = headers
        )
        if (primaryRes is RemoteBundleDownloadResult.Downloaded) {
            return primaryRes
        }
        val failed = primaryRes as RemoteBundleDownloadResult.Failure
        val fallback = secondaryUrl.trim()
        if (fallback.isBlank() || !failed.retryable) {
            return failed
        }
        return when (
            val secRes = secondaryEngine.downloadDeltaBundle(
                serverUrl = fallback,
                authToken = authToken,
                sourceDeviceId = sourceDeviceId,
                bundle = bundle,
                destFile = destFile,
                extraHeaders = headers
            )
        ) {
            is RemoteBundleDownloadResult.Downloaded -> secRes
            is RemoteBundleDownloadResult.Failure -> RemoteBundleDownloadResult.Failure(
                httpCode = secRes.httpCode ?: failed.httpCode,
                reason = "Primary failed (${failed.reason}); Failover failed (${secRes.reason})",
                retryable = secRes.retryable || failed.retryable
            )
        }
    }

    companion object {
        const val HEADER_CF_ACCESS_CLIENT_ID = "CF-Access-Client-Id"
        const val HEADER_CF_ACCESS_CLIENT_SECRET = "CF-Access-Client-Secret"

        fun fastFailoverPrimaryClient(pinnedSpkiSha256: String = ""): OkHttpClient =
            SovereignTransportSecurityPolicy.buildHttpClient(
                connectTimeoutMs = TimeUnit.SECONDS.toMillis(4),
                readTimeoutMs = TimeUnit.MINUTES.toMillis(2),
                writeTimeoutMs = TimeUnit.MINUTES.toMillis(5),
                profile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED,
                pinnedSpkiSha256 = pinnedSpkiSha256
            )
    }
}

package com.example.smsbackuprestore.data.sync

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class AimCalendarSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var engine: AimCalendarSyncEngine

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        engine = AimCalendarSyncEngine()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun checkHealth_parsesOkResponseAndSendsDualAuthHeaders() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"ok","service":"aim-calendar-receiver","version":"1.0"}""")
        )

        val result = engine.checkHealth(server.url("/").toString(), "secret-token-123")
        assertTrue(result is HealthCheckResult.Online)
        val online = result as HealthCheckResult.Online
        assertEquals("aim-calendar-receiver", online.response.service)
        assertEquals("1.0", online.response.version)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/api/v1/health", recorded.path)
        assertEquals("Bearer secret-token-123", recorded.getHeader("Authorization"))
        assertEquals("secret-token-123", recorded.getHeader("Aim-Connect-Webhook-Secret"))
    }

    @Test
    fun uploadDeltaBundle_validHttp200Ack_verifiesHeadersAndReturnsAccepted() {
        val zipFile = tempFolder.newFile("delta_dev-phone_20261226T120000Z.zip")
        val payload = "PK\u0003\u0004dummy-zip-bytes".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T120000Z"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": "accepted",
                      "bundle_id": "$bundleId",
                      "device_id": "dev-phone",
                      "sha256": "$sha",
                      "bytes_received": ${payload.size},
                      "duplicate": false,
                      "received_at": "2026-12-26T12:00:03Z"
                    }
                    """.trimIndent()
                )
        )

        val result = engine.uploadDeltaBundle(
            serverUrl = server.url("/").toString(),
            authToken = "tok-xyz",
            deviceId = "dev-phone",
            bundleId = bundleId,
            sha256Hex = sha,
            zipFile = zipFile
        )

        assertTrue(result is DeltaUploadResult.Accepted)
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/v1/delta", recorded.path)
        assertEquals("Bearer tok-xyz", recorded.getHeader("Authorization"))
        assertEquals("tok-xyz", recorded.getHeader("Aim-Connect-Webhook-Secret"))
        assertEquals("dev-phone", recorded.getHeader("X-AIM-Device-ID"))
        assertEquals(bundleId, recorded.getHeader("X-AIM-Bundle-ID"))
        assertEquals(sha, recorded.getHeader("X-AIM-SHA256"))
        assertTrue(recorded.getHeader("Content-Type")!!.startsWith("application/zip"))
    }

    @Test
    fun uploadDeltaBundle_mismatchedSha256InHttp200_isRejected() {
        val zipFile = tempFolder.newFile("delta_bad_sha.zip")
        val payload = "payload".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val wrongSha = "0".repeat(64)
        val bundleId = "delta_dev-phone_20261226T120001Z"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status": "accepted",
                      "bundle_id": "$bundleId",
                      "device_id": "dev-phone",
                      "sha256": "$wrongSha",
                      "bytes_received": ${payload.size},
                      "duplicate": false,
                      "received_at": "2026-12-26T12:00:03Z"
                    }
                    """.trimIndent()
                )
        )

        val result = engine.uploadDeltaBundle(
            serverUrl = server.url("/").toString(),
            authToken = "tok-xyz",
            deviceId = "dev-phone",
            bundleId = bundleId,
            sha256Hex = sha,
            zipFile = zipFile
        )

        assertTrue(result is DeltaUploadResult.Rejected)
        assertTrue((result as DeltaUploadResult.Rejected).retryable)
    }

    @Test
    fun uploadDeltaBundle_blankDeviceId_failsBeforeTouchingNetwork() {
        val zipFile = tempFolder.newFile("delta_no_dev.zip")
        zipFile.writeBytes("abc".toByteArray())

        val result = engine.uploadDeltaBundle(
            serverUrl = server.url("/").toString(),
            authToken = "tok-xyz",
            deviceId = "",
            bundleId = "delta_bad",
            sha256Hex = "a".repeat(64),
            zipFile = zipFile
        )

        assertTrue(result is DeltaUploadResult.Rejected)
        assertFalse((result as DeltaUploadResult.Rejected).retryable)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun uploadDeltaBundle_http500_isRetryable_andHttp413_isNotRetryable() {
        val zipFile = tempFolder.newFile("delta_err.zip")
        val payload = "abc".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)

        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Error"))
        val res500 = engine.uploadDeltaBundle(
            server.url("/").toString(), "tok", "dev-phone", "b1", sha, zipFile
        )
        assertTrue(res500 is DeltaUploadResult.Rejected)
        assertTrue((res500 as DeltaUploadResult.Rejected).retryable)

        server.enqueue(MockResponse().setResponseCode(413).setBody("Payload Too Large"))
        val res413 = engine.uploadDeltaBundle(
            server.url("/").toString(), "tok", "dev-phone", "b2", sha, zipFile
        )
        assertTrue(res413 is DeltaUploadResult.Rejected)
        assertFalse((res413 as DeltaUploadResult.Rejected).retryable)
    }

    @Test
    fun checkHealth_malformedUrlOrTokenWithNewline_returnsOfflineWithoutThrowing() {
        val badUrlResult = engine.checkHealth("http://192.168.4.20:badport", "valid-token")
        assertTrue(badUrlResult is HealthCheckResult.Offline)

        val newlineTokenResult = engine.checkHealth(server.url("/").toString(), "abc123\ndef456")
        assertTrue(newlineTokenResult is HealthCheckResult.Offline)
        assertTrue((newlineTokenResult as HealthCheckResult.Offline).reason.contains("invalid characters"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun checkHealth_stripsAccidentalApiV1SuffixFromBaseUrl() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"ok","service":"aim-calendar-receiver","version":"1.0"}""")
        )

        val fullDeltaUrl = server.url("/api/v1/delta").toString()
        val result = engine.checkHealth(fullDeltaUrl, "secret-token")
        assertTrue(result is HealthCheckResult.Online)

        val recorded = server.takeRequest()
        assertEquals("/api/v1/health", recorded.path)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

package com.example.smsbackuprestore.data.sync

import okhttp3.HttpUrl.Companion.toHttpUrl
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
import java.util.Calendar
import java.util.TimeZone

class SyncDestinationsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var primaryServer: MockWebServer
    private lateinit var failoverServer: MockWebServer

    @Before
    fun setUp() {
        primaryServer = MockWebServer()
        failoverServer = MockWebServer()
        primaryServer.start()
        failoverServer.start()
    }

    @After
    fun tearDown() {
        primaryServer.shutdown()
        failoverServer.shutdown()
    }

    @Test
    fun aimHttpDestination_failsOverToSecondaryAndSendsCloudflareAccessHeaders() {
        val zipFile = tempFolder.newFile("delta_failover.zip")
        val payload = "zip-bytes-failover".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T150000Z"

        // Primary returns 503 on both health and upload; failover succeeds
        primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("LAN offline"))
        failoverServer.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"status":"ok","service":"aim-calendar-receiver","version":"1.0"}""")
        )

        primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("LAN offline"))
        failoverServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"status":"accepted","bundle_id":"$bundleId","device_id":"dev-phone","sha256":"$sha","bytes_received":${payload.size},"duplicate":false,"received_at":"2026-12-26T15:00:02Z"}"""
            )
        )

        val dest = AimHttpDestination(
            primaryUrl = primaryServer.url("/").toString(),
            secondaryUrl = failoverServer.url("/").toString(),
            authToken = "m2m-secret",
            cfAccessClientId = "cf-id-123.access",
            cfAccessClientSecret = "cf-secret-xyz"
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("Failover", (health as HealthCheckResult.Online).endpointLabel)

        val healthReq = failoverServer.takeRequest()
        assertEquals("cf-id-123.access", healthReq.getHeader("CF-Access-Client-Id"))
        assertEquals("cf-secret-xyz", healthReq.getHeader("CF-Access-Client-Secret"))
        assertEquals("Bearer m2m-secret", healthReq.getHeader("Authorization"))

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)
        val uploadReq = failoverServer.takeRequest()
        assertEquals("/api/v1/delta", uploadReq.path)
        assertEquals("cf-id-123.access", uploadReq.getHeader("CF-Access-Client-Id"))
        assertEquals("cf-secret-xyz", uploadReq.getHeader("CF-Access-Client-Secret"))
        assertEquals("dev-phone", uploadReq.getHeader("X-AIM-Device-ID"))
    }

    @Test
    fun aimHttpDestination_doesNotFailoverOnHttp413PayloadTooLarge() {
        val zipFile = tempFolder.newFile("delta_413.zip")
        val payload = "oversized".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)

        primaryServer.enqueue(MockResponse().setResponseCode(413).setBody("Payload Too Large"))

        val dest = AimHttpDestination(
            primaryUrl = primaryServer.url("/").toString(),
            secondaryUrl = failoverServer.url("/").toString(),
            authToken = "m2m-secret"
        )

        val result = dest.uploadBundle("dev-phone", "delta_dev-phone_1", sha, zipFile)
        assertTrue(result is DeltaUploadResult.Rejected)
        assertFalse((result as DeltaUploadResult.Rejected).retryable)
        assertEquals(0, failoverServer.requestCount)
    }

    @Test
    fun webDavDestination_optionsHealthAndMkcolPutUpload_verifiedWithBasicAuth() {
        val zipFile = tempFolder.newFile("delta_webdav.zip")
        val payload = "webdav-zip-content".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T151000Z"

        primaryServer.enqueue(MockResponse().setResponseCode(200).addHeader("DAV", "1, 2"))
        primaryServer.enqueue(MockResponse().setResponseCode(201)) // MKCOL
        primaryServer.enqueue(MockResponse().setResponseCode(201)) // PUT

        val dest = WebDavDestination(
            baseUrl = primaryServer.url("/dav/aim-backups").toString(),
            username = "brian",
            passwordOrToken = "app-pass-123"
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("WebDAV", (health as HealthCheckResult.Online).endpointLabel)
        val optReq = primaryServer.takeRequest()
        assertEquals("OPTIONS", optReq.method)
        assertTrue(optReq.getHeader("Authorization")!!.startsWith("Basic "))

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)
        val receipt = (upload as DeltaUploadResult.Accepted).receipt
        assertEquals(bundleId, receipt.bundleId)
        assertEquals(sha, receipt.sha256)

        val mkcolReq = primaryServer.takeRequest()
        assertEquals("MKCOL", mkcolReq.method)
        assertEquals("/dav/aim-backups/dev-phone/", mkcolReq.path)

        val putReq = primaryServer.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/dav/aim-backups/dev-phone/$bundleId.zip", putReq.path)
        assertEquals(sha, putReq.getHeader("X-AIM-SHA256"))
        assertEquals(payload.size.toLong(), putReq.bodySize)
    }

    @Test
    fun s3CompatibleDestination_headHealthAndSigV4PutUpload_verified() {
        val zipFile = tempFolder.newFile("delta_s3.zip")
        val payload = "s3-r2-zip-bytes".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T152000Z"

        primaryServer.enqueue(MockResponse().setResponseCode(200)) // HEAD bucket
        primaryServer.enqueue(MockResponse().setResponseCode(200)) // PUT object

        val dest = S3CompatibleDestination(
            endpointUrl = primaryServer.url("/").toString(),
            bucket = "aim-backups",
            region = "auto",
            accessKeyId = "AKIAIOSFODNN7EXAMPLE",
            secretAccessKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
            keyPrefix = "mobile-deltas/"
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("S3:aim-backups", (health as HealthCheckResult.Online).endpointLabel)

        val headReq = primaryServer.takeRequest()
        assertEquals("HEAD", headReq.method)
        assertEquals("/aim-backups", headReq.path)
        assertEquals(AwsSigV4Signer.EMPTY_PAYLOAD_SHA256, headReq.getHeader("x-amz-content-sha256"))
        assertTrue(headReq.getHeader("Authorization")!!.startsWith("AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/"))
        assertTrue(headReq.getHeader("Authorization")!!.contains("/auto/s3/aws4_request"))

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)
        val putReq = primaryServer.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/aim-backups/mobile-deltas/dev-phone/$bundleId.zip", putReq.path)
        assertEquals(sha, putReq.getHeader("x-amz-content-sha256"))
        assertEquals("dev-phone", putReq.getHeader("x-amz-meta-aim-device-id"))
        assertEquals(bundleId, putReq.getHeader("x-amz-meta-aim-bundle-id"))
        assertTrue(putReq.getHeader("Authorization")!!.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date, Signature="))
    }

    @Test
    fun awsSigV4Signer_producesDeterministic64HexSignature() {
        val fixedTimeMs = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 26, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val url = "https://s3.us-east-1.amazonaws.com/my-bucket/dev-phone/bundle.zip".toHttpUrl()
        val s1 = AwsSigV4Signer.signRequest(
            method = "PUT",
            url = url,
            region = "us-east-1",
            accessKeyId = "AKIDTEST",
            secretAccessKey = "SECRETTEST",
            payloadSha256Hex = "a".repeat(64),
            timestampMs = fixedTimeMs
        )
        val s2 = AwsSigV4Signer.signRequest(
            method = "PUT",
            url = url,
            region = "us-east-1",
            accessKeyId = "AKIDTEST",
            secretAccessKey = "SECRETTEST",
            payloadSha256Hex = "a".repeat(64),
            timestampMs = fixedTimeMs
        )

        assertEquals(s1, s2)
        assertEquals("20261226T120000Z", s1.amzDate)
        assertEquals("s3.us-east-1.amazonaws.com", s1.host)
        val sig = s1.authorization.substringAfter("Signature=")
        assertEquals(64, sig.length)
        assertTrue(sig.all { it in '0'..'9' || it in 'a'..'f' })
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

package com.aim.mobilebackup.data.sync

import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.worker.LegacyCompatWorkerFactory
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.security.MessageDigest

class SovereignTransportSecurityPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sovereignProfile_permitsPrivateLanTailscaleIpv6UlaLoopbackAndRejectsPublicCleartextBoundaries() {
        val allowedCleartext = listOf(
            "http://127.0.0.1:8765",
            "http://127.255.255.254:8765",
            "http://localhost:8765",
            "http://receiver.localhost:8765",
            "http://10.0.0.1:8765",
            "http://10.255.255.254:8765",
            "http://172.16.0.1:8765",
            "http://172.31.255.254:8765",
            "http://192.168.4.20:8765",
            "http://192.168.255.250:8765",
            "http://169.254.10.20:8765",
            "http://100.64.0.1:8765",
            "http://100.101.102.103:8765",
            "http://100.127.255.254:8765",
            "http://aim-calendar.tail1234.ts.net:8765",
            "http://nas.local:5000",
            "http://minio.lan:9000",
            "http://vault.home.arpa:8765",
            "http://aim-receiver:8765",
            "http://[::1]:8765",
            "http://[fd00::1234]:8765",
            "http://[fd7a:115c:a1e0::1]:8765",
            "http://[fc00::1]:8765",
            "http://[fe80::1]:8765",
            "http://[::ffff:192.168.4.20]:8765"
        )
        for (url in allowedCleartext) {
            assertTrue(
                "Expected sovereign profile to permit private/mesh cleartext URL: $url",
                SovereignTransportSecurityPolicy.isAllowedUrl(url, EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED)
            )
            assertNull(
                "Expected zero validation error for $url",
                SovereignTransportSecurityPolicy.validateUrlErrorMessage(url, EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED)
            )
        }

        assertTrue(SovereignTransportSecurityPolicy.isAllowedUrl("https://backup.example.com"))
        assertTrue(SovereignTransportSecurityPolicy.isAllowedUrl("https://100.63.255.255:8443"))
        assertTrue(SovereignTransportSecurityPolicy.isAllowedUrl("https://100.128.0.1:8443"))

        val blockedCleartext = listOf(
            "http://example.com:8765",
            "http://backup.yourdomain.com",
            "http://8.8.8.8:8765",
            "http://1.1.1.1",
            "http://100.63.255.255:8765",
            "http://100.128.0.1:8765",
            "http://172.15.255.255:8765",
            "http://172.32.0.1:8765",
            "http://192.167.255.255:8765",
            "http://192.169.0.1:8765",
            "http://ts.net:8765",
            "http://[2001:4860:4860::8888]:8765",
            "http://[::ffff:8.8.8.8]:8765",
            "http://2130706433:8765",
            "http://0177.0.0.1:8765"
        )
        for (url in blockedCleartext) {
            assertFalse(
                "Expected sovereign profile to BLOCK public cleartext URL: $url",
                SovereignTransportSecurityPolicy.isAllowedUrl(url, EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED)
            )
            val errMsg = SovereignTransportSecurityPolicy.validateUrlErrorMessage(
                url,
                EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
            )
            assertNotNull("Expected non-null error message for $url", errMsg)
            assertTrue(errMsg!!.contains("Blocked unsafe cleartext HTTP"))
        }
    }

    @Test
    fun cloudOAuthStrictProfile_requiresHttpsExceptLocalhostUnitTests() {
        assertTrue(
            SovereignTransportSecurityPolicy.isAllowedUrl(
                "https://www.googleapis.com/drive/v3/about",
                EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
        )
        assertTrue(
            SovereignTransportSecurityPolicy.isAllowedUrl(
                "http://127.0.0.1:54321/token",
                EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
        )
        assertTrue(
            SovereignTransportSecurityPolicy.isAllowedUrl(
                "http://localhost:54321/token",
                EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
        )
        assertFalse(
            SovereignTransportSecurityPolicy.isAllowedUrl(
                "http://192.168.4.20:8765/token",
                EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
        )
        assertFalse(
            SovereignTransportSecurityPolicy.isAllowedUrl(
                "http://oauth2.googleapis.com/token",
                EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
        )
    }

    @Test
    fun okHttpInterceptor_blocksPublicCleartextBeforeOpeningSocketAndBlocksHttpsToHttpRedirectDowngrade() {
        val engine = AimCalendarSyncEngine()

        val zipFile = tempFolder.newFile("delta_public_block.zip").apply { writeBytes("payload".toByteArray()) }
        val sha = sha256Hex("payload".toByteArray())
        val directRes = engine.uploadDeltaBundle(
            serverUrl = "http://100.128.0.1:8765",
            authToken = "super-secret-token",
            deviceId = "dev-phone",
            bundleId = "delta_dev-phone_1",
            sha256Hex = sha,
            zipFile = zipFile
        )
        assertTrue(directRes is DeltaUploadResult.Rejected)
        val rejected = directRes as DeltaUploadResult.Rejected
        assertFalse("Cleartext security rejection must be non-retryable", rejected.retryable)
        assertTrue(rejected.reason.contains("Blocked unsafe cleartext HTTP"))

        val localhost = InetAddress.getByName("localhost").canonicalHostName
        val heldCert = HeldCertificate.Builder()
            .addSubjectAlternativeName(localhost)
            .addSubjectAlternativeName("127.0.0.1")
            .commonName("aim-local-https")
            .build()
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()

        MockWebServer().use { httpsServer ->
            httpsServer.useHttps(serverCerts.sslSocketFactory(), false)
            httpsServer.start()
            httpsServer.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "http://evil.example.com/steal-token")
            )

            val pin = SovereignTransportSecurityPolicy.computeSpkiPin(heldCert.certificate)
            val pinnedClient = SovereignTransportSecurityPolicy.buildHttpClient(
                pinnedSpkiSha256 = pin
            )

            var caught: CleartextTransportBlockedException? = null
            try {
                pinnedClient.newCall(
                    Request.Builder()
                        .url(httpsServer.url("/api/v1/health"))
                        .header("Authorization", "Bearer top-secret")
                        .build()
                ).execute().close()
            } catch (e: CleartextTransportBlockedException) {
                caught = e
            }
            assertNotNull("Expected 302 HTTPS -> public HTTP downgrade to throw CleartextTransportBlockedException", caught)
            assertEquals("evil.example.com", caught!!.host)
            assertEquals(1, httpsServer.requestCount)
        }
    }

    @Test
    fun tofuTlsProbeAndSpkiPinning_acceptsPinnedSelfSignedCertAndFailsClosedOnRotatedOrMitmCert() {
        val certPrimary = HeldCertificate.Builder()
            .commonName("aim-sovereign-self-signed")
            .build()
        val certMitm = HeldCertificate.Builder()
            .commonName("evil-mitm-attacker")
            .build()

        val primaryHandshake = HandshakeCertificates.Builder()
            .heldCertificate(certPrimary)
            .build()
        val mitmHandshake = HandshakeCertificates.Builder()
            .heldCertificate(certMitm)
            .build()

        val zipBytes = "self-signed-pinned-bundle".toByteArray()
        val zipFile = tempFolder.newFile("delta_tls.zip").apply { writeBytes(zipBytes) }
        val sha = sha256Hex(zipBytes)
        val bundleId = "delta_dev-phone_20261230T030000Z"

        MockWebServer().use { primaryServer ->
            primaryServer.useHttps(primaryHandshake.sslSocketFactory(), false)
            primaryServer.start()
            val baseUrl = primaryServer.url("/").toString()

            val unpinnedEngine = AimCalendarSyncEngine()
            val unpinnedHealth = unpinnedEngine.checkHealth(baseUrl, "m2m-secret")
            assertTrue("Unpinned engine must reject untrusted self-signed cert", unpinnedHealth is HealthCheckResult.Offline)

            val probeResult = SovereignTransportSecurityPolicy.probeServerTlsCertificate(baseUrl)
            assertTrue("Expected TOFU TLS probe to succeed: ${probeResult.exceptionOrNull()}", probeResult.isSuccess)
            val probed = probeResult.getOrThrow()
            val expectedPin = SovereignTransportSecurityPolicy.computeSpkiPin(certPrimary.certificate)
            assertEquals(expectedPin, probed.spkiPin)
            assertTrue(probed.subjectDn.contains("aim-sovereign-self-signed"))
            assertEquals("TOFU probe must send 0 HTTP requests", 0, primaryServer.requestCount)

            val spkiDigestHex = MessageDigest.getInstance("SHA-256")
                .digest(certPrimary.certificate.publicKey.encoded)
                .joinToString(":") { "%02X".format(it) }
            assertEquals(expectedPin, SovereignTransportSecurityPolicy.normalizeSpkiPinOrNull(spkiDigestHex))

            primaryServer.enqueue(
                MockResponse().setResponseCode(200)
                    .setBody("""{"status":"ok","service":"aim-calendar-receiver","version":"1.1"}""")
            )
            primaryServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"status":"accepted","bundle_id":"$bundleId","device_id":"dev-phone","sha256":"$sha","bytes_received":${zipBytes.size},"duplicate":false,"received_at":"2026-12-30T03:00:02Z"}"""
                )
            )

            val pinnedEngine = AimCalendarSyncEngine(
                AimCalendarSyncEngine.defaultOkHttpClient(pinnedSpkiSha256 = probed.spkiPin)
            )
            val pinnedHealth = pinnedEngine.checkHealth(baseUrl, "m2m-secret")
            assertTrue("Expected pinned health check to pass: $pinnedHealth", pinnedHealth is HealthCheckResult.Online)

            val pinnedUpload = pinnedEngine.uploadDeltaBundle(
                serverUrl = baseUrl,
                authToken = "m2m-secret",
                deviceId = "dev-phone",
                bundleId = bundleId,
                sha256Hex = sha,
                zipFile = zipFile
            )
            assertTrue("Expected pinned delta upload to pass: $pinnedUpload", pinnedUpload is DeltaUploadResult.Accepted)
        }

        MockWebServer().use { mitmServer ->
            mitmServer.useHttps(mitmHandshake.sslSocketFactory(), false)
            mitmServer.start()
            val mitmUrl = mitmServer.url("/").toString()

            val expectedPin = SovereignTransportSecurityPolicy.computeSpkiPin(certPrimary.certificate)
            val pinnedEngine = AimCalendarSyncEngine(
                AimCalendarSyncEngine.defaultOkHttpClient(pinnedSpkiSha256 = expectedPin)
            )

            val mitmUpload = pinnedEngine.uploadDeltaBundle(
                serverUrl = mitmUrl,
                authToken = "m2m-secret",
                deviceId = "dev-phone",
                bundleId = bundleId,
                sha256Hex = sha,
                zipFile = zipFile
            )
            assertTrue(mitmUpload is DeltaUploadResult.Rejected)
            val rejected = mitmUpload as DeltaUploadResult.Rejected
            assertFalse("TLS pin mismatch must fail closed non-retryably", rejected.retryable)
            assertEquals("MITM server must receive 0 HTTP requests on TLS pin failure", 0, mitmServer.requestCount)
        }
    }

    @Test
    fun deltaSyncConfigAndLegacyWorkerFactoryShim_validateSecurityAndUpgradeContinuity() {
        val badPublicHttpConfig = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = "http://backup.publicdomain.com:8765",
            authToken = "secret",
            deviceId = "dev-phone"
        )
        assertFalse(badPublicHttpConfig.isReadyForSync)
        assertTrue(badPublicHttpConfig.validationErrors().any { it.contains("Blocked unsafe cleartext HTTP") })

        val badPinConfig = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = "https://backup.publicdomain.com",
            authToken = "secret",
            tlsPinnedSpkiSha256 = "sha256/not-a-32-byte-digest",
            deviceId = "dev-phone"
        )
        assertFalse(badPinConfig.isReadyForSync)
        assertTrue(badPinConfig.validationErrors().any { it.contains("Invalid TLS SPKI SHA-256 pin") })

        val goodLanAndPinnedFailover = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = "http://192.168.4.20:8765",
            secondaryServerUrl = "https://100.101.102.103:8443",
            authToken = "secret",
            tlsPinnedSpkiSha256 = "sha256/" + SovereignTransportSecurityPolicy.encodeBase64(ByteArray(32) { 7 }),
            deviceId = "dev-phone"
        )
        assertTrue(
            "Expected LAN + pinned HTTPS failover config to be valid: ${goodLanAndPinnedFailover.validationErrors()}",
            goodLanAndPinnedFailover.isReadyForSync
        )

        assertTrue(
            LegacyCompatWorkerFactory.isSupportedBackupWorkerClassName(
                "com.example.smsbackuprestore.worker.BackupWorker"
            )
        )
        assertTrue(
            LegacyCompatWorkerFactory.isSupportedBackupWorkerClassName(
                "com.aim.mobilebackup.worker.BackupWorker"
            )
        )
        assertFalse(
            LegacyCompatWorkerFactory.isSupportedBackupWorkerClassName(
                "com.aim.mobilebackup.worker.UnknownWorker"
            )
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

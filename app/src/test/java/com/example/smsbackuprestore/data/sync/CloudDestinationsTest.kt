package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.auth.OAuthProvider
import com.example.smsbackuprestore.data.auth.OAuthTokenRecord
import com.example.smsbackuprestore.data.auth.OAuthTokenStore
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

class CloudDestinationsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var tokenStore: OAuthTokenStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokenStore = OAuthTokenStore(tempFolder.newFolder("cloud_tokens"))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun googleDriveDestination_healthAndResumableUpload_verifiedWithZeroPlayServices() {
        val futureExpiry = System.currentTimeMillis() + 3_600_000L
        tokenStore.saveToken(
            OAuthTokenRecord(OAuthProvider.GOOGLE_DRIVE, "gdrive-tok", "gdrive-ref", futureExpiry)
        )

        val zipFile = tempFolder.newFile("delta_gdrive.zip.aimenc")
        val payload = "encrypted-gdrive-bytes".toByteArray()
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T160000Z"

        // 1. Health
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"user":{"emailAddress":"brian@example.com"}}"""))
        // 2. Root folder lookup (empty) + create
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"root-folder-1"}"""))
        // 3. Device folder lookup (found)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[{"id":"dev-folder-2","name":"dev-phone"}]}"""))
        // 4. Resumable init -> Location
        val uploadTarget = server.url("/upload/session/abc").toString()
        server.enqueue(MockResponse().setResponseCode(200).addHeader("Location", uploadTarget))
        // 5. Resumable PUT commit
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"file-999"}"""))

        val dest = GoogleDriveDestination(
            clientId = "gdrive-client-id",
            folderName = "AIM-Mobile-Backup",
            tokenStore = tokenStore,
            apiBaseUrl = server.url("/").toString()
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("brian@example.com", (health as HealthCheckResult.Online).response.version)

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)
        assertEquals(payload.size.toLong(), (upload as DeltaUploadResult.Accepted).receipt.bytesReceived)

        // Verify requests
        assertEquals("/drive/v3/about?fields=user", server.takeRequest().path)
        assertTrue(server.takeRequest().path!!.startsWith("/drive/v3/files?q="))
        assertEquals("/drive/v3/files?fields=id", server.takeRequest().path)
        assertTrue(server.takeRequest().path!!.startsWith("/drive/v3/files?q="))
        val initReq = server.takeRequest()
        assertEquals("/upload/drive/v3/files?uploadType=resumable", initReq.path)
        assertTrue(initReq.body.readUtf8().contains("$bundleId.zip.aimenc"))
        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/upload/session/abc", putReq.path)
        assertEquals(payload.size.toLong(), putReq.bodySize)
    }

    @Test
    fun dropboxDestination_healthAndChunkedUploadSession_verified() {
        val futureExpiry = System.currentTimeMillis() + 3_600_000L
        tokenStore.saveToken(
            OAuthTokenRecord(OAuthProvider.DROPBOX, "dbx-tok", "dbx-ref", futureExpiry)
        )

        val zipFile = tempFolder.newFile("delta_dbx.zip")
        val payload = ByteArray(2_600) { idx -> (idx % 251).toByte() } // Forces 3 chunks with chunkSizeBytes=1024
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T161000Z"

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"email":"brian@dbx.example"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"session_id":"sess-42"}"""))
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"id:dbx-file"}"""))

        val base = server.url("/").toString()
        val dest = DropboxDestination(
            clientId = "dbx-client-id",
            folderName = "AIM-Mobile-Backup",
            tokenStore = tokenStore,
            apiBaseUrl = base,
            contentBaseUrl = base,
            chunkSizeBytes = 1024
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("brian@dbx.example", (health as HealthCheckResult.Online).response.version)

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)

        assertEquals("/2/users/get_current_account", server.takeRequest().path)
        val startReq = server.takeRequest()
        assertEquals("/2/files/upload_session/start", startReq.path)
        assertEquals(1024L, startReq.bodySize)
        val appendReq = server.takeRequest()
        assertEquals("/2/files/upload_session/append_v2", appendReq.path)
        assertEquals(1024L, appendReq.bodySize)
        val finishReq = server.takeRequest()
        assertEquals("/2/files/upload_session/finish", finishReq.path)
        assertEquals(552L, finishReq.bodySize)
        assertTrue(finishReq.getHeader("Dropbox-API-Arg")!!.contains("/AIM-Mobile-Backup/dev-phone/$bundleId.zip"))
    }

    @Test
    fun oneDriveDestination_healthAndChunkedGraphUploadSession_verified() {
        val futureExpiry = System.currentTimeMillis() + 3_600_000L
        tokenStore.saveToken(
            OAuthTokenRecord(OAuthProvider.ONEDRIVE, "od-tok", "od-ref", futureExpiry)
        )

        val zipFile = tempFolder.newFile("delta_od.zip")
        val payload = ByteArray(2_200) { idx -> (idx % 199).toByte() } // Forces 3 chunks with chunkSizeBytes=1024
        zipFile.writeBytes(payload)
        val sha = sha256Hex(payload)
        val bundleId = "delta_dev-phone_20261226T162000Z"

        val uploadUrl = server.url("/graph/upload/sess-99").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"driveType":"personal"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"uploadUrl":"$uploadUrl"}"""))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"od-item-1"}"""))

        val dest = OneDriveDestination(
            clientId = "od-client-id",
            folderName = "AIM-Mobile-Backup",
            tokenStore = tokenStore,
            graphBaseUrl = server.url("/").toString(),
            chunkSizeBytes = 1024
        )

        val health = dest.testHealth()
        assertTrue(health is HealthCheckResult.Online)
        assertEquals("personal", (health as HealthCheckResult.Online).response.version)

        val upload = dest.uploadBundle("dev-phone", bundleId, sha, zipFile)
        assertTrue(upload is DeltaUploadResult.Accepted)

        assertEquals("/v1.0/me/drive", server.takeRequest().path)
        val createSess = server.takeRequest()
        assertTrue(createSess.path!!.endsWith("/createUploadSession"))
        val p1 = server.takeRequest()
        assertEquals("bytes 0-1023/2200", p1.getHeader("Content-Range"))
        val p2 = server.takeRequest()
        assertEquals("bytes 1024-2047/2200", p2.getHeader("Content-Range"))
        val p3 = server.takeRequest()
        assertEquals("bytes 2048-2199/2200", p3.getHeader("Content-Range"))
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.archiver.DeltaBundleResult
import com.example.smsbackuprestore.data.crypto.BundleEncryptor
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.model.SyncWatermarks
import com.example.smsbackuprestore.data.sync.AimCalendarSyncEngine
import com.example.smsbackuprestore.data.sync.AimHttpDestination
import com.example.smsbackuprestore.data.sync.RemoteBundleDescriptor
import com.example.smsbackuprestore.data.sync.RemoteBundleDownloadResult
import com.example.smsbackuprestore.data.sync.RemoteBundleListResult
import com.example.smsbackuprestore.data.sync.S3CompatibleDestination
import com.example.smsbackuprestore.data.sync.WebDavDestination
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

class RemoteRestoreAndDestinationsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var primaryServer: MockWebServer
    private lateinit var failoverServer: MockWebServer

    @Before
    fun setUp() {
        primaryServer = MockWebServer().apply { start() }
        failoverServer = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        primaryServer.shutdown()
        failoverServer.shutdown()
    }

    private class RecordingRestoreTarget(
        private val audioRoot: File
    ) : HandsetRestoreTarget {
        val smsKeys = linkedSetOf<String>()
        val smsOrder = mutableListOf<String>()
        val callKeys = linkedSetOf<String>()

        override fun insertSmsIfMissing(sms: SmsMessage): InsertOutcome {
            val key = RestoreDeduplicationPolicy.smsFingerprint(sms.address, sms.date, sms.type, sms.body)
            if (!smsKeys.add(key)) return InsertOutcome.SKIPPED_DUPLICATE
            smsOrder.add(sms.body)
            return InsertOutcome.INSERTED
        }

        override fun insertMmsIfMissing(
            mms: RestoredMmsRecord,
            openMediaStream: (String) -> InputStream?
        ): MmsInsertResult = MmsInsertResult(InsertOutcome.INSERTED)

        override fun insertCallIfMissing(call: CallLogEntry): InsertOutcome {
            val key = RestoreDeduplicationPolicy.callFingerprint(call.number, call.date, call.type, call.duration)
            return if (callKeys.add(key)) InsertOutcome.INSERTED else InsertOutcome.SKIPPED_DUPLICATE
        }

        override fun extractAudioEntryIfMissing(
            relativeZipPath: String,
            openEntryStream: () -> InputStream?
        ): AudioExtractOutcome = DeltaBundleReader.extractNonDestructiveToDirectory(
            relativeZipPath,
            openEntryStream,
            audioRoot
        )

        override fun audioDestinationLabel(): String = audioRoot.absolutePath
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun aimHttpDestination_listsDownloadsFailsOverAndReplaysChronologicallyWithZeroTempLeftovers() = runTest {
        val staging = tempFolder.newFolder("staging")
        val workDir = tempFolder.newFolder("restore_work")
        val audioRoot = tempFolder.newFolder("audio_out")

        val builder = DeltaBundleBuilder()
        val sms1 = SmsMessage("+15551112222", 1_766_800_000_000L, 1, "Day 1 message", 1, 0L, 0)
        val sms2 = SmsMessage("+15551112222", 1_766_900_000_000L, 2, "Day 2 encrypted message", 1, 0L, 0)
        val call1 = CallLogEntry("+15551112222", 1_766_850_000_000L, 95L, 1, 1)

        val bundle1 = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = staging,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(sms1),
            callFlow = flowOf(call1),
            nowEpochMs = 1_766_800_000_000L
        ) as DeltaBundleResult.Ready

        // Bundle 2 includes overlapping sms1 (testing cross-bundle deduplication!) + new sms2, encrypted with AIMENC1
        val bundle2Plain = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = staging,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(sms1, sms2),
            nowEpochMs = 1_766_900_000_000L
        ) as DeltaBundleResult.Ready

        val bundle2EncFile = File(staging, "${bundle2Plain.bundleId}.zip.aimenc")
        val encRes = BundleEncryptor.encryptFile(
            inputFile = bundle2Plain.zipFile,
            outputFile = bundle2EncFile,
            passphrase = "sovereign-test-pass",
            iterations = 10_000
        )

        val b1Bytes = bundle1.zipFile.readBytes()
        val b2Bytes = bundle2EncFile.readBytes()

        // Primary returns 503 on list -> automatic failover to secondary server!
        primaryServer.enqueue(MockResponse().setResponseCode(503).setBody("primary unavailable"))
        // Return unsorted order from server to prove coordinator enforces chronological oldest -> newest
        failoverServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "status": "ok",
                  "device_id": "dev-phone",
                  "bundles": [
                    {
                      "bundle_id": "${bundle2Plain.bundleId}",
                      "file_name": "${bundle2EncFile.name}",
                      "size_bytes": ${b2Bytes.size},
                      "sha256": "${encRes.sha256Hex}",
                      "modified_at_ms": 1766900000000
                    },
                    {
                      "bundle_id": "${bundle1.bundleId}",
                      "file_name": "${bundle1.zipFile.name}",
                      "size_bytes": ${b1Bytes.size},
                      "sha256": "${bundle1.sha256Hex}",
                      "modified_at_ms": 1766800000000
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        // Primary serves both downloads directly with exact X-AIM-SHA256 headers
        primaryServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("X-AIM-SHA256", bundle1.sha256Hex)
                .setBody(Buffer().write(b1Bytes))
        )
        primaryServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("X-AIM-SHA256", encRes.sha256Hex)
                .setBody(Buffer().write(b2Bytes))
        )

        val dest = AimHttpDestination(
            primaryUrl = primaryServer.url("/").toString().trimEnd('/'),
            secondaryUrl = failoverServer.url("/").toString().trimEnd('/'),
            authToken = "test-secret-token",
            primaryEngine = AimCalendarSyncEngine(OkHttpClient()),
            secondaryEngine = AimCalendarSyncEngine(OkHttpClient())
        )

        val listRes = dest.listRemoteBundles("dev-phone")
        assertTrue(listRes is RemoteBundleListResult.Success)
        val successList = listRes as RemoteBundleListResult.Success
        assertEquals("Failover", successList.endpointLabel)
        assertEquals(2, successList.bundles.size)
        assertEquals(bundle1.zipFile.name, successList.bundles[0].fileName)
        assertEquals(bundle2EncFile.name, successList.bundles[1].fileName)

        val target = RecordingRestoreTarget(audioRoot)
        val coordinator = RemoteRestoreCoordinator()
        val summary = coordinator.restoreRemoteBundles(
            destination = dest,
            sourceDeviceId = "dev-phone",
            bundles = successList.bundles.reversed(), // Intentionally reversed to prove oldest -> newest enforcement
            passphrase = "sovereign-test-pass",
            options = RestoreOptions(),
            targetFactory = { target },
            tempWorkDir = workDir
        )

        assertEquals(2, summary.bundlesRestored)
        assertEquals((b1Bytes.size + b2Bytes.size).toLong(), summary.bytesDownloaded)
        assertEquals(2, summary.smsInserted)
        assertEquals(1, summary.smsSkippedDuplicate)
        assertEquals(1, summary.callsInserted)
        assertTrue(summary.errors.isEmpty())
        assertEquals(listOf("Day 1 message", "Day 2 encrypted message"), target.smsOrder)
        assertEquals("Zero temporary files may remain after remote restore", 0, workDir.listFiles()?.size ?: 0)
    }

    @Test
    fun webDavAndS3Destinations_parseXmlListingsAndVerifySha256OnDownload() {
        val dlDir = tempFolder.newFolder("downloads")
        val payload = "PK\u0003\u0004fake-zip-bytes".toByteArray()
        val payloadSha = sha256(payload)

        // 1. WebDAV PROPFIND 207 + GET
        primaryServer.enqueue(
            MockResponse().setResponseCode(207).setBody(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <d:multistatus xmlns:d="DAV:">
                  <d:response>
                    <d:href>/dav/dev-phone/</d:href>
                  </d:response>
                  <d:response>
                    <d:href>/dav/dev-phone/delta_dev-phone_20261228T100000Z.zip</d:href>
                    <d:propstat><d:prop><d:getcontentlength>${payload.size}</d:getcontentlength></d:prop></d:propstat>
                  </d:response>
                  <d:response>
                    <d:href>/dav/dev-phone/notes.txt</d:href>
                    <d:propstat><d:prop><d:getcontentlength>12</d:getcontentlength></d:prop></d:propstat>
                  </d:response>
                </d:multistatus>
                """.trimIndent()
            )
        )
        primaryServer.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val webDav = WebDavDestination(
            baseUrl = primaryServer.url("/dav").toString().trimEnd('/'),
            username = "brian",
            passwordOrToken = "pass123",
            client = OkHttpClient()
        )
        val davList = webDav.listRemoteBundles("dev-phone") as RemoteBundleListResult.Success
        assertEquals(1, davList.bundles.size)
        assertEquals("delta_dev-phone_20261228T100000Z.zip", davList.bundles.single().fileName)

        val davDl = webDav.downloadRemoteBundle(
            "dev-phone",
            davList.bundles.single(),
            File(dlDir, "dav.zip")
        ) as RemoteBundleDownloadResult.Downloaded
        assertEquals(payloadSha, davDl.sha256Hex)

        // 2. S3 ListObjectsV2 + GET with tampered SHA-256 rejection
        failoverServer.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
                  <IsTruncated>false</IsTruncated>
                  <Contents>
                    <Key>backups/dev-phone/delta_dev-phone_20261228T120000Z.zip.aimenc</Key>
                    <Size>${payload.size}</Size>
                  </Contents>
                </ListBucketResult>
                """.trimIndent()
            )
        )
        failoverServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("x-amz-meta-aim-sha256", "0".repeat(64))
                .setBody(Buffer().write(payload))
        )

        val s3 = S3CompatibleDestination(
            endpointUrl = failoverServer.url("/").toString().trimEnd('/'),
            bucket = "aim-bucket",
            region = "auto",
            accessKeyId = "AKIA_TEST",
            secretAccessKey = "SECRET_TEST",
            keyPrefix = "backups",
            client = OkHttpClient()
        )
        val s3List = s3.listRemoteBundles("dev-phone") as RemoteBundleListResult.Success
        assertEquals(1, s3List.bundles.size)
        assertTrue(s3List.bundles.single().isEncrypted)

        val tamperedDl = s3.downloadRemoteBundle(
            "dev-phone",
            s3List.bundles.single(),
            File(dlDir, "s3_tampered.zip.aimenc")
        )
        assertTrue("Tampered SHA-256 download must fail closed", tamperedDl is RemoteBundleDownloadResult.Failure)
    }
}

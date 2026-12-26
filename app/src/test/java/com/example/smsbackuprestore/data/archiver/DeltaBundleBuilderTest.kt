package com.example.smsbackuprestore.data.archiver

import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaManifest
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.MmsPart
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.model.SyncWatermarks
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipFile

class DeltaBundleBuilderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun buildBundle_producesValidFourStreamZipWithRawBinaryMmsAndExactSha256() = runTest {
        val outDir = tempFolder.newFolder("staging")
        val builder = DeltaBundleBuilder()

        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val amrBytes = "#!AMR\nfake-amr-payload".toByteArray(StandardCharsets.UTF_8)
        val propJsonBytes = """{"contact":"John Doe","direction":"in"}""".toByteArray(StandardCharsets.UTF_8)

        val sms = SmsMessage(
            address = "+15551234567",
            date = 1_766_750_400_000L,
            type = 1,
            body = "Quote <$500> & \"roof\" \u0007clean",
            read = 1,
            dateSent = 1_766_750_399_000L,
            locked = 0
        )
        val mms = MmsMessage(
            mmsId = "1042",
            address = "+15551234567",
            date = 1_766_750_390_000L,
            msgBox = 1,
            read = 1,
            dateSent = 1_766_750_389_000L,
            locked = 0,
            textBody = "Photo attached",
            parts = listOf(
                MmsPart(partId = "2", contentType = "text/plain", name = "body.txt", text = "Photo attached", dataUri = "content://mms/part/2"),
                MmsPart(partId = "3", contentType = "image/jpeg", name = "../IMG_001.jpg", text = null, dataUri = "content://mms/part/3")
            )
        )
        val call = CallLogEntry(
            number = "+15551234567",
            date = 1_766_749_800_000L,
            duration = 142L,
            type = 1,
            presentation = 1,
            contactName = "John & Jane"
        )
        val audioItem = AudioPayloadItem(
            relativePath = "audio/TalkerACR/All/phone_20261226-101530_15550199.amr",
            sizeBytes = amrBytes.size.toLong(),
            lastModifiedMs = 1_766_744_130_000L,
            openAudioStream = { ByteArrayInputStream(amrBytes) },
            sidecarRelativePath = "audio/TalkerACR/All/.props/phone_20261226-101530_15550199.amr.json",
            openSidecarStream = { ByteArrayInputStream(propJsonBytes) }
        )

        val result = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = outDir,
            currentWatermarks = SyncWatermarks(
                lastSmsTsMs = 1_766_700_000_000L,
                lastMmsTsSec = 1_766_700_000L,
                lastCallTsMs = 1_766_700_000_000L
            ),
            smsFlow = flowOf(sms),
            mmsFlow = flowOf(mms),
            callFlow = flowOf(call),
            includeMmsMedia = true,
            openMmsPartStream = { uri ->
                if (uri == "content://mms/part/3") ByteArrayInputStream(jpegBytes) else null
            },
            audioItems = listOf(audioItem),
            nowEpochMs = 1_766_750_400_000L
        )

        assertTrue(result is DeltaBundleResult.Ready)
        val ready = result as DeltaBundleResult.Ready
        assertTrue(ready.bundleId.startsWith("delta_dev-phone_"))
        assertTrue(ready.zipFile.exists())

        // Verify SHA-256 independently against disk bytes
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(ready.zipFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha, ready.sha256Hex)

        ZipFile(ready.zipFile).use { zip ->
            val names = zip.entries().toList().map { it.name }.toSet()
            assertTrue("manifest.json" in names)
            assertTrue("sms/sms_delta.xml" in names)
            assertTrue("calls/calls_delta.xml" in names)
            assertTrue("media/mms_1042_3_IMG_001.jpg" in names)
            assertTrue("audio/TalkerACR/All/phone_20261226-101530_15550199.amr" in names)
            assertTrue("audio/TalkerACR/All/.props/phone_20261226-101530_15550199.amr.json" in names)

            val smsXml = zip.getInputStream(zip.getEntry("sms/sms_delta.xml")).bufferedReader().readText()
            assertTrue(smsXml.contains("<smses count=\"2\">"))
            assertTrue(smsXml.contains("file=\"media/mms_1042_3_IMG_001.jpg\""))
            assertFalse("Base64 data attribute must never appear in v1 delta XML", smsXml.contains(" data=\""))
            assertFalse("XML 1.0 control char 0x07 must be stripped", smsXml.contains("\u0007"))
            assertTrue(smsXml.contains("&amp; &quot;roof&quot;"))

            val mediaBytes = zip.getInputStream(zip.getEntry("media/mms_1042_3_IMG_001.jpg")).readBytes()
            assertArrayEquals(jpegBytes, mediaBytes)

            val callsXml = zip.getInputStream(zip.getEntry("calls/calls_delta.xml")).bufferedReader().readText()
            assertTrue(callsXml.contains("<calls count=\"1\">"))
            assertTrue(callsXml.contains("John &amp; Jane"))

            val manifestStr = zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().readText()
            val manifest = json.decodeFromString<DeltaManifest>(manifestStr)
            assertEquals("1.0", manifest.schemaVersion)
            assertEquals("dev-phone", manifest.deviceId)
            assertEquals(1, manifest.counts.sms)
            assertEquals(1, manifest.counts.mms)
            assertEquals(1, manifest.counts.media)
            assertEquals(1, manifest.counts.calls)
            assertEquals(1, manifest.counts.audio)
            assertEquals(1_766_750_400_000L, manifest.watermarks.smsMaxTsMs)
            assertEquals(1_766_750_390L, manifest.watermarks.mmsMaxTsSec)
            assertEquals(1_766_749_800_000L, manifest.watermarks.callMaxTsMs)
            assertEquals(listOf("audio/TalkerACR/All/phone_20261226-101530_15550199.amr"), manifest.audioFiles)
        }
    }

    @Test
    fun buildBundle_emptyStreams_returnsEmptyAndLeavesNoZipBehind() = runTest {
        val outDir = tempFolder.newFolder("empty_staging")
        val builder = DeltaBundleBuilder()

        val result = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = outDir,
            currentWatermarks = SyncWatermarks()
        )

        assertTrue(result is DeltaBundleResult.Empty)
        assertEquals(0, outDir.listFiles()?.size ?: 0)
    }
}

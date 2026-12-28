package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.archiver.AudioPayloadItem
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.archiver.DeltaBundleResult
import com.example.smsbackuprestore.data.crypto.BundleEncryptor
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.MmsPart
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.model.SyncWatermarks
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DeltaBundleReaderAndRestoreEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeHandsetRestoreTarget(
        private val audioOutputRoot: File
    ) : HandsetRestoreTarget {
        val smsKeys = linkedSetOf<String>()
        val smsRecords = mutableListOf<SmsMessage>()
        val mmsKeys = linkedSetOf<String>()
        val mmsRecords = mutableListOf<RestoredMmsRecord>()
        val mmsMediaBytes = linkedMapOf<String, ByteArray>()
        val callKeys = linkedSetOf<String>()
        val callRecords = mutableListOf<CallLogEntry>()

        override fun insertSmsIfMissing(sms: SmsMessage): InsertOutcome {
            val key = RestoreDeduplicationPolicy.smsFingerprint(sms.address, sms.date, sms.type, sms.body)
            if (!smsKeys.add(key)) return InsertOutcome.SKIPPED_DUPLICATE
            smsRecords.add(sms)
            return InsertOutcome.INSERTED
        }

        override fun insertMmsIfMissing(
            mms: RestoredMmsRecord,
            openMediaStream: (String) -> InputStream?
        ): MmsInsertResult {
            val textHint = mms.parts.firstOrNull { it.contentType == "text/plain" }?.text
            val key = RestoreDeduplicationPolicy.mmsFingerprint(mms.address, mms.dateMs, mms.msgBox, textHint)
            if (!mmsKeys.add(key)) return MmsInsertResult(InsertOutcome.SKIPPED_DUPLICATE)
            var mediaWritten = 0
            for (part in mms.parts) {
                val path = part.mediaZipPath ?: continue
                val bytes = openMediaStream(path)?.use { it.readBytes() } ?: continue
                mmsMediaBytes[path] = bytes
                mediaWritten++
            }
            mmsRecords.add(mms)
            return MmsInsertResult(InsertOutcome.INSERTED, mediaPartsWritten = mediaWritten)
        }

        override fun insertCallIfMissing(call: CallLogEntry): InsertOutcome {
            val key = RestoreDeduplicationPolicy.callFingerprint(call.number, call.date, call.type, call.duration)
            if (!callKeys.add(key)) return InsertOutcome.SKIPPED_DUPLICATE
            callRecords.add(call)
            return InsertOutcome.INSERTED
        }

        override fun extractAudioEntryIfMissing(
            relativeZipPath: String,
            openEntryStream: () -> InputStream?
        ): AudioExtractOutcome {
            return DeltaBundleReader.extractNonDestructiveToDirectory(
                relativeZipPath = relativeZipPath,
                openStream = openEntryStream,
                targetRootDir = audioOutputRoot
            )
        }

        override fun audioDestinationLabel(): String = audioOutputRoot.absolutePath
    }

    @Test
    fun roundTrip_fourStreamBundle_restoresAllStreamsAndDeduplicatesOnSecondRun() = runTest {
        val staging = tempFolder.newFolder("staging")
        val workDir = tempFolder.newFolder("restore_work")
        val audioOut = tempFolder.newFolder("restored_audio")

        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7, 6)
        val m4aBytes = "FAKE-M4A-AUDIO-STREAM-001".toByteArray(StandardCharsets.UTF_8)
        val sidecarBytes = """{"schema_version":2,"contact":"Alice"}""".toByteArray(StandardCharsets.UTF_8)

        val sms = SmsMessage(
            address = "+1 (555) 123-4567",
            date = 1_766_900_000_000L,
            type = 1,
            body = "Roof estimate <$950> & \"shingles\"",
            read = 1,
            dateSent = 1_766_899_999_000L,
            locked = 0,
            contactName = "Alice"
        )
        val mms = MmsMessage(
            mmsId = "404",
            address = "+15551234567",
            date = 1_766_900_100_000L,
            msgBox = 2,
            read = 1,
            dateSent = 1_766_900_098_000L,
            locked = 0,
            textBody = "Here is the photo",
            parts = listOf(
                MmsPart("1", "text/plain", "body.txt", "Here is the photo", "content://mms/part/1"),
                MmsPart("2", "image/jpeg", "roof.jpg", null, "content://mms/part/2")
            )
        )
        val call = CallLogEntry(
            number = "+15551234567",
            date = 1_766_900_200_000L,
            duration = 215L,
            type = 2,
            presentation = 1,
            contactName = "Alice"
        )
        val audio = AudioPayloadItem(
            relativePath = "audio/TalkerACR/All/call_20261228_alice.m4a",
            sizeBytes = m4aBytes.size.toLong(),
            lastModifiedMs = 1_766_900_250_000L,
            openAudioStream = { ByteArrayInputStream(m4aBytes) },
            sidecarRelativePath = "audio/TalkerACR/All/.props/call_20261228_alice.m4a.json",
            openSidecarStream = { ByteArrayInputStream(sidecarBytes) }
        )

        val built = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = staging,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(sms),
            mmsFlow = flowOf(mms),
            callFlow = flowOf(call),
            openMmsPartStream = { uri -> if (uri == "content://mms/part/2") ByteArrayInputStream(jpegBytes) else null },
            audioItems = listOf(audio),
            nowEpochMs = 1_766_900_300_000L
        ) as DeltaBundleResult.Ready

        val reader = DeltaBundleReader()
        val inspection = reader.inspect(built.zipFile, passphrase = null, tempWorkDir = workDir)
        assertFalse(inspection.isEncrypted)
        assertFalse(inspection.requiresPassphrase)
        assertEquals("dev-phone", inspection.deviceId)
        assertEquals(built.bundleId, inspection.bundleId)
        assertEquals(built.sha256Hex, inspection.sha256Hex)
        assertEquals(1, inspection.smsCount)
        assertEquals(1, inspection.mmsCount)
        assertEquals(1, inspection.mediaEntryCount)
        assertEquals(1, inspection.callCount)
        assertEquals(1, inspection.audioEntryCount)

        val target = FakeHandsetRestoreTarget(audioOut)
        val engine = RestoreEngine(reader)

        // First run: inserts everything
        val first = engine.restore(
            sourceFile = built.zipFile,
            passphrase = null,
            options = RestoreOptions(),
            target = target,
            tempWorkDir = workDir
        )
        assertEquals(1, first.smsInserted)
        assertEquals(0, first.smsSkippedDuplicate)
        assertEquals(1, first.mmsInserted)
        assertEquals(1, first.mmsMediaRestored)
        assertEquals(1, first.callsInserted)
        assertEquals(1, first.audioExtracted)
        assertEquals(0, first.audioSkippedExisting)
        assertTrue(first.errors.isEmpty())

        assertEquals(sms.body, target.smsRecords.single().body)
        assertArrayEquals(jpegBytes, target.mmsMediaBytes.values.single())
        assertEquals(215L, target.callRecords.single().duration)

        val extractedAudio = File(audioOut, "audio/TalkerACR/All/call_20261228_alice.m4a")
        val extractedSidecar = File(audioOut, "audio/TalkerACR/All/.props/call_20261228_alice.m4a.json")
        assertTrue(extractedAudio.exists())
        assertTrue(extractedSidecar.exists())
        assertArrayEquals(m4aBytes, extractedAudio.readBytes())
        assertArrayEquals(sidecarBytes, extractedSidecar.readBytes())

        // Second run on identical bundle: 100% deduplicated, zero overwrites
        val second = engine.restore(
            sourceFile = built.zipFile,
            passphrase = null,
            options = RestoreOptions(),
            target = target,
            tempWorkDir = workDir
        )
        assertEquals(0, second.smsInserted)
        assertEquals(1, second.smsSkippedDuplicate)
        assertEquals(0, second.mmsInserted)
        assertEquals(1, second.mmsSkippedDuplicate)
        assertEquals(0, second.callsInserted)
        assertEquals(1, second.callsSkippedDuplicate)
        assertEquals(0, second.audioExtracted)
        assertEquals(1, second.audioSkippedExisting)
        assertTrue(second.errors.isEmpty())
    }

    @Test
    fun encryptedAimEncBundle_requiresPassphraseDecryptsRestoresAndCleansTempFiles() = runTest {
        val staging = tempFolder.newFolder("enc_staging")
        val workDir = tempFolder.newFolder("enc_work")
        val audioOut = tempFolder.newFolder("enc_audio")

        val sms = SmsMessage(
            address = "+15559876543",
            date = 1_766_910_000_000L,
            type = 2,
            body = "Encrypted sovereign test",
            read = 1,
            dateSent = 1_766_909_995_000L,
            locked = 0
        )
        val built = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = staging,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(sms),
            nowEpochMs = 1_766_910_000_000L
        ) as DeltaBundleResult.Ready

        val encryptedFile = File(staging, "${built.bundleId}.zip.aimenc")
        BundleEncryptor.encryptFile(
            inputFile = built.zipFile,
            outputFile = encryptedFile,
            passphrase = "sovereign-passphrase-2026",
            iterations = 10_000
        )

        val reader = DeltaBundleReader()
        assertTrue(reader.isAimEncFile(encryptedFile))

        // Inspect without passphrase -> safely detects encryption without failing
        val lockedInspection = reader.inspect(encryptedFile, passphrase = null, tempWorkDir = workDir)
        assertTrue(lockedInspection.isEncrypted)
        assertTrue(lockedInspection.requiresPassphrase)
        assertNull(lockedInspection.manifest)

        // Wrong passphrase -> fails cleanly and leaves zero decrypted temp files
        var wrongPassFailed = false
        try {
            reader.inspect(encryptedFile, passphrase = "wrong-password", tempWorkDir = workDir)
        } catch (_: Exception) {
            wrongPassFailed = true
        }
        assertTrue(wrongPassFailed)
        assertEquals(0, workDir.listFiles()?.size ?: 0)

        // Correct passphrase -> inspects & restores cleanly and wipes temp decrypted ZIP
        val unlockedInspection = reader.inspect(
            encryptedFile,
            passphrase = "sovereign-passphrase-2026",
            tempWorkDir = workDir
        )
        assertTrue(unlockedInspection.isEncrypted)
        assertFalse(unlockedInspection.requiresPassphrase)
        assertNotNull(unlockedInspection.manifest)
        assertEquals(1, unlockedInspection.smsCount)

        val target = FakeHandsetRestoreTarget(audioOut)
        val summary = RestoreEngine(reader).restore(
            sourceFile = encryptedFile,
            passphrase = "sovereign-passphrase-2026",
            options = RestoreOptions(restoreSms = true, restoreMms = false, restoreCalls = false, restoreAudio = false),
            target = target,
            tempWorkDir = workDir
        )
        assertEquals(1, summary.smsInserted)
        assertEquals("Encrypted sovereign test", target.smsRecords.single().body)
        assertEquals("Decrypted temp ZIP must be deleted immediately after restore", 0, workDir.listFiles()?.size ?: 0)
    }

    @Test
    fun zipSlipAndLegacyManifestlessFallback_handledSafely() {
        val workDir = tempFolder.newFolder("slip_work")
        val evilZip = File(workDir, "evil.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../etc/passwd"))
            zos.write("nope".toByteArray())
            zos.closeEntry()
        }

        val reader = DeltaBundleReader()
        var rejected = false
        try {
            reader.inspectZipFile(evilZip)
        } catch (_: SecurityException) {
            rejected = true
        }
        assertTrue("Zip-slip entry must throw SecurityException", rejected)

        // Valid manifest-less ZIP fallback
        val legacyZip = File(workDir, "legacy_backup.zip")
        ZipOutputStream(FileOutputStream(legacyZip)).use { zos ->
            zos.putNextEntry(ZipEntry("sms/sms_delta.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?><smses count="1"><sms address="+15550001111" date="1766920000000" type="1" body="Hello legacy" read="1" date_sent="0" locked="0" /></smses>"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
        }

        val inspection = reader.inspectZipFile(legacyZip)
        assertNull(inspection.manifest)
        assertEquals(1, inspection.smsCount)
        assertEquals(0, inspection.callCount)
    }

    @Test
    fun deduplicationPolicy_normalizesPhoneNumbersAndDualScaleMmsTimestamps() {
        assertEquals("+15551234567", RestoreDeduplicationPolicy.normalizeAddress("+1 (555) 123-4567"))
        assertTrue(RestoreDeduplicationPolicy.addressesMatch("+15551234567", "555-123-4567"))
        assertFalse(RestoreDeduplicationPolicy.addressesMatch("+15551234567", "+15559998888"))
        assertEquals("google", RestoreDeduplicationPolicy.normalizeAddress("  Google  "))

        val fpMs = RestoreDeduplicationPolicy.mmsFingerprint("+15551234567", 1_766_900_100_000L, 1, "Hi")
        val fpSec = RestoreDeduplicationPolicy.mmsFingerprint("+1 (555) 123-4567", 1_766_900_100L, 1, "Hi")
        assertEquals(fpMs, fpSec)

        assertNull(RestoreDeduplicationPolicy.sanitizeSafeZipPath("../escape.jpg"))
        assertNull(RestoreDeduplicationPolicy.sanitizeSafeZipPath("/abs/path.jpg"))
        assertNull(RestoreDeduplicationPolicy.sanitizeSafeZipPath("C:/windows/system.ini"))
        assertEquals("media/mms_1_2_photo.jpg", RestoreDeduplicationPolicy.sanitizeSafeZipPath("media/mms_1_2_photo.jpg"))
    }
}

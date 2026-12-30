package com.aim.mobilebackup.data.restore

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.net.Uri
import android.provider.CallLog
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.aim.mobilebackup.data.archiver.AudioAttachmentStream
import com.aim.mobilebackup.data.archiver.AudioPayloadItem
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.archiver.DeltaBundleResult
import com.aim.mobilebackup.data.crypto.BundleEncryptor
import com.aim.mobilebackup.data.extraction.CallLogExtractionEngine
import com.aim.mobilebackup.data.extraction.MmsExtractionEngine
import com.aim.mobilebackup.data.extraction.SmsExtractionEngine
import com.aim.mobilebackup.data.model.SyncWatermarks
import com.aim.mobilebackup.testutil.FakeHandsetTelephonyProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidHandsetRestoreTargetRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: Application
    private lateinit var provider: FakeHandsetTelephonyProvider

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        provider = FakeHandsetTelephonyProvider.install(tempFolder.newFolder("restore_provider_blobs"))
    }

    private fun setDefaultSmsRole(held: Boolean) {
        val roleManager = app.getSystemService(RoleManager::class.java)
        val shadowRoleManager = Shadows.shadowOf(roleManager)
        shadowRoleManager.addAvailableRole(RoleManager.ROLE_SMS)
        if (held) {
            shadowRoleManager.addHeldRole(RoleManager.ROLE_SMS)
        } else if (roleManager.isRoleHeld(RoleManager.ROLE_SMS)) {
            shadowRoleManager.removeHeldRole(RoleManager.ROLE_SMS)
        }
    }

    @Test
    fun fullRoundTrip_providerToAimEnc1BundleToRestoreTarget_restoresMultipartMmsByteForByteWithZeroDeletes() = runTest {
        // 1. Seed source handset ContentProvider with SMS, multipart MMS (text + binary JPEG + binary MP4), and Call Log
        provider.seedSms(
            address = "+1 (555) 010-9999",
            dateMs = 1_767_010_000_000L,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            body = "Sovereign SMS round-trip check"
        )

        val mid = provider.seedMms(
            rawDate = 1_767_010_120L,
            rawDateSent = 1_767_010_118L,
            msgBox = Telephony.Mms.MESSAGE_BOX_INBOX,
            addresses = listOf("+15550109999")
        )
        provider.seedMmsPart(
            mid = mid,
            contentType = "text/plain",
            name = "caption.txt",
            textColumnValue = "Family photo & short clip",
            seq = 0
        )
        val expectedJpegBytes = ByteArray(4096) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val expectedMp4Bytes = ByteArray(8192) { idx -> ((idx * 17 + 0xA5) and 0xFF).toByte() }
        provider.seedMmsPart(
            mid = mid,
            contentType = "image/jpeg",
            name = "s23_camera.jpg",
            binaryPayload = expectedJpegBytes,
            seq = 1
        )
        provider.seedMmsPart(
            mid = mid,
            contentType = "video/mp4",
            name = "clip.mp4",
            binaryPayload = expectedMp4Bytes,
            seq = 2
        )

        provider.seedCall(
            number = "5550109999",
            dateMs = 1_767_010_200_000L,
            durationSec = 184L,
            type = CallLog.Calls.OUTGOING_TYPE,
            cachedName = "Primary Contact"
        )

        val smsEngine = SmsExtractionEngine(app.contentResolver)
        val mmsEngine = MmsExtractionEngine(app.contentResolver)
        val callEngine = CallLogExtractionEngine(app.contentResolver)

        // 2. Build Delta ZIP from live ContentProvider streams + Schema v2.1 audio/sidecar/bookmark photo
        val buildDir = tempFolder.newFolder("bundle_build")
        val audioBytes = "aim-recorder-m4a-payload-bytes".toByteArray(StandardCharsets.UTF_8)
        val sidecarBytes = """{"schema":2,"contact":"Primary Contact"}""".toByteArray(StandardCharsets.UTF_8)
        val bookmarkPhotoBytes = "bookmark-jpeg-payload".toByteArray(StandardCharsets.UTF_8)

        val bundleRes = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = buildDir,
            currentWatermarks = SyncWatermarks(),
            smsFlow = smsEngine.extractSms(0L),
            mmsFlow = mmsEngine.extractMms(0L),
            callFlow = callEngine.extractCallLogs(0L),
            includeMmsMedia = true,
            openMmsPartStream = { uriStr -> app.contentResolver.openInputStream(Uri.parse(uriStr)) },
            maxMmsMediaBytes = 20_000_000L,
            audioItems = listOf(
                AudioPayloadItem(
                    relativePath = "audio/TalkerACR/All/20261230_call.m4a",
                    sizeBytes = audioBytes.size.toLong(),
                    lastModifiedMs = 1_767_010_300_000L,
                    openAudioStream = { ByteArrayInputStream(audioBytes) },
                    sidecarRelativePath = "audio/TalkerACR/All/.props/20261230_call.json",
                    openSidecarStream = { ByteArrayInputStream(sidecarBytes) },
                    attachmentStreams = listOf(
                        AudioAttachmentStream(
                            relativePath = "audio/TalkerACR/All/.props/media/20261230_call_15000.jpg",
                            openStream = { ByteArrayInputStream(bookmarkPhotoBytes) }
                        )
                    )
                )
            )
        ) as DeltaBundleResult.Ready

        // 3. Encrypt into AIMENC1 (.zip.aimenc)
        val passphrase = "sovereign-robolectric-roundtrip-key"
        val encryptedBundle = File(buildDir, "${bundleRes.bundleId}.zip.aimenc")
        BundleEncryptor.encryptFile(
            inputFile = bundleRes.zipFile,
            outputFile = encryptedBundle,
            passphrase = passphrase,
            iterations = 15_000
        )

        // 4. Simulate clean factory-fresh target phone (clear provider rows while keeping deleteCallCount tracker)
        provider.clearAllDataPreservingCounters()
        assertEquals(0, smsEngine.getCount(0L))
        assertEquals(0, mmsEngine.getCount(0L))
        assertEquals(0, callEngine.getCount(0L))

        // 5. Fail-closed guard test: without ROLE_SMS or WRITE_CALL_LOG, SMS/MMS/Call inserts MUST fail safely
        setDefaultSmsRole(false)
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.WRITE_CALL_LOG)
        val restoreEngine = RestoreEngine()
        val unprivilegedTarget = AndroidHandsetRestoreTarget(app, bundleRes.bundleId)
        val deniedSummary = restoreEngine.restore(
            sourceFile = encryptedBundle,
            passphrase = passphrase,
            options = RestoreOptions(
                restoreSms = true,
                restoreMms = true,
                restoreCalls = true,
                restoreAudio = false
            ),
            target = unprivilegedTarget,
            tempWorkDir = tempFolder.newFolder("restore_work_denied")
        )
        assertEquals(0, deniedSummary.smsInserted)
        assertEquals(0, deniedSummary.mmsInserted)
        assertEquals(0, deniedSummary.callsInserted)
        assertEquals(3, deniedSummary.errors.size)
        assertEquals("Zero-Deletion Policy violated on denied restore", 0, provider.deleteCallCount)

        // 6. Grant temporary ROLE_SMS + WRITE_CALL_LOG and execute full E2E restore
        setDefaultSmsRole(true)
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_SMS
        )
        val privilegedTarget = AndroidHandsetRestoreTarget(app, bundleRes.bundleId)
        val firstRestore = restoreEngine.restore(
            sourceFile = encryptedBundle,
            passphrase = passphrase,
            options = RestoreOptions(
                restoreSms = true,
                restoreMms = true,
                restoreCalls = true,
                restoreAudio = true
            ),
            target = privilegedTarget,
            tempWorkDir = tempFolder.newFolder("restore_work_ok")
        )

        assertEquals("Expected zero errors on privileged restore: ${firstRestore.errors}", 0, firstRestore.errors.size)
        assertEquals(1, firstRestore.smsInserted)
        assertEquals(1, firstRestore.mmsInserted)
        assertEquals(2, firstRestore.mmsMediaRestored)
        assertEquals(1, firstRestore.callsInserted)
        assertEquals(1, firstRestore.audioExtracted)

        // 7. Re-extract from target phone's ContentProvider via production extraction engines and prove byte-for-byte parity!
        val restoredSms = smsEngine.extractSms(0L).toList()
        assertEquals(1, restoredSms.size)
        assertEquals("Sovereign SMS round-trip check", restoredSms[0].body)

        val restoredMms = mmsEngine.extractMms(0L).toList()
        assertEquals(1, restoredMms.size)
        assertEquals("+15550109999", restoredMms[0].address)
        assertEquals("Family photo & short clip", restoredMms[0].textBody)
        assertEquals(3, restoredMms[0].parts.size)

        val restoredJpegPart = restoredMms[0].parts.first { it.contentType == "image/jpeg" }
        val restoredMp4Part = restoredMms[0].parts.first { it.contentType == "video/mp4" }
        val actualJpegBytes = app.contentResolver.openInputStream(Uri.parse(restoredJpegPart.dataUri!!))!!.use { it.readBytes() }
        val actualMp4Bytes = app.contentResolver.openInputStream(Uri.parse(restoredMp4Part.dataUri!!))!!.use { it.readBytes() }
        assertArrayEquals("JPEG attachment bytes must match byte-for-byte after restore", expectedJpegBytes, actualJpegBytes)
        assertArrayEquals("MP4 attachment bytes must match byte-for-byte after restore", expectedMp4Bytes, actualMp4Bytes)

        val restoredCalls = callEngine.extractCallLogs(0L).toList()
        assertEquals(1, restoredCalls.size)
        assertEquals(184L, restoredCalls[0].duration)
        assertEquals("Primary Contact", restoredCalls[0].contactName)

        val audioRoot = File(privilegedTarget.audioDestinationLabel())
        assertArrayEquals(audioBytes, File(audioRoot, "audio/TalkerACR/All/20261230_call.m4a").readBytes())
        assertArrayEquals(sidecarBytes, File(audioRoot, "audio/TalkerACR/All/.props/20261230_call.json").readBytes())
        assertArrayEquals(bookmarkPhotoBytes, File(audioRoot, "audio/TalkerACR/All/.props/media/20261230_call_15000.jpg").readBytes())

        // 8. Re-run exact same restore a second time -> idempotency check (100% SKIPPED_DUPLICATE, 0 duplicates inserted!)
        val secondRestore = restoreEngine.restore(
            sourceFile = encryptedBundle,
            passphrase = passphrase,
            options = RestoreOptions(
                restoreSms = true,
                restoreMms = true,
                restoreCalls = true,
                restoreAudio = true
            ),
            target = privilegedTarget,
            tempWorkDir = tempFolder.newFolder("restore_work_repeat")
        )
        assertEquals(0, secondRestore.smsInserted)
        assertEquals(1, secondRestore.smsSkippedDuplicate)
        assertEquals(0, secondRestore.mmsInserted)
        assertEquals(1, secondRestore.mmsSkippedDuplicate)
        assertEquals(0, secondRestore.callsInserted)
        assertEquals(1, secondRestore.callsSkippedDuplicate)
        assertEquals(0, secondRestore.audioExtracted)
        assertEquals(1, secondRestore.audioSkippedExisting)
        assertEquals(1, smsEngine.getCount(0L))
        assertEquals(1, mmsEngine.getCount(0L))
        assertEquals(1, callEngine.getCount(0L))

        // 9. Hard Mathematical Invariant: Zero-Deletion Handset Policy
        assertEquals(
            "Zero-Deletion Handset Policy: AndroidHandsetRestoreTarget and extractors MUST NEVER invoke ContentResolver.delete",
            0,
            provider.deleteCallCount
        )
        assertTrue(provider.deletedUris.isEmpty())
    }
}

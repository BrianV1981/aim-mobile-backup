package com.aim.mobilebackup.data.extraction

import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.aim.mobilebackup.testutil.FakeHandsetTelephonyProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExtractionEnginesRobolectricTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var provider: FakeHandsetTelephonyProvider
    private lateinit var smsEngine: SmsExtractionEngine
    private lateinit var mmsEngine: MmsExtractionEngine
    private lateinit var callEngine: CallLogExtractionEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = FakeHandsetTelephonyProvider.install(tempFolder.newFolder("telephony_blobs"))
        smsEngine = SmsExtractionEngine(context.contentResolver)
        mmsEngine = MmsExtractionEngine(context.contentResolver)
        callEngine = CallLogExtractionEngine(context.contentResolver)
    }

    @Test
    fun smsAndCallExtraction_filtersByWatermarkHandlesNullsMissingVendorColumnsAndNullCursors() = runTest {
        provider.seedSms(
            address = "+15550001",
            dateMs = 1_767_000_000_000L,
            type = Telephony.Sms.MESSAGE_TYPE_INBOX,
            body = "Older baseline SMS"
        )
        provider.seedSms(
            address = null,
            dateMs = 1_767_000_500_000L,
            type = Telephony.Sms.MESSAGE_TYPE_SENT,
            body = null,
            subscriptionId = 2
        )
        provider.seedCall(
            number = "+15550009",
            dateMs = 1_767_000_100_000L,
            durationSec = 45L,
            type = CallLog.Calls.INCOMING_TYPE,
            cachedName = "Alice",
            phoneAccountId = "3"
        )
        provider.seedCall(
            number = null,
            dateMs = 1_767_000_600_000L,
            durationSec = 120L,
            type = CallLog.Calls.OUTGOING_TYPE,
            cachedName = null,
            phoneAccountId = "not-an-int"
        )

        // Watermark filtering (> 1_767_000_200_000L)
        assertEquals(2, smsEngine.getCount(0L))
        assertEquals(1, smsEngine.getCount(1_767_000_200_000L))
        val recentSms = smsEngine.extractSms(1_767_000_200_000L).toList()
        assertEquals(1, recentSms.size)
        assertEquals("", recentSms[0].address)
        assertEquals("", recentSms[0].body)
        assertEquals(2, recentSms[0].subscriptionId)

        assertEquals(2, callEngine.getCount(0L))
        val allCalls = callEngine.extractCallLogs(0L).toList()
        assertEquals(2, allCalls.size)
        assertEquals("Alice", allCalls[0].contactName)
        assertEquals(3, allCalls[0].subscriptionId)
        assertEquals("", allCalls[1].number)
        assertEquals(-1, allCalls[1].subscriptionId)

        // Missing optional OEM columns (SUBSCRIPTION_ID / DATE_SENT / LOCKED / CACHED_NAME / PHONE_ACCOUNT_ID)
        provider.omitOptionalVendorColumns = true
        val strippedSms = smsEngine.extractSms(0L).toList()
        assertEquals(2, strippedSms.size)
        assertEquals(-1, strippedSms[0].subscriptionId)
        assertEquals(0L, strippedSms[0].dateSent)
        assertEquals(0, strippedSms[0].locked)

        val strippedCalls = callEngine.extractCallLogs(0L).toList()
        assertEquals(2, strippedCalls.size)
        assertEquals(-1, strippedCalls[0].subscriptionId)
        assertNull(strippedCalls[0].contactName)
        assertEquals(1, strippedCalls[0].presentation)

        // Null cursor safety (OEM permission revocation / locked direct-boot state)
        provider.returnNullCursors = true
        assertEquals(0, smsEngine.getCount(0L))
        assertTrue(smsEngine.extractSms(0L).toList().isEmpty())
        assertEquals(0, mmsEngine.getCount(0L))
        assertTrue(mmsEngine.extractMms(0L).toList().isEmpty())
        assertEquals(0, callEngine.getCount(0L))
        assertTrue(callEngine.extractCallLogs(0L).toList().isEmpty())

        assertEquals("Extraction engines MUST be strictly read-only", 0, provider.deleteCallCount)
        assertEquals(0, provider.insertCallCount)
        assertEquals(0, provider.updateCallCount)
    }

    @Test
    fun mmsExtraction_traversesRelationalTablesNormalizesDualScaleDatesStreamsFallbackTextAndRecoversBrokenParts() = runTest {
        // Row 1: Standard AOSP 10-digit seconds timestamp + insert-address-token filtered + group ~ join
        val midSec = provider.seedMms(
            rawDate = 1_767_001_000L, // 10-digit seconds -> 1_767_001_000_000 ms
            rawDateSent = 1_767_000_999L,
            msgBox = Telephony.Mms.MESSAGE_BOX_INBOX,
            addresses = listOf("insert-address-token", "+15551111", "+15552222", "+15551111")
        )
        provider.seedMmsPart(
            mid = midSec,
            contentType = "application/smil",
            name = "smil.xml",
            textColumnValue = "<smil/>",
            seq = 0
        )
        // Text part where cursor "text" column is null and must be read via openInputStream("content://mms/part/<id>")
        val streamOnlyTextPartId = provider.seedMmsPart(
            mid = midSec,
            contentType = "text/plain",
            name = null,
            contentLocation = "body.txt",
            textColumnValue = null,
            binaryPayload = "RCS 1-on-1 streamed body".toByteArray(StandardCharsets.UTF_8),
            seq = 1
        )
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val jpegPartId = provider.seedMmsPart(
            mid = midSec,
            contentType = "image/jpeg",
            name = "null",
            contentLocation = "photo_s23.jpg",
            binaryPayload = jpegBytes,
            seq = 2
        )

        // Row 2: Vendor 13-digit millisecond timestamp + unreadable/deleted text part stream recovery
        val midMs = provider.seedMms(
            rawDate = 1_767_002_500_000L, // 13-digit ms
            rawDateSent = 1_767_002_500_000L,
            msgBox = Telephony.Mms.MESSAGE_BOX_SENT,
            addresses = emptyList()
        )
        val brokenTextPartId = provider.seedMmsPart(
            mid = midMs,
            contentType = "text/plain",
            name = "missing.txt",
            textColumnValue = null,
            binaryPayload = null,
            seq = 0
        )
        provider.brokenPartIds.add(brokenTextPartId)

        // Query with sinceTimestampSec = 1_767_000_500L (both rows match dual-scale predicate)
        assertEquals(2, mmsEngine.getCount(1_767_000_500L))
        // Query with sinceTimestampSec = 1_767_001_500L (only the 13-digit ms row is newer!)
        assertEquals(1, mmsEngine.getCount(1_767_001_500L))

        val extracted = mmsEngine.extractMms(1_767_000_500L).toList()
        assertEquals(2, extracted.size)

        val first = extracted[0]
        assertEquals("+15551111~+15552222", first.address)
        assertEquals(1_767_001_000_000L, first.date)
        assertEquals(1_767_000_999_000L, first.dateSent)
        assertEquals("RCS 1-on-1 streamed body", first.textBody)
        assertEquals(3, first.parts.size)
        val imgPart = first.parts.first { it.partId == jpegPartId }
        assertEquals("photo_s23.jpg", imgPart.name)
        assertTrue(streamOnlyTextPartId.isNotBlank())
        val streamedBinary = context.contentResolver.openInputStream(android.net.Uri.parse(imgPart.dataUri!!))!!.use {
            it.readBytes()
        }
        assertArrayEquals(jpegBytes, streamedBinary)

        val second = extracted[1]
        assertEquals("Unknown", second.address)
        assertEquals(1_767_002_500_000L, second.date)
        assertNull("Unreadable part InputStream must degrade cleanly to null without crashing batch", second.textBody)

        assertEquals(0, provider.deleteCallCount)
    }
}

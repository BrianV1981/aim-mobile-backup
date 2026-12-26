package com.example.smsbackuprestore.data.state

import com.example.smsbackuprestore.data.model.DeltaCounts
import com.example.smsbackuprestore.data.model.SyncHistoryEntry
import com.example.smsbackuprestore.data.model.SyncOutcomeStatus
import com.example.smsbackuprestore.data.model.SyncTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class SyncHistoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun emptyStore_returnsEmptyList() {
        val store = SyncHistoryStore(tempFolder.newFolder("empty_history"))
        assertTrue(store.readEntries().isEmpty())
    }

    @Test
    fun append_persistsNewestFirstAcrossInstances() {
        val dir = tempFolder.newFolder("persist_history")
        val store1 = SyncHistoryStore(dir)

        store1.append(sampleEntry(id = "run-1", outcome = SyncOutcomeStatus.UP_TO_DATE, bytes = 0L))
        store1.append(sampleEntry(id = "run-2", outcome = SyncOutcomeStatus.SYNCED, bytes = 4096L))
        store1.append(sampleEntry(id = "run-3", outcome = SyncOutcomeStatus.FAILED, error = "HTTP 500"))

        val reloaded = SyncHistoryStore(dir).readEntries()
        assertEquals(3, reloaded.size)
        assertEquals("run-3", reloaded[0].id)
        assertEquals(SyncOutcomeStatus.FAILED, reloaded[0].outcome)
        assertEquals("HTTP 500", reloaded[0].errorMessage)
        assertEquals("run-2", reloaded[1].id)
        assertEquals(4096L, reloaded[1].bytesSent)
        assertEquals("run-1", reloaded[2].id)
    }

    @Test
    fun ringBufferCap_evictsOldestEntriesBeyondMax() {
        val dir = tempFolder.newFolder("cap_history")
        val store = SyncHistoryStore(dir, maxEntries = 3)

        for (i in 1..5) {
            store.append(sampleEntry(id = "run-$i", outcome = SyncOutcomeStatus.SYNCED, bytes = i * 100L))
        }

        val entries = store.readEntries()
        assertEquals(3, entries.size)
        assertEquals(listOf("run-5", "run-4", "run-3"), entries.map { it.id })
    }

    @Test
    fun defaultRingBufferCap_is200Entries() {
        val dir = tempFolder.newFolder("cap_200_history")
        val store = SyncHistoryStore(dir)

        for (i in 1..205) {
            store.append(sampleEntry(id = "run-$i", outcome = SyncOutcomeStatus.UP_TO_DATE))
        }

        val entries = store.readEntries()
        assertEquals(SyncHistoryStore.DEFAULT_MAX_ENTRIES, entries.size)
        assertEquals("run-205", entries.first().id)
        assertEquals("run-6", entries.last().id)
    }

    @Test
    fun corruptJson_fallsBackSafelyAndClearDeletesFile() {
        val dir = tempFolder.newFolder("corrupt_history")
        val file = File(dir, SyncHistoryStore.HISTORY_FILENAME)
        file.writeText("{not valid json", StandardCharsets.UTF_8)

        val store = SyncHistoryStore(dir)
        assertTrue(store.readEntries().isEmpty())

        store.append(sampleEntry(id = "fresh-1", outcome = SyncOutcomeStatus.SYNCED))
        assertEquals(1, store.readEntries().size)

        store.clear()
        assertTrue(store.readEntries().isEmpty())
    }

    @Test
    fun instantTrigger_roundTripsCleanlyInJsonLedger() {
        val dir = tempFolder.newFolder("instant_trigger_history")
        val store = SyncHistoryStore(dir)
        store.append(
            sampleEntry(id = "instant-1", outcome = SyncOutcomeStatus.SYNCED, bytes = 2048L)
                .copy(trigger = SyncTrigger.INSTANT)
        )

        val reloaded = SyncHistoryStore(dir).readEntries()
        assertEquals(1, reloaded.size)
        assertEquals(SyncTrigger.INSTANT, reloaded.first().trigger)
    }

    private fun sampleEntry(
        id: String,
        outcome: SyncOutcomeStatus,
        bytes: Long = 0L,
        error: String? = null
    ) = SyncHistoryEntry(
        id = id,
        timestampMs = 1_766_750_400_000L,
        timestampIso = "2026-12-26T12:00:00Z",
        trigger = SyncTrigger.MANUAL,
        deviceId = "dev-phone",
        outcome = outcome,
        batchesSent = if (outcome == SyncOutcomeStatus.SYNCED) 1 else 0,
        bundleId = if (outcome == SyncOutcomeStatus.SYNCED) "delta_dev-phone_$id" else null,
        sha256 = if (outcome == SyncOutcomeStatus.SYNCED) "a".repeat(64) else null,
        bytesSent = bytes,
        durationMs = 250L,
        counts = if (outcome == SyncOutcomeStatus.SYNCED) DeltaCounts(sms = 2, mms = 1, media = 1, calls = 1, audio = 0) else DeltaCounts(),
        errorMessage = error
    )
}

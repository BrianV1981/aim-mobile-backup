package com.example.smsbackuprestore.data.extraction

import com.example.smsbackuprestore.data.model.SyncedAudioEntry
import com.example.smsbackuprestore.data.model.SyncedAudioManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TalkerAcrDiffPlannerTest {

    @Test
    fun cutoffDateAndManifest_preventHistoricalFloodAndDeduplicateSyncedFiles() {
        val nov08Ms = TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-11-08")!!
        val nov10Ms = TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-11-10")!!
        val nov11Ms = TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-11-11")!!
        val dec26Ms = TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-12-26")!!

        val discovered = listOf(
            // Old historical file from 2024 whose filesystem mtime got bumped on a phone transfer
            DiscoveredAudioFile(
                fileName = "phone_20240515-091200_15550001.amr",
                relativePath = "audio/TalkerACR/All/phone_20240515-091200_15550001.amr",
                sizeBytes = 50_000L,
                lastModifiedMs = dec26Ms,
                sourceRef = "/mock/old.amr"
            ),
            // Pre-cutoff file (2026-11-08 < 2026-11-09)
            DiscoveredAudioFile(
                fileName = "phone_20261108-140000_15550002.amr",
                relativePath = "audio/TalkerACR/All/phone_20261108-140000_15550002.amr",
                sizeBytes = 40_000L,
                lastModifiedMs = nov08Ms,
                sourceRef = "/mock/nov08.amr"
            ),
            // Already synced file (matching size + mtime)
            DiscoveredAudioFile(
                fileName = "phone_20261110-100000_15550003.amr",
                relativePath = "audio/TalkerACR/All/phone_20261110-100000_15550003.amr",
                sizeBytes = 60_000L,
                lastModifiedMs = nov10Ms,
                sourceRef = "/mock/nov10.amr"
            ),
            // New unsynced file after cutoff
            DiscoveredAudioFile(
                fileName = "phone_20261111-120000_15550004.amr",
                relativePath = "audio/TalkerACR/All/phone_20261111-120000_15550004.amr",
                sizeBytes = 75_000L,
                lastModifiedMs = nov11Ms,
                sourceRef = "/mock/nov11.amr"
            )
        )

        val manifest = SyncedAudioManifest(
            entries = mapOf(
                "audio/TalkerACR/All/phone_20261110-100000_15550003.amr" to SyncedAudioEntry(
                    relativePath = "audio/TalkerACR/All/phone_20261110-100000_15550003.amr",
                    sizeBytes = 60_000L,
                    lastModifiedMs = nov10Ms,
                    syncedAtIso = "2026-12-26T00:00:00Z",
                    bundleId = "delta_dev-phone_20261226T000000Z"
                )
            )
        )

        val plan = TalkerAcrDiffPlanner.planNextBatch(
            discoveredFiles = discovered,
            syncedManifest = manifest,
            baselineCutoffDate = "2026-11-09"
        )

        assertEquals(2, plan.skippedByCutoffCount)
        assertEquals(1, plan.skippedAlreadySyncedCount)
        assertEquals(1, plan.selected.size)
        assertEquals("phone_20261111-120000_15550004.amr", plan.selected.first().fileName)
        assertEquals(0, plan.remainingAfterBatchCount)
    }

    @Test
    fun batchChunking_respectsByteCapOldestFirstAndAvoidsSingleItemDeadlock() {
        val files = listOf(
            DiscoveredAudioFile("c.amr", "audio/TalkerACR/All/c.amr", 400_000L, 3000L, "/c"),
            DiscoveredAudioFile("a.amr", "audio/TalkerACR/All/a.amr", 400_000L, 1000L, "/a"),
            DiscoveredAudioFile("b.amr", "audio/TalkerACR/All/b.amr", 400_000L, 2000L, "/b")
        )

        val plan = TalkerAcrDiffPlanner.planNextBatch(
            discoveredFiles = files,
            syncedManifest = SyncedAudioManifest(),
            maxBatchBytes = 900_000L,
            maxBatchCount = 10
        )

        assertEquals(listOf("a.amr", "b.amr"), plan.selected.map { it.fileName })
        assertEquals(1, plan.remainingAfterBatchCount)
        assertEquals(800_000L, plan.batchBytes)

        // Single huge file > maxBatchBytes but < maxSingleItemBytes still ships alone without deadlock
        val singleLarge = listOf(
            DiscoveredAudioFile("big.amr", "audio/TalkerACR/All/big.amr", 60_000_000L, 1000L, "/big")
        )
        val largePlan = TalkerAcrDiffPlanner.planNextBatch(
            discoveredFiles = singleLarge,
            syncedManifest = SyncedAudioManifest(),
            maxBatchBytes = 50_000_000L,
            maxSingleItemBytes = 200_000_000L
        )
        assertEquals(1, largePlan.selected.size)
    }

    @Test
    fun parseBaselineCutoffMs_rejectsInvalidDates() {
        assertNotNull(TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-11-09"))
        assertNull(TalkerAcrDiffPlanner.parseBaselineCutoffMs("2026-13-45"))
        assertNull(TalkerAcrDiffPlanner.parseBaselineCutoffMs("not-a-date"))
        assertNull(TalkerAcrDiffPlanner.parseBaselineCutoffMs(""))
    }
}

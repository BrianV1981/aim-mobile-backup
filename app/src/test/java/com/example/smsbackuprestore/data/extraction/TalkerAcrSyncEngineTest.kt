package com.example.smsbackuprestore.data.extraction

import com.example.smsbackuprestore.data.archiver.AudioAttachmentStream
import com.example.smsbackuprestore.data.archiver.AudioPayloadItem
import com.example.smsbackuprestore.data.archiver.DeltaBundleBuilder
import com.example.smsbackuprestore.data.archiver.DeltaBundleResult
import com.example.smsbackuprestore.data.model.SyncWatermarks
import com.example.smsbackuprestore.data.restore.DeltaBundleReader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

class TalkerAcrSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveDefaultTalkerDirs_detectsAimRecorderAndModernAndLegacyTalkerPaths() {
        val storageRoot = tempFolder.newFolder("emulated_0")
        assertTrue(TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot).isEmpty())
        assertEquals(
            "Documents/AIMRecorder/All or TalkerACR/All (not found yet)",
            TalkerAcrSyncEngine.formatResolvedPathLabel(storageRoot, emptyList())
        )

        // Native A.I.M. Recorder path: Documents/AIMRecorder/All
        val aimRecorderDir = File(storageRoot, "Documents/AIMRecorder/All").apply { mkdirs() }
        assertEquals(listOf(aimRecorderDir), TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot))

        // Modern Android 14/15 Talker ACR path: Documents/TalkerACR/All
        val docsDir = File(storageRoot, "Documents/TalkerACR/All").apply { mkdirs() }
        assertEquals(listOf(aimRecorderDir, docsDir), TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot))

        // Legacy Talker ACR path: TalkerACR/All
        val legacyDir = File(storageRoot, "TalkerACR/All").apply { mkdirs() }
        val resolvedAll = TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        assertEquals(listOf(aimRecorderDir, docsDir, legacyDir), resolvedAll)
        assertEquals(
            "Documents/AIMRecorder/All + Documents/TalkerACR/All + TalkerACR/All",
            TalkerAcrSyncEngine.formatResolvedPathLabel(storageRoot, resolvedAll)
        )
    }

    @Test
    fun discoverAcrossNativeDirs_discoversAimRecorderAndTalkerSidecarsAndDeduplicates() {
        val storageRoot = tempFolder.newFolder("emulated_merge")
        val aimDir = File(storageRoot, "Documents/AIMRecorder/All").apply { mkdirs() }
        val aimProps = File(aimDir, ".props").apply { mkdirs() }
        val docsDir = File(storageRoot, "Documents/TalkerACR/All").apply { mkdirs() }
        val docsProps = File(docsDir, ".props").apply { mkdirs() }
        val legacyDir = File(storageRoot, "TalkerACR/All").apply { mkdirs() }

        // A.I.M. Recorder .m4a cellular recording + Schema v2 .props/<stem>.json sidecar
        val aimCall = File(aimDir, "phone_20261228-140500_17275550199.m4a").apply {
            writeBytes(ByteArray(2400) { 7 })
            setLastModified(1_766_930_000_000L)
        }
        val aimMemo = File(aimDir, "memo_20261228-141000_site_walk.m4a").apply {
            writeBytes(ByteArray(1800) { 9 })
            setLastModified(1_766_930_300_000L)
        }
        File(aimProps, "phone_20261228-140500_17275550199.json").writeText(
            """{"schema_version":"2.0","recorder":"aim-recorder","codec":"aac_m4a","bitrate_bps":48000}"""
        )
        File(aimProps, "memo_20261228-141000_site_walk.json").writeText(
            """{"schema_version":"2.0","recorder":"aim-recorder","source_type":"memo","codec":"aac_m4a"}"""
        )

        // Unique recording in Documents/TalkerACR/All with .props JSON sidecar
        val newCall = File(docsDir, "phone_20261226-155724_7274785441.amr").apply {
            writeBytes(ByteArray(1200) { 1 })
            setLastModified(1_766_780_000_000L)
        }
        File(docsProps, "phone_20261226-155724_7274785441.json").writeText("""{"dir":"out"}""")

        // Duplicate filename across both TalkerACR folders (Documents copy is newer)
        File(legacyDir, "phone_shared.amr").apply {
            writeBytes(ByteArray(500) { 2 })
            setLastModified(1_766_700_000_000L)
        }
        val docsShared = File(docsDir, "phone_shared.amr").apply {
            writeBytes(ByteArray(600) { 3 })
            setLastModified(1_766_750_000_000L)
        }

        // Legacy-only recording
        File(legacyDir, "phone_legacy_only.amr").apply {
            writeBytes(ByteArray(400) { 4 })
            setLastModified(1_766_600_000_000L)
        }

        val dirs = TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        val discovered = TalkerAcrSyncEngine.discoverAcrossNativeDirs(dirs)
        assertEquals(5, discovered.size)

        val aimCallItem = discovered.first { it.fileName == aimCall.name }
        assertEquals("audio/TalkerACR/All/${aimCall.name}", aimCallItem.relativePath)
        assertEquals(
            "audio/TalkerACR/All/.props/phone_20261228-140500_17275550199.json",
            aimCallItem.sidecarRelativePath
        )

        val aimMemoItem = discovered.first { it.fileName == aimMemo.name }
        assertEquals(
            "audio/TalkerACR/All/.props/memo_20261228-141000_site_walk.json",
            aimMemoItem.sidecarRelativePath
        )

        val newCallItem = discovered.first { it.fileName == newCall.name }
        assertEquals("audio/TalkerACR/All/.props/phone_20261226-155724_7274785441.json", newCallItem.sidecarRelativePath)

        val sharedItem = discovered.first { it.fileName == "phone_shared.amr" }
        assertEquals(docsShared.absolutePath, sharedItem.sourceRef)
        assertEquals(600L, sharedItem.sizeBytes)
    }

    @Test
    fun bundlePreservesAimRecorderSchemaV2SidecarByteForByte() = runTest {
        val storageRoot = tempFolder.newFolder("emulated_bundle")
        val stagingDir = tempFolder.newFolder("staging")
        val aimDir = File(storageRoot, "Documents/AIMRecorder/All").apply { mkdirs() }
        val aimProps = File(aimDir, ".props").apply { mkdirs() }

        val m4aFile = File(aimDir, "voip_whatsapp_20261228-160000_brian.m4a").apply {
            writeBytes("FAKE-AAC-M4A-DATA".toByteArray())
            setLastModified(1_766_937_600_000L)
        }
        val v2SidecarJson = """
            {
              "schema_version": "2.0",
              "recorder": "aim-recorder",
              "source_type": "voip",
              "direction": "incoming",
              "phone_number": "+17275550199",
              "contact_name": "Brian",
              "codec": "aac_m4a",
              "bitrate_bps": 48000,
              "sample_rate_hz": 32000,
              "dsp_agc_db": 14,
              "sha256": "${"a".repeat(64)}",
              "bookmarks": [{"offset_ms": 12500, "label": "Quote approved"}],
              "notes": "Follow up Monday",
              "phone": "+17275550199",
              "incoming": true,
              "timestamp": 1766937600000
            }
        """.trimIndent()
        File(aimProps, "voip_whatsapp_20261228-160000_brian.json").writeText(v2SidecarJson)

        val discovered = TalkerAcrSyncEngine.discoverAcrossNativeDirs(
            TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        )
        assertEquals(1, discovered.size)
        val item = discovered.single()

        val payload = AudioPayloadItem(
            relativePath = item.relativePath,
            sizeBytes = item.sizeBytes,
            lastModifiedMs = item.lastModifiedMs,
            openAudioStream = { FileInputStream(File(item.sourceRef)) },
            sidecarRelativePath = item.sidecarRelativePath,
            openSidecarStream = item.sidecarSourceRef?.let { ref -> { FileInputStream(File(ref)) } }
        )

        val result = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = stagingDir,
            currentWatermarks = SyncWatermarks(),
            audioItems = listOf(payload),
            nowEpochMs = 1_766_937_700_000L
        )
        assertTrue(result is DeltaBundleResult.Ready)
        val ready = result as DeltaBundleResult.Ready
        assertEquals(1, ready.manifest.counts.audio)
        assertEquals(listOf("audio/TalkerACR/All/${m4aFile.name}"), ready.manifest.audioFiles)

        ZipFile(ready.zipFile).use { zf ->
            val audioEntry = zf.getEntry("audio/TalkerACR/All/${m4aFile.name}")
            val sidecarEntry = zf.getEntry("audio/TalkerACR/All/.props/voip_whatsapp_20261228-160000_brian.json")
            assertTrue("Expected m4a audio entry in ZIP", audioEntry != null)
            assertTrue("Expected v2 sidecar JSON entry in ZIP", sidecarEntry != null)

            val zippedJson = zf.getInputStream(sidecarEntry).bufferedReader().use { it.readText() }
            assertEquals(v2SidecarJson, zippedJson)
        }
    }

    @Test
    fun schemaV21_discoversFlacAndBookmarkMediaAttachmentsAndRoundTripsThroughRestoreReader() = runTest {
        val storageRoot = tempFolder.newFolder("emulated_v21")
        val stagingDir = tempFolder.newFolder("staging_v21")
        val restoreOut = tempFolder.newFolder("restore_v21")
        val aimDir = File(storageRoot, "Documents/AIMRecorder/All").apply { mkdirs() }
        val aimProps = File(aimDir, ".props").apply { mkdirs() }
        val aimMedia = File(aimProps, "media").apply { mkdirs() }

        val stem = "memo_20261228-194500_roof_walk"
        val flacBytes = "fLaC-LOSSLESS-MONO-STREAM".toByteArray()
        val photo1Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 11, 22, 33)
        val photo2Bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 44, 55, 66)

        val flacFile = File(aimDir, "$stem.flac").apply {
            writeBytes(flacBytes)
            setLastModified(1_766_951_100_000L)
        }
        val sidecarJson = """
            {
              "schema_version": "2.1",
              "recorder": "aim-recorder",
              "codec": "flac",
              "location": {"lat": 27.9506, "lon": -82.4572, "accuracy_m": 12.5, "label": "Tampa, FL"},
              "bookmarks": [
                {"offset_ms": 4200, "label": "East ridge", "attachment": ".props/media/${stem}_4200.jpg"},
                {"offset_ms": 18500, "label": "Chimney flashing", "attachment": ".props/media/${stem}_18500.jpg"}
              ]
            }
        """.trimIndent()
        File(aimProps, "$stem.json").writeText(sidecarJson)
        File(aimMedia, "${stem}_4200.jpg").writeBytes(photo1Bytes)
        File(aimMedia, "${stem}_18500.jpg").writeBytes(photo2Bytes)
        // Unrelated bookmark photo belonging to another recording must NOT attach to this stem
        File(aimMedia, "other_recording_1000.jpg").writeBytes(byteArrayOf(1, 2, 3))

        val discovered = TalkerAcrSyncEngine.discoverAcrossNativeDirs(
            TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        )
        assertEquals(1, discovered.size)
        val item = discovered.single()
        assertEquals(flacFile.name, item.fileName)
        assertEquals(2, item.attachments.size)
        assertEquals(
            listOf(
                "audio/TalkerACR/All/.props/media/${stem}_18500.jpg",
                "audio/TalkerACR/All/.props/media/${stem}_4200.jpg"
            ),
            item.attachments.map { it.relativePath }
        )

        val payload = AudioPayloadItem(
            relativePath = item.relativePath,
            sizeBytes = item.sizeBytes,
            lastModifiedMs = item.lastModifiedMs,
            openAudioStream = { FileInputStream(File(item.sourceRef)) },
            sidecarRelativePath = item.sidecarRelativePath,
            openSidecarStream = item.sidecarSourceRef?.let { ref -> { FileInputStream(File(ref)) } },
            attachmentStreams = item.attachments.map { att ->
                AudioAttachmentStream(att.relativePath) { FileInputStream(File(att.sourceRef)) }
            }
        )

        val ready = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = stagingDir,
            currentWatermarks = SyncWatermarks(),
            audioItems = listOf(payload),
            nowEpochMs = 1_766_951_200_000L
        ) as DeltaBundleResult.Ready

        assertEquals(1, ready.manifest.counts.audio)

        val reader = DeltaBundleReader()
        val inspection = reader.inspectZipFile(ready.zipFile)
        assertEquals("Bookmark photos must not inflate audio count", 1, inspection.audioEntryCount)

        val allAudioPaths = reader.listAudioAndSidecarPaths(ready.zipFile)
        assertEquals(4, allAudioPaths.size)
        assertTrue("audio/TalkerACR/All/.props/media/${stem}_4200.jpg" in allAudioPaths)
        assertTrue("audio/TalkerACR/All/.props/media/${stem}_18500.jpg" in allAudioPaths)

        ZipFile(ready.zipFile).use { zf ->
            for (path in allAudioPaths) {
                val res = DeltaBundleReader.extractNonDestructiveToDirectory(
                    relativeZipPath = path,
                    openStream = { zf.getEntry(path)?.let { zf.getInputStream(it) } },
                    targetRootDir = restoreOut
                )
                assertTrue("Expected $path to extract", res.extracted)
            }
        }

        assertArrayEquals(flacBytes, File(restoreOut, "audio/TalkerACR/All/$stem.flac").readBytes())
        assertArrayEquals(photo1Bytes, File(restoreOut, "audio/TalkerACR/All/.props/media/${stem}_4200.jpg").readBytes())
        assertArrayEquals(photo2Bytes, File(restoreOut, "audio/TalkerACR/All/.props/media/${stem}_18500.jpg").readBytes())
        assertEquals(sidecarJson, File(restoreOut, "audio/TalkerACR/All/.props/$stem.json").readText())
    }
}

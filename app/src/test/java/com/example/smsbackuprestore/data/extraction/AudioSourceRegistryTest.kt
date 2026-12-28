package com.example.smsbackuprestore.data.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AudioSourceRegistryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun csvCodec_preservesUpgradeDefaultsAndExplicitEmptySelection() {
        assertEquals(AudioSourceRegistry.DEFAULT_ENABLED_IDS, AudioSourceRegistry.decodeEnabledIdsCsv(null))
        assertTrue(AudioSourceRegistry.decodeEnabledIdsCsv("").isEmpty())
        assertTrue(AudioSourceRegistry.decodeEnabledIdsCsv("   ").isEmpty())

        val encoded = AudioSourceRegistry.encodeEnabledIdsCsv(
            setOf(AudioSourceRegistry.ID_CUBE_ACR, AudioSourceRegistry.ID_AIM_RECORDER, "unknown_slug")
        )
        assertEquals("aim_recorder,cube_acr", encoded)
        assertEquals(
            setOf(AudioSourceRegistry.ID_AIM_RECORDER, AudioSourceRegistry.ID_CUBE_ACR),
            AudioSourceRegistry.decodeEnabledIdsCsv(encoded)
        )
    }

    @Test
    fun resolveDirsForEnabledSources_filtersStrictlyBySelectedRecorders() {
        val root = tempFolder.newFolder("storage")
        val aimDir = File(root, "Documents/AIMRecorder/All").apply { mkdirs() }
        val talkerDir = File(root, "Documents/TalkerACR/All").apply { mkdirs() }
        val cubeDir = File(root, "CubeCallRecorder/All").apply { mkdirs() }
        val samsungDir = File(root, "Recordings/Call").apply { mkdirs() }

        // Only A.I.M. Recorder enabled (clean migration off Talker ACR)
        assertEquals(
            listOf(aimDir),
            AudioSourceRegistry.resolveDirsForEnabledSources(root, setOf(AudioSourceRegistry.ID_AIM_RECORDER))
        )

        // Only Talker ACR enabled
        assertEquals(
            listOf(talkerDir),
            AudioSourceRegistry.resolveDirsForEnabledSources(root, setOf(AudioSourceRegistry.ID_TALKER_ACR))
        )

        // Cube ACR + Samsung Call Recorder enabled
        assertEquals(
            listOf(cubeDir, samsungDir),
            AudioSourceRegistry.resolveDirsForEnabledSources(
                root,
                setOf(AudioSourceRegistry.ID_CUBE_ACR, AudioSourceRegistry.ID_SAMSUNG_CALL)
            )
        )

        // None enabled
        assertTrue(AudioSourceRegistry.resolveDirsForEnabledSources(root, emptySet()).isEmpty())
    }

    @Test
    fun inspectAllSources_reportsLiveFileCountsAndDetectionStateAcrossRecorders() {
        val root = tempFolder.newFolder("inspect_root")
        val aimDir = File(root, "Documents/AIMRecorder/All").apply { mkdirs() }
        File(aimDir, "memo_20261228-120000_test.m4a").writeBytes(ByteArray(100))
        File(aimDir, "phone_20261228-120500_5551234.m4a").writeBytes(ByteArray(200))
        File(aimDir, "readme.txt").writeText("ignored non-audio")
        File(aimDir, ".props").apply { mkdirs() }

        val samsungDir = File(root, "Recordings/Call").apply { mkdirs() }
        File(samsungDir, "Call_20261228.m4a").writeBytes(ByteArray(150))

        val inspections = AudioSourceRegistry.inspectAllSources(
            root,
            enabledIds = setOf(AudioSourceRegistry.ID_AIM_RECORDER)
        )
        assertEquals(6, inspections.size)

        val aim = inspections.first { it.profile.id == AudioSourceRegistry.ID_AIM_RECORDER }
        assertTrue(aim.isDetected)
        assertTrue(aim.isEnabled)
        assertEquals(2, aim.audioFileCount)

        val samsung = inspections.first { it.profile.id == AudioSourceRegistry.ID_SAMSUNG_CALL }
        assertTrue(samsung.isDetected)
        assertFalse(samsung.isEnabled)
        assertEquals(1, samsung.audioFileCount)

        val cube = inspections.first { it.profile.id == AudioSourceRegistry.ID_CUBE_ACR }
        assertFalse(cube.isDetected)
        assertFalse(cube.isEnabled)
        assertEquals(0, cube.audioFileCount)
    }

    @Test
    fun formatDashboardTitle_reflectsActiveSelectionCleanly() {
        assertEquals(
            "AUDIO OFF",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = setOf(AudioSourceRegistry.ID_AIM_RECORDER),
                hasSafOverride = false,
                includeAudio = false
            )
        )
        assertEquals(
            "CUSTOM AUDIO",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = setOf(AudioSourceRegistry.ID_AIM_RECORDER),
                hasSafOverride = true,
                includeAudio = true
            )
        )
        assertEquals(
            "A.I.M. RECORDER",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = setOf(AudioSourceRegistry.ID_AIM_RECORDER),
                hasSafOverride = false,
                includeAudio = true
            )
        )
        assertEquals(
            "TALKER ACR",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = setOf(AudioSourceRegistry.ID_TALKER_ACR),
                hasSafOverride = false,
                includeAudio = true
            )
        )
        assertEquals(
            "2 RECORDERS",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = setOf(AudioSourceRegistry.ID_AIM_RECORDER, AudioSourceRegistry.ID_TALKER_ACR),
                hasSafOverride = false,
                includeAudio = true
            )
        )
        assertEquals(
            "NO RECORDER",
            AudioSourceRegistry.formatDashboardTitle(
                enabledIds = emptySet(),
                hasSafOverride = false,
                includeAudio = true
            )
        )
    }
}

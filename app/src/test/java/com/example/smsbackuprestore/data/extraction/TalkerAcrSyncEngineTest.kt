package com.example.smsbackuprestore.data.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TalkerAcrSyncEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveDefaultTalkerDirs_detectsModernDocumentsPathAndLegacyRootPath() {
        val storageRoot = tempFolder.newFolder("emulated_0")
        assertTrue(TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot).isEmpty())

        // Modern Android 14/15 Talker ACR path: Documents/TalkerACR/All
        val docsDir = File(storageRoot, "Documents/TalkerACR/All").apply { mkdirs() }
        val resolvedModern = TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        assertEquals(listOf(docsDir), resolvedModern)

        // Legacy Talker ACR path: TalkerACR/All
        val legacyDir = File(storageRoot, "TalkerACR/All").apply { mkdirs() }
        val resolvedBoth = TalkerAcrSyncEngine.resolveDefaultTalkerDirs(storageRoot)
        assertEquals(listOf(docsDir, legacyDir), resolvedBoth)
    }

    @Test
    fun discoverAcrossNativeDirs_discoversSidecarsAndDeduplicatesMigratedFiles() {
        val storageRoot = tempFolder.newFolder("emulated_merge")
        val docsDir = File(storageRoot, "Documents/TalkerACR/All").apply { mkdirs() }
        val docsProps = File(docsDir, ".props").apply { mkdirs() }
        val legacyDir = File(storageRoot, "TalkerACR/All").apply { mkdirs() }

        // Unique recording in Documents/TalkerACR/All with .props JSON sidecar
        val newCall = File(docsDir, "phone_20261226-155724_7274785441.amr").apply {
            writeBytes(ByteArray(1200) { 1 })
            setLastModified(1_766_780_000_000L)
        }
        File(docsProps, "phone_20261226-155724_7274785441.json").writeText("""{"dir":"out"}""")

        // Duplicate filename across both folders (Documents copy is newer)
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
        assertEquals(3, discovered.size)

        val newCallItem = discovered.first { it.fileName == newCall.name }
        assertEquals("audio/TalkerACR/All/.props/phone_20261226-155724_7274785441.json", newCallItem.sidecarRelativePath)

        val sharedItem = discovered.first { it.fileName == "phone_shared.amr" }
        assertEquals(docsShared.absolutePath, sharedItem.sourceRef)
        assertEquals(600L, sharedItem.sizeBytes)
    }
}

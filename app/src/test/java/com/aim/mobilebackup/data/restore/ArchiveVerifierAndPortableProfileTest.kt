package com.aim.mobilebackup.data.restore

import com.aim.mobilebackup.data.archiver.AudioPayloadItem
import com.aim.mobilebackup.data.archiver.DeltaBundleBuilder
import com.aim.mobilebackup.data.archiver.DeltaBundleResult
import com.aim.mobilebackup.data.auth.OAuthProvider
import com.aim.mobilebackup.data.auth.OAuthTokenRecord
import com.aim.mobilebackup.data.auth.OAuthTokenStore
import com.aim.mobilebackup.data.crypto.BundleEncryptor
import com.aim.mobilebackup.data.model.CallLogEntry
import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeltaCounts
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.DeltaWatermarksPayload
import com.aim.mobilebackup.data.model.MmsMessage
import com.aim.mobilebackup.data.model.MmsPart
import com.aim.mobilebackup.data.model.SmsMessage
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.model.SyncWatermarks
import com.aim.mobilebackup.data.model.SyncedAudioEntry
import com.aim.mobilebackup.data.state.PortableProfileCodec
import com.aim.mobilebackup.data.state.PortableProfileExportMode
import com.aim.mobilebackup.data.state.WatermarkStore
import com.aim.mobilebackup.data.sync.DeltaUploadResult
import com.aim.mobilebackup.data.sync.HealthCheckResult
import com.aim.mobilebackup.data.sync.RemoteBundleDescriptor
import com.aim.mobilebackup.data.sync.RemoteBundleDownloadResult
import com.aim.mobilebackup.data.sync.RemoteBundleListResult
import com.aim.mobilebackup.data.sync.SyncDestination
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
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
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveVerifierAndPortableProfileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryBundleDestination(
        private val filesByName: Map<String, File>
    ) : SyncDestination {
        override val id: String = "in_memory_dest"
        override val name: String = "In-Memory Test Archive"
        override val type: SyncDestinationType = SyncDestinationType.AIM_HTTP

        override fun testHealth(): HealthCheckResult =
            throw UnsupportedOperationException("Not used in verifier test")

        override fun uploadBundle(
            deviceId: String,
            bundleId: String,
            sha256Hex: String,
            zipFile: File
        ): DeltaUploadResult = throw UnsupportedOperationException("Not used in verifier test")

        override fun listRemoteBundles(sourceDeviceId: String): RemoteBundleListResult =
            throw UnsupportedOperationException("Not used in verifier test")

        override fun downloadRemoteBundle(
            sourceDeviceId: String,
            bundle: RemoteBundleDescriptor,
            destFile: File
        ): RemoteBundleDownloadResult {
            val src = filesByName[bundle.fileName]
                ?: return RemoteBundleDownloadResult.Failure(404, "Bundle not found: ${bundle.fileName}")
            destFile.parentFile?.mkdirs()
            src.copyTo(destFile, overwrite = true)
            val sha = DeltaBundleReader().computeSha256Hex(destFile)
            return RemoteBundleDownloadResult.Downloaded(
                file = destFile,
                bytesWritten = destFile.length(),
                sha256Hex = sha
            )
        }
    }

    @Test
    fun quickCatalogAudit_flagsTimelineGapsEncryptionPassphraseRequirementAndBadDigests() {
        val verifier = ArchiveVerificationCoordinator()
        val bundles = listOf(
            RemoteBundleDescriptor(
                bundleId = "delta_dev-phone_20261101T100000Z",
                fileName = "delta_dev-phone_20261101T100000Z.zip",
                sizeBytes = 50_000L,
                sha256 = "a".repeat(64)
            ),
            RemoteBundleDescriptor(
                bundleId = "delta_dev-phone_20261225T100000Z",
                fileName = "delta_dev-phone_20261225T100000Z.zip.aimenc",
                sizeBytes = 80_000L,
                sha256 = "b".repeat(64)
            )
        )

        val healthyAudit = verifier.auditCatalog(
            sourceDeviceId = "dev-phone",
            endpointLabel = "Primary",
            bundles = bundles,
            hasPassphraseConfigured = false
        )
        assertTrue(healthyAudit.isHealthy)
        assertEquals(2, healthyAudit.passedBundles)
        assertEquals(1, healthyAudit.encryptedBundles)
        assertEquals(1, healthyAudit.unencryptedBundles)
        assertTrue(healthyAudit.warnings.any { it.contains("Timeline gap") })
        assertTrue(healthyAudit.warnings.any { it.contains("Mixed encryption") })
        assertTrue(healthyAudit.warnings.any { it.contains("require passphrase") })

        val badShaCatalog = bundles + RemoteBundleDescriptor(
            bundleId = "delta_dev-phone_20261226T100000Z",
            fileName = "delta_dev-phone_20261226T100000Z.zip",
            sizeBytes = 1024L,
            sha256 = "not-valid-hex"
        )
        val failedAudit = verifier.auditCatalog("dev-phone", "Primary", badShaCatalog, true)
        assertFalse(failedAudit.isHealthy)
        assertEquals(1, failedAudit.failedBundles)
    }

    @Test
    fun deepScrubRemoteArchive_verifiesPlainAndEncryptedBundlesAndWipesAllTempFiles() = runTest {
        val buildDir1 = tempFolder.newFolder("bundle_build_1")
        val buildDir2 = tempFolder.newFolder("bundle_build_2")
        val tempWorkDir = tempFolder.newFolder("verify_work")
        val builder = DeltaBundleBuilder()

        // Bundle 1: Plain ZIP with SMS + MMS binary JPEG + Call
        val b1Res = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = buildDir1,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(
                SmsMessage(
                    address = "+15550101",
                    date = 1_767_000_001_000L,
                    type = 1,
                    body = "Hello sovereign verifier",
                    read = 1,
                    dateSent = 1_767_000_001_000L,
                    locked = 0
                )
            ),
            mmsFlow = flowOf(
                MmsMessage(
                    mmsId = "10",
                    address = "+15550102",
                    date = 1_767_000_002L,
                    msgBox = 1,
                    read = 1,
                    dateSent = 1_767_000_002L,
                    locked = 0,
                    parts = listOf(
                        MmsPart("0", "text/plain", name = null, text = "Photo attached", dataUri = null),
                        MmsPart("1", "image/jpeg", name = "pic.jpg", text = null, dataUri = "content://mms/part/1")
                    )
                )
            ),
            callFlow = flowOf(
                CallLogEntry(
                    number = "+15550103",
                    date = 1_767_000_003_000L,
                    duration = 95L,
                    type = 1,
                    presentation = 1
                )
            ),
            includeMmsMedia = true,
            openMmsPartStream = { ByteArrayInputStream("jpeg-binary-bytes-123".toByteArray()) },
            maxMmsMediaBytes = 10_000_000L,
            audioItems = emptyList()
        ) as DeltaBundleResult.Ready

        // Bundle 2: AIMENC1 encrypted ZIP with Audio recording under canonical audio/TalkerACR/All prefix
        val b2Plain = builder.buildBundle(
            deviceId = "dev-phone",
            outputDir = buildDir2,
            currentWatermarks = SyncWatermarks(),
            smsFlow = emptyFlow(),
            mmsFlow = emptyFlow(),
            callFlow = emptyFlow(),
            includeMmsMedia = true,
            openMmsPartStream = { null },
            maxMmsMediaBytes = 10_000_000L,
            audioItems = listOf(
                AudioPayloadItem(
                    relativePath = "audio/TalkerACR/All/call_verify_01.m4a",
                    sizeBytes = 18L,
                    lastModifiedMs = 1_767_000_005_000L,
                    openAudioStream = { ByteArrayInputStream("m4a-audio-bytes-01".toByteArray()) },
                    sidecarRelativePath = "audio/TalkerACR/All/.props/call_verify_01.json",
                    openSidecarStream = { ByteArrayInputStream("""{"schema":2}""".toByteArray()) }
                )
            )
        ) as DeltaBundleResult.Ready

        val pass = "verify-archive-strong-key"
        val b2EncFile = File(buildDir2, "${b2Plain.bundleId}_part2.zip.aimenc")
        val b2Enc = BundleEncryptor.encryptFile(
            inputFile = b2Plain.zipFile,
            outputFile = b2EncFile,
            passphrase = pass,
            iterations = 20_000
        )

        val descriptors = listOf(
            RemoteBundleDescriptor(
                bundleId = b1Res.bundleId,
                fileName = b1Res.zipFile.name,
                sizeBytes = b1Res.sizeBytes,
                sha256 = b1Res.sha256Hex
            ),
            RemoteBundleDescriptor(
                bundleId = b2Plain.bundleId,
                fileName = b2EncFile.name,
                sizeBytes = b2Enc.sizeBytes,
                sha256 = b2Enc.sha256Hex
            )
        )

        val destination = InMemoryBundleDestination(
            mapOf(
                b1Res.zipFile.name to b1Res.zipFile,
                b2EncFile.name to b2EncFile
            )
        )

        val verifier = ArchiveVerificationCoordinator()
        val report = verifier.deepScrubRemoteArchive(
            destination = destination,
            sourceDeviceId = "dev-phone",
            endpointLabel = "Primary",
            bundles = descriptors,
            passphrase = pass,
            tempWorkDir = tempWorkDir
        )

        assertTrue("Expected healthy archive report: ${report.formatReceiptText()}", report.isHealthy)
        assertEquals(2, report.passedBundles)
        assertEquals(0, report.failedBundles)
        assertEquals(1, report.totalRecoverableSms)
        assertEquals(1, report.totalRecoverableMms)
        assertEquals(1, report.totalRecoverableMedia)
        assertEquals(1, report.totalRecoverableCalls)
        assertEquals(1, report.totalRecoverableAudio)
        assertTrue(report.formatReceiptText().contains("VERIFIED HEALTHY (0 CORRUPT)"))
        assertTrue("Expected 0 leftover temp files in tempWorkDir", tempWorkDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun deepScrub_detectsTruncatedZipTamperedAimEncShaMismatchMalformedXmlMissingMediaAndCountMismatch() = runTest {
        val work = tempFolder.newFolder("corruption_cases")
        val tempWorkDir = tempFolder.newFolder("corruption_temp")
        val verifier = ArchiveVerificationCoordinator()

        // Build one valid baseline ZIP
        val validRes = DeltaBundleBuilder().buildBundle(
            deviceId = "dev-phone",
            outputDir = work,
            currentWatermarks = SyncWatermarks(),
            smsFlow = flowOf(
                SmsMessage(
                    address = "+15550000",
                    date = 1_767_000_000_000L,
                    type = 1,
                    body = "valid",
                    read = 1,
                    dateSent = 1_767_000_000_000L,
                    locked = 0
                )
            ),
            mmsFlow = emptyFlow(),
            callFlow = emptyFlow(),
            includeMmsMedia = true,
            openMmsPartStream = { null },
            maxMmsMediaBytes = 10_000_000L,
            audioItems = emptyList()
        ) as DeltaBundleResult.Ready

        // 1. Mismatched outer SHA-256
        val shaMismatch = verifier.scrubSingleBundleFile(
            sourceFile = validRes.zipFile,
            expectedOuterSha256Hex = "f".repeat(64),
            tempWorkDir = tempWorkDir
        )
        assertFalse(shaMismatch.passed)
        assertTrue(shaMismatch.failureReason!!.contains("Outer SHA-256 mismatch"))

        // 2. Tampered AIMENC1 ciphertext (GCM authentication tag failure)
        val encFile = File(work, "tampered.zip.aimenc")
        BundleEncryptor.encryptFile(validRes.zipFile, encFile, "correct-passphrase", iterations = 15_000)
        val encBytes = encFile.readBytes()
        encBytes[encBytes.lastIndex - 3] = (encBytes[encBytes.lastIndex - 3].toInt() xor 0x55).toByte()
        encFile.writeBytes(encBytes)
        val tamperedEncOutcome = verifier.scrubSingleBundleFile(
            sourceFile = encFile,
            passphrase = "correct-passphrase",
            tempWorkDir = tempWorkDir
        )
        assertFalse(tamperedEncOutcome.passed)

        // 3. Truncated / corrupt ZIP archive
        val truncatedZip = File(work, "truncated.zip").apply {
            writeBytes(validRes.zipFile.readBytes().copyOf(24))
        }
        val truncatedOutcome = verifier.scrubSingleBundleFile(
            sourceFile = truncatedZip,
            tempWorkDir = tempWorkDir
        )
        assertFalse(truncatedOutcome.passed)

        // 4. Malformed sms_delta.xml inside valid ZIP container
        val malformedXmlZip = File(work, "malformed_xml.zip")
        ZipOutputStream(FileOutputStream(malformedXmlZip)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(
                """{"schema_version":"1.0","device_id":"dev-phone","bundle_id":"b_bad_xml","created_at":"2026-12-30T00:00:00Z","query_window":{"overlap_buffer_ms":0,"sms_since_ts_ms":0,"mms_since_ts_sec":0,"call_since_ts_ms":0},"watermarks":{"sms_max_ts_ms":0,"mms_max_ts_sec":0,"call_max_ts_ms":0},"counts":{"sms":1,"mms":0,"media":0,"calls":0,"audio":0}}"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("sms/sms_delta.xml"))
            zos.write("<smses><sms address=\"123\" unclosed".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }
        val malformedXmlOutcome = verifier.scrubSingleBundleFile(
            sourceFile = malformedXmlZip,
            tempWorkDir = tempWorkDir
        )
        assertFalse(malformedXmlOutcome.passed)

        // 5. Missing referenced media/ binary blob inside ZIP
        val missingMediaZip = File(work, "missing_media.zip")
        ZipOutputStream(FileOutputStream(missingMediaZip)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(
                """{"schema_version":"1.0","device_id":"dev-phone","bundle_id":"b_missing_media","created_at":"2026-12-30T00:00:00Z","query_window":{"overlap_buffer_ms":0,"sms_since_ts_ms":0,"mms_since_ts_sec":0,"call_since_ts_ms":0},"watermarks":{"sms_max_ts_ms":0,"mms_max_ts_sec":0,"call_max_ts_ms":0},"counts":{"sms":0,"mms":1,"media":1,"calls":0,"audio":0}}"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("sms/sms_delta.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?><smses><mms address="+1555" date="1767000000000" msg_box="1"><parts><part seq="0" ct="image/jpeg" file="media/missing_photo.jpg"/></parts></mms></smses>"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
        }
        val missingMediaOutcome = verifier.scrubSingleBundleFile(
            sourceFile = missingMediaZip,
            tempWorkDir = tempWorkDir
        )
        assertFalse(missingMediaOutcome.passed)
        assertTrue(missingMediaOutcome.failureReason!!.contains("Missing 1 referenced MMS media"))

        // 6. Manifest count mismatch vs actual XML records
        val countMismatchZip = File(work, "count_mismatch.zip")
        ZipOutputStream(FileOutputStream(countMismatchZip)).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(
                """{"schema_version":"1.0","device_id":"dev-phone","bundle_id":"b_mismatch","created_at":"2026-12-30T00:00:00Z","query_window":{"overlap_buffer_ms":0,"sms_since_ts_ms":0,"mms_since_ts_sec":0,"call_since_ts_ms":0},"watermarks":{"sms_max_ts_ms":0,"mms_max_ts_sec":0,"call_max_ts_ms":0},"counts":{"sms":5,"mms":0,"media":0,"calls":0,"audio":0}}"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("sms/sms_delta.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?><smses><sms address="+1555" date="1767000000000" type="1" body="only-one"/></smses>"""
                    .toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
        }
        val mismatchOutcome = verifier.scrubSingleBundleFile(
            sourceFile = countMismatchZip,
            tempWorkDir = tempWorkDir
        )
        assertFalse(mismatchOutcome.passed)
        assertTrue(mismatchOutcome.failureReason!!.contains("Manifest count mismatch"))

        assertTrue("Expected 0 leftover temp files after error paths", tempWorkDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun portableProfileCodec_enforcesFleetDeviceIdStrippingAndSupportsSameDeviceMigrationRoundTrip() {
        val srcStateDir = tempFolder.newFolder("src_phone_state")
        val dstFleetDir = tempFolder.newFolder("dst_fleet_phone_state")
        val dstMigrationDir = tempFolder.newFolder("dst_migration_phone_state")
        val profileWorkDir = tempFolder.newFolder("profile_work")

        val srcWatermarks = WatermarkStore(srcStateDir)
        val srcOAuth = OAuthTokenStore(srcStateDir)
        srcWatermarks.commitAcknowledgedDelta(
            sentBundleId = "delta_prod-primary_20261230T010000Z",
            expectedSha256Hex = "c".repeat(64),
            receipt = DeltaAckReceipt(
                status = "accepted",
                bundleId = "delta_prod-primary_20261230T010000Z",
                deviceId = "prod-primary",
                sha256 = "c".repeat(64),
                bytesReceived = 4096L
            ),
            candidateWatermarks = DeltaWatermarksPayload(
                smsMaxTsMs = 1_767_000_111_000L,
                mmsMaxTsSec = 1_767_000_222L,
                callMaxTsMs = 1_767_000_333_000L
            ),
            shippedCounts = DeltaCounts(sms = 10, mms = 2, media = 3, calls = 4, audio = 2),
            shippedAudioEntries = listOf(
                SyncedAudioEntry("call_a.m4a", 12_000L, 1_767_000_000_000L, "2026-12-30T01:00:00Z", "delta_prod-primary_20261230T010000Z"),
                SyncedAudioEntry("call_b.m4a", 18_000L, 1_767_000_050_000L, "2026-12-30T01:00:00Z", "delta_prod-primary_20261230T010000Z")
            ),
            bundleBytes = 4096L,
            acknowledgedAtIso = "2026-12-30T01:00:00Z"
        )
        srcOAuth.saveToken(
            OAuthTokenRecord(
                provider = OAuthProvider.GOOGLE_DRIVE,
                accessToken = "ya29.secret-access",
                refreshToken = "1//secret-refresh",
                expiresAtMs = 1_900_000_000_000L
            )
        )

        val prodConfig = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = "http://192.168.4.20:8765",
            secondaryServerUrl = "https://sync.aim.example.com",
            authToken = "m2m-top-secret-prod",
            cfAccessClientId = "cf-id.access",
            cfAccessClientSecret = "cf-secret-xyz",
            s3AccessKeyId = "AKIA_TEST",
            s3SecretAccessKey = "s3-secret-key",
            tlsPinnedSpkiSha256 = "sha256/" + "A".repeat(43) + "=",
            encryptUploads = true,
            encryptionPassphrase = "bundle-encryption-passphrase",
            deviceId = "prod-primary",
            talkerSafTreeUri = "content://com.android.externalstorage.documents/tree/primary%3ATalkerACR",
            autoSyncEnabled = true,
            instantSyncEnabled = true,
            uiTheme = "cyber"
        )

        // 1. Default FLEET_TEMPLATE export MUST strip deviceId = "" and exclude watermarks/audio/OAuth tokens
        val fleetFile = File(profileWorkDir, "fleet.aimprofile")
        val fleetPayload = PortableProfileCodec.prepareExportPayload(
            config = prodConfig,
            mode = PortableProfileExportMode.FLEET_TEMPLATE,
            watermarkStore = srcWatermarks,
            oauthTokenStore = srcOAuth
        )
        assertEquals("", fleetPayload.config.deviceId)
        assertNull(fleetPayload.config.talkerSafTreeUri)
        assertNull(fleetPayload.watermarks)
        assertNull(fleetPayload.syncedAudioManifest)
        assertTrue(fleetPayload.oauthTokens.isEmpty())

        PortableProfileCodec.exportEncryptedProfile(
            payload = fleetPayload,
            outputFile = fleetFile,
            passphrase = "profile-export-secret",
            tempWorkDir = profileWorkDir,
            iterations = 15_000
        )

        // Wrong passphrase fails closed via AES-256-GCM tag verification
        var wrongPassFailed = false
        try {
            PortableProfileCodec.decryptAndReadProfile(fleetFile, "wrong-passphrase", profileWorkDir)
        } catch (_: Exception) {
            wrongPassFailed = true
        }
        assertTrue("Expected wrong passphrase to fail AES-256-GCM authentication", wrongPassFailed)

        val decodedFleet = PortableProfileCodec.decryptAndReadProfile(
            encryptedFile = fleetFile,
            passphrase = "profile-export-secret",
            tempWorkDir = profileWorkDir
        )
        var savedFleetCfg: DeltaSyncConfig? = null
        val dstFleetWm = WatermarkStore(dstFleetDir)
        val dstFleetOAuth = OAuthTokenStore(dstFleetDir)
        val appliedFleet = PortableProfileCodec.applyImportedProfile(
            payload = decodedFleet,
            applySameDeviceMigrationState = true,
            saveConfig = { savedFleetCfg = it },
            watermarkStore = dstFleetWm,
            oauthTokenStore = dstFleetOAuth
        )

        assertEquals("m2m-top-secret-prod", appliedFleet.authToken)
        assertEquals("cf-secret-xyz", appliedFleet.cfAccessClientSecret)
        assertEquals("bundle-encryption-passphrase", appliedFleet.encryptionPassphrase)
        assertEquals("cyber", appliedFleet.uiTheme)
        assertEquals("Fleet Template MUST never clone prod-primary deviceId", "", appliedFleet.deviceId)
        assertFalse("Imported Fleet Template must block sync until operator sets new Device ID", appliedFleet.isReadyForSync)
        assertEquals(savedFleetCfg, appliedFleet)
        assertEquals(0L, dstFleetWm.readWatermarks().lastSmsTsMs)
        assertTrue(dstFleetWm.readSyncedAudioManifest().entries.isEmpty())
        assertNull(dstFleetOAuth.getToken(OAuthProvider.GOOGLE_DRIVE))

        // 2. Opt-in SAME_DEVICE_MIGRATION export preserves deviceId, watermarks, synced audio manifest & OAuth tokens
        val migrationFile = File(profileWorkDir, "migration.aimprofile")
        val migrationPayload = PortableProfileCodec.prepareExportPayload(
            config = prodConfig,
            mode = PortableProfileExportMode.SAME_DEVICE_MIGRATION,
            watermarkStore = srcWatermarks,
            oauthTokenStore = srcOAuth
        )
        val exportMeta = PortableProfileCodec.exportEncryptedProfile(
            payload = migrationPayload,
            outputFile = migrationFile,
            passphrase = "migration-cutover-secret",
            tempWorkDir = profileWorkDir,
            iterations = 15_000
        )
        assertEquals(2, exportMeta.syncedAudioEntryCount)

        val decodedMigration = PortableProfileCodec.decryptAndReadProfile(
            encryptedFile = migrationFile,
            passphrase = "migration-cutover-secret",
            tempWorkDir = profileWorkDir
        )
        val dstMigrationWm = WatermarkStore(dstMigrationDir)
        val dstMigrationOAuth = OAuthTokenStore(dstMigrationDir)
        val appliedMigration = PortableProfileCodec.applyImportedProfile(
            payload = decodedMigration,
            applySameDeviceMigrationState = true,
            saveConfig = {},
            watermarkStore = dstMigrationWm,
            oauthTokenStore = dstMigrationOAuth
        )

        assertEquals("prod-primary", appliedMigration.deviceId)
        assertEquals(1_767_000_111_000L, dstMigrationWm.readWatermarks().lastSmsTsMs)
        assertEquals(2, dstMigrationWm.readSyncedAudioManifest().entries.size)
        assertNotNull(dstMigrationOAuth.getToken(OAuthProvider.GOOGLE_DRIVE))
        assertEquals("1//secret-refresh", dstMigrationOAuth.getToken(OAuthProvider.GOOGLE_DRIVE)?.refreshToken)

        // Verify zero plaintext temp JSON files left behind in profileWorkDir
        val leftoverJson = profileWorkDir.listFiles()?.filter { it.name.endsWith(".json") }.orEmpty()
        assertTrue("Expected 0 leftover plaintext JSON temp files: $leftoverJson", leftoverJson.isEmpty())
    }
}

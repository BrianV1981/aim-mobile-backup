package com.aim.mobilebackup.worker

import com.aim.mobilebackup.BiometricLockPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleaseSupplyChainAndSignatureIpcTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        val found = candidates.firstOrNull { it.exists() }
        assertNotNull("Expected repository file '$relativePath' to exist", found)
        return found!!
    }

    @Test
    fun proguardRules_preservesReadableStackTracesKotlinxSerializationOkHttpAndWorkers() {
        val proguardFile = listOf(
            File("proguard-rules.pro"),
            File("app/proguard-rules.pro")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected app/proguard-rules.pro to exist", proguardFile)

        val rules = proguardFile!!.readText(Charsets.UTF_8)
        assertTrue("R8 rules MUST enforce -dontobfuscate for open-source stack trace readability", rules.contains("-dontobfuscate"))
        assertTrue(rules.contains("SourceFile,LineNumberTable"))
        assertTrue(rules.contains("com.aim.mobilebackup.**\$\$serializer"))
        assertTrue(rules.contains("kotlinx.serialization.KSerializer serializer(...)"))
        assertTrue(rules.contains("-dontwarn okhttp3.**"))
        assertTrue(rules.contains("com.aim.mobilebackup.worker.LegacyCompatWorkerFactory"))
        assertTrue(rules.contains("com.aim.mobilebackup.worker.BackupWorker"))
    }

    @Test
    fun obtainiumConfig_targetsCanonicalRepoAndFiltersStrictlySignedReleaseApks() {
        val obtainiumFile = resolveRepoFile("distribution/obtainium-aim-mobile-backup.json")
        val root = Json.parseToJsonElement(obtainiumFile.readText(Charsets.UTF_8)).jsonObject

        assertEquals("com.aim.mobilebackup", root["id"]?.jsonPrimitive?.content)
        assertEquals("https://github.com/BrianV1981/aim-mobile-backup", root["url"]?.jsonPrimitive?.content)
        assertEquals("A.I.M. Mobile Backup", root["name"]?.jsonPrimitive?.content)

        val additionalRaw = root["additionalSettings"]?.jsonPrimitive?.content
        assertNotNull(additionalRaw)
        val additional = Json.parseToJsonElement(additionalRaw!!).jsonObject
        val regexStr = additional["apkFilterRegEx"]?.jsonPrimitive?.content.orEmpty()
        assertTrue("Expected non-blank apkFilterRegEx", regexStr.isNotBlank())

        val apkRegex = Regex(regexStr)
        assertTrue(apkRegex.matches("aim-mobile-backup-v0.8.1-release.apk"))
        assertTrue(apkRegex.matches("aim-mobile-backup-v1.0.0-release.apk"))
        assertFalse("Obtainium filter MUST reject debug APKs", apkRegex.matches("aim-mobile-backup-v0.8.1-debug.apk"))
        assertFalse("Obtainium filter MUST reject unsigned APKs", apkRegex.matches("aim-mobile-backup-v0.8.1-release-unsigned.apk"))
        assertFalse("Obtainium filter MUST reject checksum files", apkRegex.matches("SHA256SUMS.txt"))
        assertFalse("Obtainium filter MUST reject sibling packages", apkRegex.matches("aim-recorder-v1.1.1-release.apk"))
    }

    @Test
    fun canonicalSigningCertFingerprint_isConsistentAcrossCodeReadmeUserGuideAndReleaseWorkflow() {
        val expectedColon = AimRecorderHandshakePolicy.AIM_MOBILE_BACKUP_CERT_FINGERPRINT_COLON
        val expectedHex = AimRecorderHandshakePolicy.AIM_MOBILE_BACKUP_CERT_SHA256
        assertEquals(expectedHex, AimRecorderHandshakePolicy.normalizeCertSha256Hex(expectedColon))
        assertEquals(64, expectedHex.length)

        val readme = resolveRepoFile("README.md").readText(Charsets.UTF_8)
        val userGuide = resolveRepoFile("docs/USER_GUIDE.md").readText(Charsets.UTF_8)
        val releaseWorkflow = resolveRepoFile(".github/workflows/release.yml").readText(Charsets.UTF_8)

        assertTrue("README.md must publish canonical signing cert SHA-256 fingerprint", readme.contains(expectedColon))
        assertTrue("docs/USER_GUIDE.md must publish canonical signing cert SHA-256 fingerprint", userGuide.contains(expectedColon))
        assertTrue("release.yml must enforce apksigner cert SHA-256 verification", releaseWorkflow.contains(expectedHex))
        assertTrue("release.yml must publish canonical signing cert SHA-256 in release notes", releaseWorkflow.contains(expectedColon))
        assertFalse("README.md must not misstate AIMENC1 41B AAD header as 39B", readme.contains("39B AAD") || readme.contains("39-byte AAD"))
    }

    @Test
    fun releaseWorkflow_embedsQuickInstallVerificationObtainiumAndOptionalRcsAdbGuardrails() {
        val releaseWorkflow = resolveRepoFile(".github/workflows/release.yml").readText(Charsets.UTF_8)

        assertTrue("release.yml must include Quick Install heading", releaseWorkflow.contains("### Quick Install"))
        assertTrue("release.yml must include sha256sum verification snippet", releaseWorkflow.contains("sha256sum -c SHA256SUMS.txt"))
        assertTrue(
            "release.yml must include apksigner verification command parameterized by tag",
            releaseWorkflow.contains("apksigner verify --print-certs aim-mobile-backup-__TAG__-release.apk")
        )
        assertTrue(
            "release.yml must include adb install -r command parameterized by tag",
            releaseWorkflow.contains("adb install -r aim-mobile-backup-__TAG__-release.apk")
        )
        assertTrue(
            "release.yml Quick Install must link distribution/obtainium-aim-mobile-backup.json",
            releaseWorkflow.contains("https://github.com/BrianV1981/aim-mobile-backup/blob/main/distribution/obtainium-aim-mobile-backup.json")
        )
        assertTrue(
            "release.yml Quick Install must document optional READ_RESTRICTED_MESSAGES RCS ADB unlock",
            releaseWorkflow.contains("adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow")
        )
        assertTrue(
            "release.yml Quick Install must document optional MANAGE_EXTERNAL_STORAGE ADB guardrail",
            releaseWorkflow.contains("adb shell appops set com.aim.mobilebackup MANAGE_EXTERNAL_STORAGE allow")
        )
        assertTrue(
            "release.yml Quick Install must document optional Doze deviceidle whitelist ADB guardrail",
            releaseWorkflow.contains("adb shell dumpsys deviceidle whitelist +com.aim.mobilebackup")
        )
        assertTrue(
            "release.yml must pass rendered markdown via --notes-file",
            releaseWorkflow.contains("--notes-file \"\$NOTES_FILE\"")
        )
    }

    @Test
    fun biometricLockPolicy_relocksOnBackgroundStopSkipsRotationAndHandlesRuntimeToggle() {
        // ON_STOP backgrounding re-locks when biometricEnabled is true
        assertTrue(
            BiometricLockPolicy.shouldRelockOnStop(
                biometricEnabled = true,
                isChangingConfigurations = false,
                isPromptInFlight = false
            )
        )
        // Configuration rotation or active system BiometricPrompt sheet does NOT re-lock mid-flow
        assertFalse(
            BiometricLockPolicy.shouldRelockOnStop(
                biometricEnabled = true,
                isChangingConfigurations = true,
                isPromptInFlight = false
            )
        )
        assertFalse(
            BiometricLockPolicy.shouldRelockOnStop(
                biometricEnabled = true,
                isChangingConfigurations = false,
                isPromptInFlight = true
            )
        )
        assertFalse(
            BiometricLockPolicy.shouldRelockOnStop(
                biometricEnabled = false,
                isChangingConfigurations = false,
                isPromptInFlight = false
            )
        )

        // Enabling Biometric App-Lock from inside Settings keeps active foreground session unlocked,
        // then arms lock for the very next ON_STOP background event.
        assertTrue(
            BiometricLockPolicy.resolveUnlockedAfterConfigChange(
                previousBiometricEnabled = false,
                newBiometricEnabled = true,
                currentlyUnlocked = true
            )
        )
        // Disabling Biometric App-Lock immediately clears lock gate
        assertTrue(
            BiometricLockPolicy.resolveUnlockedAfterConfigChange(
                previousBiometricEnabled = true,
                newBiometricEnabled = false,
                currentlyUnlocked = false
            )
        )
        // Unrelated Settings edit while already locked stays locked
        assertFalse(
            BiometricLockPolicy.resolveUnlockedAfterConfigChange(
                previousBiometricEnabled = true,
                newBiometricEnabled = true,
                currentlyUnlocked = false
            )
        )
    }

    @Test
    fun publicRepoHygiene_containsZeroWorkstationUserPathsOrDeviceSerials() {
        val docsToScan = listOf(
            "README.md",
            "HANDOFF.md",
            "docs/USER_GUIDE.md",
            "memory-wiki/index.md",
            "memory-wiki/log.md",
            "memory-wiki/pages/sovereign_roadmap_and_ui_v2.md"
        )
        val forbiddenUserPrefixWin = "C:\\Users\\"
        val forbiddenUserPrefixWsl = "/mnt/c/Users/"
        val forbiddenSerialPrefix = "RFCW2"

        for (rel in docsToScan) {
            val content = resolveRepoFile(rel).readText(Charsets.UTF_8)
            assertFalse("$rel leaked Windows workstation user path", content.contains(forbiddenUserPrefixWin, ignoreCase = true))
            assertFalse("$rel leaked WSL workstation user path", content.contains(forbiddenUserPrefixWsl, ignoreCase = true))
            assertFalse("$rel leaked hardware ADB serial", content.contains(forbiddenSerialPrefix, ignoreCase = true))
        }
    }

    @Test
    fun recorderHandshakeCertPinning_enforcesTrustedX509CertificateAcrossApi24To36() {
        val officialRecorderCert = setOf(AimRecorderHandshakePolicy.AIM_RECORDER_CERT_FINGERPRINT_COLON)
        val spoofedAttackerCert = setOf("deadbeef".repeat(8))

        assertTrue(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.aim.recorder",
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = officialRecorderCert,
                signaturesMatchHost = false
            )
        )
        assertTrue(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = null,
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = officialRecorderCert,
                signaturesMatchHost = false
            )
        )
        assertFalse(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.aim.recorder",
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = spoofedAttackerCert,
                signaturesMatchHost = false
            )
        )
        assertFalse(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = null,
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = spoofedAttackerCert,
                signaturesMatchHost = false
            )
        )
        assertFalse(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.evil.stalkerware",
                isHostDebugBuild = true,
                recorderInstalled = true,
                recorderCertSha256Digests = officialRecorderCert,
                signaturesMatchHost = true
            )
        )
        assertTrue(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.android.shell",
                isHostDebugBuild = false,
                recorderInstalled = false,
                recorderCertSha256Digests = emptySet(),
                signaturesMatchHost = false
            )
        )
        assertTrue(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.aim.recorder",
                isHostDebugBuild = true,
                recorderInstalled = true,
                recorderCertSha256Digests = spoofedAttackerCert,
                signaturesMatchHost = false
            )
        )
    }
}

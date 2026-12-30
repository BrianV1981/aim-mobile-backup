package com.aim.mobilebackup.worker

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
    fun obtainiumConfig_targetsCanonicalRepoAndFiltersOnlySignedReleaseApks() {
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
        assertTrue(apkRegex.matches("aim-mobile-backup-v0.8.0-release.apk"))
        assertTrue(apkRegex.matches("aim-mobile-backup-v1.0.0-release.apk"))
        assertFalse("Obtainium filter MUST reject unsigned APKs", apkRegex.matches("aim-mobile-backup-v0.8.0-release-unsigned.apk"))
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
    }

    @Test
    fun recorderHandshakeCertPinning_enforcesTrustedX509CertificateAcrossApi24To36() {
        val officialRecorderCert = setOf(AimRecorderHandshakePolicy.AIM_RECORDER_CERT_FINGERPRINT_COLON)
        val spoofedAttackerCert = setOf("deadbeef".repeat(8))

        // 1. Official release-signed A.I.M. Recorder accepted on production release build (both API 34+ & pre-API-34)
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
                senderPackage = null, // pre-API-34 Android 7-13
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = officialRecorderCert,
                signaturesMatchHost = false
            )
        )

        // 2. Spoofed com.aim.recorder APK with untrusted third-party certificate REJECTED on release build (API 24-36!)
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
                senderPackage = null, // pre-API-34 protection against spoofed package install!
                isHostDebugBuild = false,
                recorderInstalled = true,
                recorderCertSha256Digests = spoofedAttackerCert,
                signaturesMatchHost = false
            )
        )

        // 3. Explicit unauthorized package from Android 14+ AMS ALWAYS rejected even on debug builds
        assertFalse(
            AimRecorderHandshakePolicy.isAuthorizedSenderIdentity(
                senderPackage = "com.evil.stalkerware",
                isHostDebugBuild = true,
                recorderInstalled = true,
                recorderCertSha256Digests = officialRecorderCert,
                signaturesMatchHost = true
            )
        )

        // 4. ADB shell (com.android.shell) and local debug workstation builds remain functional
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

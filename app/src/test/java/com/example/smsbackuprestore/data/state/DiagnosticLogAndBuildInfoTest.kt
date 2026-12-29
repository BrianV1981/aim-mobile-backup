package com.example.smsbackuprestore.data.state

import com.example.smsbackuprestore.AimBuildInfo
import com.example.smsbackuprestore.data.extraction.AudioSourceRegistry
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.SyncDestinationType
import com.example.smsbackuprestore.data.model.SyncWatermarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiagnosticLogAndBuildInfoTest {

    @Test
    fun aimBuildInfo_matchesAppBuildGradleVersionNameAndCode() {
        val candidates = listOf(
            File("build.gradle.kts"),
            File("app/build.gradle.kts")
        )
        val gradleFile = candidates.firstOrNull { it.exists() }
        assertNotNull("Expected to locate app/build.gradle.kts from test working directory", gradleFile)

        val content = gradleFile!!.readText(Charsets.UTF_8)
        val nameMatch = Regex("""versionName\s*=\s*"([^"]+)"""").find(content)
        val codeMatch = Regex("""versionCode\s*=\s*(\d+)""").find(content)

        assertNotNull("Expected versionName in build.gradle.kts", nameMatch)
        assertNotNull("Expected versionCode in build.gradle.kts", codeMatch)
        assertEquals(AimBuildInfo.VERSION_NAME, nameMatch!!.groupValues[1])
        assertEquals(AimBuildInfo.VERSION_CODE, codeMatch!!.groupValues[1].toInt())
    }

    @Test
    fun buildReport_emitsCurrentVersionActiveAudioHubAndRedactsAllSecrets() {
        val bearerSecret = "SUPER_SECRET_BEARER_TOKEN_9911"
        val cfSecret = "SUPER_SECRET_CF_ACCESS_8822"
        val webDavPass = "SUPER_SECRET_WEBDAV_PASS_7733"
        val s3Secret = "SUPER_SECRET_S3_KEY_6644"
        val encPass = "SUPER_SECRET_AIMENC_PASSPHRASE_5555"

        val config = DeltaSyncConfig(
            destinationType = SyncDestinationType.AIM_HTTP,
            serverUrl = "http://192.168.4.20:8765",
            secondaryServerUrl = "https://backup.example.com",
            authToken = bearerSecret,
            cfAccessClientId = "cf-client-id-public",
            cfAccessClientSecret = cfSecret,
            webDavUrl = "https://nas.example.com/dav",
            webDavUsername = "brian",
            webDavPassword = webDavPass,
            s3EndpointUrl = "https://s3.example.com",
            s3Bucket = "aim-backups",
            s3AccessKeyId = "AKIA_PUBLIC_ID",
            s3SecretAccessKey = s3Secret,
            encryptUploads = true,
            encryptionPassphrase = encPass,
            deviceId = "dev-phone",
            includeTalkerAudio = true,
            enabledAudioSources = setOf(
                AudioSourceRegistry.ID_AIM_RECORDER,
                AudioSourceRegistry.ID_TALKER_ACR
            )
        )

        val report = DiagnosticLog.buildReport(
            config = config,
            watermarks = SyncWatermarks(lastSmsTsMs = 1000L, lastMmsTsSec = 20L, lastCallTsMs = 3000L),
            storageSummary = "ALL_FILES (2 recorders)"
        )

        assertTrue(report.contains("App Version: ${AimBuildInfo.VERSION_NAME}"))
        assertFalse("DiagnosticLog must never emit stale hardcoded 0.5.3", report.contains("App Version: 0.5.3"))
        assertTrue(report.contains("A.I.M. Recorder + Talker ACR"))

        // Strict secret redaction assertions across all 5 credential fields
        assertFalse(report.contains(bearerSecret))
        assertFalse(report.contains(cfSecret))
        assertFalse(report.contains(webDavPass))
        assertFalse(report.contains(s3Secret))
        assertFalse(report.contains(encPass))
    }
}

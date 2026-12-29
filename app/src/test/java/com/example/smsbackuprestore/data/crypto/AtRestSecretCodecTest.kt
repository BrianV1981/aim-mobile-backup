package com.example.smsbackuprestore.data.crypto

import com.example.smsbackuprestore.data.auth.OAuthProvider
import com.example.smsbackuprestore.data.auth.OAuthTokenRecord
import com.example.smsbackuprestore.data.auth.OAuthTokenStore
import com.example.smsbackuprestore.data.auth.PendingPkceSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class AtRestSecretCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encodeAndDecode_roundTripsSecretsWithRandomizedGcmIvAndIdempotentEnvelope() {
        val codec = AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())
        val secret = "aim-bearer-secret-token-!@#\$%^&*()_+-=2026"

        val enc1 = codec.encode(secret)
        val enc2 = codec.encode(secret)

        assertTrue(AtRestSecretCodec.isEncryptedEnvelope(enc1))
        assertTrue(AtRestSecretCodec.isEncryptedEnvelope(enc2))
        // Randomized GCM IV guarantees distinct ciphertexts for identical plaintexts
        assertNotEquals(enc1, enc2)
        // Idempotent guard prevents double-wrapping an already encrypted envelope
        assertEquals(enc1, codec.encode(enc1))
        assertEquals("", codec.encode(""))

        val dec1 = codec.decode(enc1)
        assertFalse(dec1.wasLegacyPlaintext)
        assertEquals(secret, dec1.plaintext)
    }

    @Test
    fun decode_flagsLegacyPlaintextForSeamlessInPlaceMigrationAndRejectsTamperedCiphertext() {
        val codec = AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())

        val legacy = codec.decode("legacy-unencrypted-token")
        assertTrue(legacy.wasLegacyPlaintext)
        assertEquals("legacy-unencrypted-token", legacy.plaintext)

        val empty = codec.decode("")
        assertFalse(empty.wasLegacyPlaintext)
        assertEquals("", empty.plaintext)

        val valid = codec.encode("super-secret-passphrase")
        val lastChar = valid.last()
        val flippedLastChar = if (lastChar == '0') '1' else '0'
        val tampered = valid.dropLast(1) + flippedLastChar

        var threwOnTamper = false
        try {
            codec.decode(tampered)
        } catch (_: Exception) {
            threwOnTamper = true
        }
        assertTrue("Expected GCM authentication tag verification failure on tampered envelope", threwOnTamper)
    }

    @Test
    fun oauthTokenStore_encryptsTokensAtRestAndAutoMigratesLegacyPlaintextVault() {
        val vaultDir = tempFolder.newFolder("encrypted_oauth_vault")
        val codec = AtRestSecretCodec(JvmAesGcmSecretCipher.generateEphemeral())

        // 1. Seed a legacy plaintext oauth_tokens.json (simulating v0.7.1 handset upgrade)
        val legacyPlainStore = OAuthTokenStore(vaultDir, secretCodec = null)
        legacyPlainStore.saveToken(
            OAuthTokenRecord(
                provider = OAuthProvider.GOOGLE_DRIVE,
                accessToken = "ya29.legacy-plain-access",
                refreshToken = "1//legacy-plain-refresh",
                expiresAtMs = 1_900_000_000_000L
            )
        )
        val tokensFile = File(vaultDir, OAuthTokenStore.TOKENS_FILENAME)
        assertFalse(tokensFile.readText(StandardCharsets.UTF_8).startsWith(AtRestSecretCodec.PREFIX))

        // 2. First read via encrypted store transparently migrates disk file to aimks1: ciphertext
        val encryptedStore = OAuthTokenStore(vaultDir, secretCodec = codec)
        val migratedRecord = encryptedStore.getToken(OAuthProvider.GOOGLE_DRIVE)
        assertNotNull(migratedRecord)
        assertEquals("ya29.legacy-plain-access", migratedRecord?.accessToken)
        assertEquals("1//legacy-plain-refresh", migratedRecord?.refreshToken)

        val onDiskAfterRead = tokensFile.readText(StandardCharsets.UTF_8)
        assertTrue(onDiskAfterRead.startsWith(AtRestSecretCodec.PREFIX))
        assertFalse(onDiskAfterRead.contains("ya29.legacy-plain-access"))
        assertFalse(onDiskAfterRead.contains("1//legacy-plain-refresh"))

        // 3. Pending PKCE verifier is also encrypted on disk
        encryptedStore.savePendingSession(
            PendingPkceSession(
                provider = OAuthProvider.ONEDRIVE,
                clientId = "onedrive-client-id",
                state = "state-xyz",
                codeVerifier = "pkce-secret-verifier-0123456789",
                redirectUri = "com.aim.mobilebackup://oauth2redirect",
                createdAtMs = 1_766_800_000_000L
            )
        )
        val pendingFile = File(vaultDir, OAuthTokenStore.PENDING_PKCE_FILENAME)
        val rawPending = pendingFile.readText(StandardCharsets.UTF_8)
        assertTrue(rawPending.startsWith(AtRestSecretCodec.PREFIX))
        assertFalse(rawPending.contains("pkce-secret-verifier-0123456789"))
        assertEquals("pkce-secret-verifier-0123456789", encryptedStore.readPendingSession()?.codeVerifier)
    }
}

package com.example.smsbackuprestore.data.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BundleEncryptorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun encryptAndDecrypt_roundTripsByteIdenticalPayloadWithRandomSalts() {
        val plainFile = tempFolder.newFile("delta_sample.zip")
        val originalBytes = ByteArray(180_000) { idx -> ((idx * 31 + 7) % 256).toByte() }
        plainFile.writeBytes(originalBytes)

        val enc1 = File(tempFolder.root, "delta_1.zip.aimenc")
        val enc2 = File(tempFolder.root, "delta_2.zip.aimenc")
        val decFile = File(tempFolder.root, "delta_decrypted.zip")

        val res1 = BundleEncryptor.encryptFile(plainFile, enc1, "sovereign-passphrase-2026", iterations = 20_000)
        val res2 = BundleEncryptor.encryptFile(plainFile, enc2, "sovereign-passphrase-2026", iterations = 20_000)

        assertEquals(64, res1.sha256Hex.length)
        assertTrue(res1.sizeBytes > originalBytes.size.toLong())
        assertFalse("Unique salt + IV must produce distinct ciphertexts", enc1.readBytes().contentEquals(enc2.readBytes()))

        BundleEncryptor.decryptFile(enc1, decFile, "sovereign-passphrase-2026")
        assertArrayEquals(originalBytes, decFile.readBytes())
    }

    @Test
    fun decrypt_wrongPassphraseOrTamperedCiphertext_failsAuthentication() {
        val plainFile = tempFolder.newFile("secret.zip")
        plainFile.writeBytes("sensitive-sms-and-rcs-backup-payload".toByteArray())

        val encFile = File(tempFolder.root, "secret.zip.aimenc")
        BundleEncryptor.encryptFile(plainFile, encFile, "correct-horse-battery", iterations = 20_000)

        val wrongOut = File(tempFolder.root, "wrong.zip")
        try {
            BundleEncryptor.decryptFile(encFile, wrongOut, "wrong-passphrase")
            fail("Expected AEAD authentication failure for wrong passphrase")
        } catch (_: Exception) {
            assertFalse("Failed decrypt must clean up partial output", wrongOut.exists())
        }

        // Flip 1 bit in ciphertext body
        val tamperedBytes = encFile.readBytes()
        tamperedBytes[tamperedBytes.lastIndex - 4] = (tamperedBytes[tamperedBytes.lastIndex - 4].toInt() xor 0x01).toByte()
        val tamperedFile = File(tempFolder.root, "tampered.zip.aimenc").apply { writeBytes(tamperedBytes) }
        val tamperedOut = File(tempFolder.root, "tampered_out.zip")
        try {
            BundleEncryptor.decryptFile(tamperedFile, tamperedOut, "correct-horse-battery")
            fail("Expected AEAD authentication failure for tampered ciphertext")
        } catch (_: Exception) {
            assertFalse("Failed decrypt must clean up partial output", tamperedOut.exists())
        }
    }
}

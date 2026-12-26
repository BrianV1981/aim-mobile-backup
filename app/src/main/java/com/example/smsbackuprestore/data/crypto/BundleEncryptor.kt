package com.example.smsbackuprestore.data.crypto

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBundleResult(
    val encryptedFile: File,
    val sha256Hex: String,
    val sizeBytes: Long
)

/**
 * Pure-JVM streaming AES-256-GCM client-side envelope encryptor for untrusted cloud targets.
 *
 * Open binary format ("AIMENC1\0", 39-byte authenticated AAD header + AES-256-GCM ciphertext + 16-byte tag):
 * - [0..7]   Magic bytes: "AIMENC1\0" (8 bytes)
 * - [8]      Format version: 0x01 (1 byte)
 * - [9..12]  PBKDF2-HMAC-SHA256 iterations: big-endian int (4 bytes, default 210,000)
 * - [13..28] Random salt (16 bytes)
 * - [29..40] Random GCM IV / nonce (12 bytes)
 * - [41..]   AES-256-GCM ciphertext + 128-bit GCM authentication tag
 */
object BundleEncryptor {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'I'.code.toByte(), 'M'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte(), 0)
    private const val FORMAT_VERSION: Byte = 1
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val BUFFER_SIZE = 64 * 1024
    const val DEFAULT_PBKDF2_ITERATIONS = 210_000
    const val ENCRYPTED_EXTENSION = ".aimenc"

    private val secureRandom = SecureRandom()

    fun encryptFile(
        inputFile: File,
        outputFile: File,
        passphrase: String,
        iterations: Int = DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedBundleResult {
        require(inputFile.exists() && inputFile.isFile) { "Input file does not exist: ${inputFile.absolutePath}" }
        require(passphrase.isNotBlank()) { "Encryption passphrase must not be blank" }
        require(iterations >= 10_000) { "PBKDF2 iterations must be at least 10,000" }

        val salt = ByteArray(SALT_LEN).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { secureRandom.nextBytes(it) }
        val key = deriveKey(passphrase, salt, iterations)

        val headerBytes = buildHeaderBytes(iterations, salt, iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(headerBytes)

        outputFile.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        FileOutputStream(outputFile).use { rawOut ->
            DigestOutputStream(rawOut, digest).use { digestOut ->
                digestOut.write(headerBytes)
                CipherOutputStream(digestOut, cipher).use { cipherOut ->
                    FileInputStream(inputFile).use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            cipherOut.write(buffer, 0, read)
                        }
                    }
                }
            }
        }

        val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
        return EncryptedBundleResult(
            encryptedFile = outputFile,
            sha256Hex = shaHex,
            sizeBytes = outputFile.length()
        )
    }

    fun decryptFile(
        encryptedFile: File,
        outputFile: File,
        passphrase: String
    ) {
        require(encryptedFile.exists() && encryptedFile.isFile) { "Encrypted file does not exist" }
        require(passphrase.isNotBlank()) { "Decryption passphrase must not be blank" }

        outputFile.parentFile?.mkdirs()
        FileInputStream(encryptedFile).use { rawIn ->
            val dataIn = DataInputStream(rawIn)
            val magic = ByteArray(MAGIC.size)
            dataIn.readFully(magic)
            if (!magic.contentEquals(MAGIC)) {
                throw IllegalArgumentException("Invalid AIMENC1 file magic header")
            }
            val version = dataIn.readByte()
            if (version != FORMAT_VERSION) {
                throw IllegalArgumentException("Unsupported AIMENC format version: $version")
            }
            val iterations = dataIn.readInt()
            if (iterations < 10_000 || iterations > 5_000_000) {
                throw IllegalArgumentException("Invalid PBKDF2 iteration count: $iterations")
            }
            val salt = ByteArray(SALT_LEN)
            dataIn.readFully(salt)
            val iv = ByteArray(IV_LEN)
            dataIn.readFully(iv)

            val headerBytes = buildHeaderBytes(iterations, salt, iv)
            val key = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(headerBytes)

            try {
                FileOutputStream(outputFile).use { out ->
                    CipherInputStream(rawIn, cipher).use { cipherIn ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = cipherIn.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
            } catch (e: Exception) {
                if (outputFile.exists()) outputFile.delete()
                throw e
            }
        }
    }

    private fun buildHeaderBytes(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(MAGIC.size + 1 + 4 + SALT_LEN + IV_LEN)
        DataOutputStream(baos).use { out ->
            out.write(MAGIC)
            out.writeByte(FORMAT_VERSION.toInt())
            out.writeInt(iterations)
            out.write(salt)
            out.write(iv)
        }
        return baos.toByteArray()
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

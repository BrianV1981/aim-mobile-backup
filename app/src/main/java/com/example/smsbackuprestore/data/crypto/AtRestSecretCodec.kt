package com.example.smsbackuprestore.data.crypto

import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedSecretPayload(
    val iv: ByteArray,
    val ciphertextWithTag: ByteArray
)

interface SecretAtRestCipher {
    fun encrypt(plaintext: ByteArray): EncryptedSecretPayload
    fun decrypt(iv: ByteArray, ciphertextWithTag: ByteArray): ByteArray
}

/**
 * Pure-JVM AES-256-GCM cipher using provider-generated IVs (matching AndroidKeyStore's
 * randomized-encryption contract where caller-supplied IVs are prohibited on encrypt).
 */
class JvmAesGcmSecretCipher(
    private val keyProvider: () -> SecretKey
) : SecretAtRestCipher {

    override fun encrypt(plaintext: ByteArray): EncryptedSecretPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv ?: error("Cipher did not produce a GCM IV")
        val ct = cipher.doFinal(plaintext)
        return EncryptedSecretPayload(iv = iv, ciphertextWithTag = ct)
    }

    override fun decrypt(iv: ByteArray, ciphertextWithTag: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertextWithTag)
    }

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128

        fun generateEphemeral(keyBits: Int = 256): JvmAesGcmSecretCipher {
            val keyGen = KeyGenerator.getInstance("AES")
            keyGen.init(keyBits)
            val key = keyGen.generateKey()
            return JvmAesGcmSecretCipher { key }
        }
    }
}

data class DecodedSecret(
    val plaintext: String,
    val wasLegacyPlaintext: Boolean
)

/**
 * Versioned hex envelope ("aimks1:<ivLenHex2><ivHex><ciphertextAndTagHex>") for wrapping
 * app-private tokens, passwords, and passphrases at rest with transparent plaintext migration.
 */
class AtRestSecretCodec(
    private val cipher: SecretAtRestCipher
) {

    fun encode(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        if (isEncryptedEnvelope(plaintext)) return plaintext

        val payload = cipher.encrypt(plaintext.toByteArray(StandardCharsets.UTF_8))
        require(payload.iv.isNotEmpty() && payload.iv.size <= 255) {
            "Invalid GCM IV length: ${payload.iv.size}"
        }
        val sb = StringBuilder(
            PREFIX.length + 2 + (payload.iv.size + payload.ciphertextWithTag.size) * 2
        )
        sb.append(PREFIX)
        appendByteHex(sb, payload.iv.size)
        appendBytesHex(sb, payload.iv)
        appendBytesHex(sb, payload.ciphertextWithTag)
        return sb.toString()
    }

    fun decode(stored: String): DecodedSecret {
        if (stored.isEmpty()) {
            return DecodedSecret(plaintext = "", wasLegacyPlaintext = false)
        }
        if (!isEncryptedEnvelope(stored)) {
            return DecodedSecret(plaintext = stored, wasLegacyPlaintext = true)
        }

        val bodyHex = stored.substring(PREFIX.length)
        require(bodyHex.length >= 4 && bodyHex.length % 2 == 0) {
            "Malformed aimks1 envelope length"
        }
        val allBytes = hexToBytes(bodyHex)
        val ivLen = allBytes[0].toInt() and 0xFF
        require(ivLen in 1 until allBytes.size) {
            "Invalid aimks1 IV length header: $ivLen"
        }
        val iv = allBytes.copyOfRange(1, 1 + ivLen)
        val ciphertext = allBytes.copyOfRange(1 + ivLen, allBytes.size)
        val clearBytes = cipher.decrypt(iv, ciphertext)
        return DecodedSecret(
            plaintext = String(clearBytes, StandardCharsets.UTF_8),
            wasLegacyPlaintext = false
        )
    }

    companion object {
        const val PREFIX = "aimks1:"
        private const val HEX_DIGITS = "0123456789abcdef"

        fun isEncryptedEnvelope(value: String): Boolean = value.startsWith(PREFIX)

        private fun appendByteHex(sb: StringBuilder, byteVal: Int) {
            sb.append(HEX_DIGITS[(byteVal ushr 4) and 0x0F])
            sb.append(HEX_DIGITS[byteVal and 0x0F])
        }

        private fun appendBytesHex(sb: StringBuilder, bytes: ByteArray) {
            for (b in bytes) {
                appendByteHex(sb, b.toInt() and 0xFF)
            }
        }

        private fun hexToBytes(hex: String): ByteArray {
            val out = ByteArray(hex.length / 2)
            var i = 0
            while (i < hex.length) {
                val hi = Character.digit(hex[i], 16)
                val lo = Character.digit(hex[i + 1], 16)
                require(hi >= 0 && lo >= 0) { "Invalid hex character in aimks1 envelope" }
                out[i / 2] = ((hi shl 4) or lo).toByte()
                i += 2
            }
            return out
        }
    }
}

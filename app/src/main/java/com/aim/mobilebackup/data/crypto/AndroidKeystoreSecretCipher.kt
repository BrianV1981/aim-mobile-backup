package com.aim.mobilebackup.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Hardware-backed AndroidKeyStore 256-bit AES-GCM provider for app-private secret wrapping.
 * Zero external Tink / security-crypto dependencies; compatible with API 24+.
 */
object AndroidKeystoreSecretCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "aim_mobile_backup_at_rest_v1"

    @Volatile
    private var testCodecOverride: AtRestSecretCodec? = null

    /**
     * Test-only hook allowing headless JVM/Robolectric suites (where the hardware
     * AndroidKeyStore JCA provider is absent) to supply a pure-JVM AES-256-GCM codec
     * without weakening production fail-closed hardware Keystore enforcement.
     */
    fun setTestCodecOverride(codec: AtRestSecretCodec?) {
        testCodecOverride = codec
    }

    fun createCodec(): AtRestSecretCodec {
        testCodecOverride?.let { return it }
        return AtRestSecretCodec(
            JvmAesGcmSecretCipher { getOrCreateSecretKey() }
        )
    }

    @Synchronized
    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            return existing.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}

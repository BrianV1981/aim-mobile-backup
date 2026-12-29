package com.example.smsbackuprestore.data.auth

import com.example.smsbackuprestore.data.crypto.AtRestSecretCodec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets

@Serializable
private data class OAuthTokenVault(
    val tokens: Map<String, OAuthTokenRecord> = emptyMap()
)

/**
 * Atomic file-backed OAuth 2.0 token & pending PKCE session persistence.
 * Keeps tokens in app-private storage with automatic refresh resolution.
 */
class OAuthTokenStore(
    private val stateDir: File,
    private val secretCodec: AtRestSecretCodec? = null
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val tokensFile: File
        get() = File(stateDir, TOKENS_FILENAME)

    private val pendingFile: File
        get() = File(stateDir, PENDING_PKCE_FILENAME)

    @Synchronized
    fun getToken(provider: OAuthProvider): OAuthTokenRecord? {
        return readVault().tokens[provider.key]
    }

    @Synchronized
    fun saveToken(record: OAuthTokenRecord) {
        val updated = readVault().tokens.toMutableMap()
        updated[record.provider.key] = record
        val serialized = json.encodeToString(OAuthTokenVault(tokens = updated))
        writeAtomically(tokensFile, encodeIfConfigured(serialized))
    }

    @Synchronized
    fun clearToken(provider: OAuthProvider) {
        val updated = readVault().tokens.toMutableMap()
        updated.remove(provider.key)
        val serialized = json.encodeToString(OAuthTokenVault(tokens = updated))
        writeAtomically(tokensFile, encodeIfConfigured(serialized))
    }

    @Synchronized
    fun savePendingSession(session: PendingPkceSession) {
        val serialized = json.encodeToString(session)
        writeAtomically(pendingFile, encodeIfConfigured(serialized))
    }

    @Synchronized
    fun readPendingSession(): PendingPkceSession? {
        if (!pendingFile.exists()) return null
        return try {
            val raw = pendingFile.readText(StandardCharsets.UTF_8)
            val decoded = decodeIfConfigured(raw, pendingFile)
            json.decodeFromString<PendingPkceSession>(decoded)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun clearPendingSession() {
        if (pendingFile.exists()) pendingFile.delete()
    }

    /**
     * Resolves a valid access token for [provider], transparently refreshing and persisting
     * via [pkceEngine] when the cached token is expired or expiring within 60 seconds.
     */
    @Synchronized
    fun resolveValidAccessToken(
        provider: OAuthProvider,
        clientId: String,
        pkceEngine: OAuthPkceEngine = OAuthPkceEngine(),
        tokenEndpointOverride: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): OAuthExchangeResult {
        val cached = getToken(provider)
            ?: return OAuthExchangeResult.Failure(
                "Not signed in to ${provider.displayName}. Tap Sign In in Settings -> Receiver.",
                retryable = false
            )

        if (!cached.isExpiredOrExpiringSoon(nowMs)) {
            return OAuthExchangeResult.Success(cached)
        }

        if (clientId.isBlank()) {
            return OAuthExchangeResult.Failure(
                "${provider.displayName} OAuth Client ID is required to refresh expired token.",
                retryable = false
            )
        }

        val refreshed = pkceEngine.refreshAccessToken(
            provider = provider,
            clientId = clientId,
            refreshToken = cached.refreshToken,
            tokenEndpointOverride = tokenEndpointOverride,
            nowMs = nowMs
        )
        if (refreshed is OAuthExchangeResult.Success) {
            saveToken(refreshed.token)
        }
        return refreshed
    }

    private fun readVault(): OAuthTokenVault {
        if (!tokensFile.exists()) return OAuthTokenVault()
        return try {
            val raw = tokensFile.readText(StandardCharsets.UTF_8)
            val decoded = decodeIfConfigured(raw, tokensFile)
            json.decodeFromString<OAuthTokenVault>(decoded)
        } catch (_: Exception) {
            OAuthTokenVault()
        }
    }

    private fun encodeIfConfigured(plaintext: String): String {
        val codec = secretCodec ?: return plaintext
        return codec.encode(plaintext)
    }

    private fun decodeIfConfigured(raw: String, backingFile: File): String {
        val codec = secretCodec ?: return raw
        val decoded = codec.decode(raw)
        if (decoded.wasLegacyPlaintext && decoded.plaintext.isNotBlank()) {
            writeAtomically(backingFile, codec.encode(decoded.plaintext))
        }
        return decoded.plaintext
    }

    private fun writeAtomically(target: File, content: String) {
        if (!stateDir.exists()) stateDir.mkdirs()
        val tmp = File(stateDir, "${target.name}.tmp")
        tmp.writeText(content, StandardCharsets.UTF_8)
        if (!tmp.renameTo(target)) {
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val TOKENS_FILENAME = "oauth_tokens.json"
        const val PENDING_PKCE_FILENAME = "oauth_pending_pkce.json"
    }
}

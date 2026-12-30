package com.aim.mobilebackup.data.auth

import com.aim.mobilebackup.data.sync.EndpointSecurityProfile
import com.aim.mobilebackup.data.sync.SovereignTransportSecurityPolicy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

@Serializable
enum class OAuthProvider(
    val key: String,
    val displayName: String,
    val authorizeEndpoint: String,
    val tokenEndpoint: String,
    val defaultScopes: String
) {
    @SerialName("google_drive")
    GOOGLE_DRIVE(
        key = "google_drive",
        displayName = "Google Drive",
        authorizeEndpoint = "https://accounts.google.com/o/oauth2/v2/auth",
        tokenEndpoint = "https://oauth2.googleapis.com/token",
        defaultScopes = "https://www.googleapis.com/auth/drive.file"
    ),

    @SerialName("dropbox")
    DROPBOX(
        key = "dropbox",
        displayName = "Dropbox",
        authorizeEndpoint = "https://www.dropbox.com/oauth2/authorize",
        tokenEndpoint = "https://api.dropboxapi.com/oauth2/token",
        defaultScopes = "files.content.write files.content.read account_info.read"
    ),

    @SerialName("onedrive")
    ONEDRIVE(
        key = "onedrive",
        displayName = "OneDrive",
        authorizeEndpoint = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize",
        tokenEndpoint = "https://login.microsoftonline.com/common/oauth2/v2.0/token",
        defaultScopes = "Files.ReadWrite.AppFolder offline_access User.Read"
    )
}

@Serializable
data class OAuthTokenRecord(
    val provider: OAuthProvider,
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_at_ms") val expiresAtMs: Long = 0L,
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("account_label") val accountLabel: String = ""
) {
    fun isExpiredOrExpiringSoon(nowMs: Long = System.currentTimeMillis(), skewMs: Long = 60_000L): Boolean {
        if (expiresAtMs <= 0L) return false
        return nowMs + skewMs >= expiresAtMs
    }
}

@Serializable
data class PendingPkceSession(
    val provider: OAuthProvider,
    val clientId: String,
    val state: String,
    @SerialName("code_verifier") val codeVerifier: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("created_at_ms") val createdAtMs: Long
)

@Serializable
internal data class OAuthTokenWireResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresInSec: Long = 3600L,
    @SerialName("token_type") val tokenType: String = "Bearer",
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

sealed class OAuthExchangeResult {
    data class Success(val token: OAuthTokenRecord) : OAuthExchangeResult()
    data class Failure(val reason: String, val retryable: Boolean = false) : OAuthExchangeResult()
}

/**
 * Pure-JVM RFC 7636 OAuth 2.0 PKCE (S256) engine backed solely by OkHttp.
 * Zero Google Play Services, zero AppAuth SDK bloat — compatible with sideloading and GrapheneOS.
 */
class OAuthPkceEngine(
    private val client: OkHttpClient = defaultClient()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        random.nextBytes(bytes)
        return base64UrlNoPad(bytes)
    }

    fun generateState(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return base64UrlNoPad(bytes)
    }

    fun computeCodeChallengeS256(codeVerifier: String): String {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
        return base64UrlNoPad(hash)
    }

    fun buildAuthorizationUrl(
        provider: OAuthProvider,
        clientId: String,
        redirectUri: String = DEFAULT_REDIRECT_URI,
        state: String,
        codeChallenge: String
    ): String {
        val builder = provider.authorizeEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId.trim())
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("scope", provider.defaultScopes)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", codeChallenge)
            .addQueryParameter("code_challenge_method", "S256")

        when (provider) {
            OAuthProvider.GOOGLE_DRIVE -> {
                builder
                    .addQueryParameter("access_type", "offline")
                    .addQueryParameter("prompt", "consent")
            }
            OAuthProvider.DROPBOX -> {
                builder.addQueryParameter("token_access_type", "offline")
            }
            OAuthProvider.ONEDRIVE -> Unit
        }
        return builder.build().toString()
    }

    fun exchangeAuthorizationCode(
        provider: OAuthProvider,
        clientId: String,
        code: String,
        codeVerifier: String,
        redirectUri: String = DEFAULT_REDIRECT_URI,
        tokenEndpointOverride: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): OAuthExchangeResult {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", clientId.trim())
            .add("code", code.trim())
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", redirectUri)
            .build()

        return executeTokenRequest(
            provider = provider,
            endpoint = tokenEndpointOverride ?: provider.tokenEndpoint,
            form = form,
            existingRefreshToken = "",
            nowMs = nowMs
        )
    }

    fun refreshAccessToken(
        provider: OAuthProvider,
        clientId: String,
        refreshToken: String,
        tokenEndpointOverride: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): OAuthExchangeResult {
        if (refreshToken.isBlank()) {
            return OAuthExchangeResult.Failure("No refresh token available; sign in again.", retryable = false)
        }
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId.trim())
            .add("refresh_token", refreshToken.trim())
            .build()

        return executeTokenRequest(
            provider = provider,
            endpoint = tokenEndpointOverride ?: provider.tokenEndpoint,
            form = form,
            existingRefreshToken = refreshToken.trim(),
            nowMs = nowMs
        )
    }

    private fun executeTokenRequest(
        provider: OAuthProvider,
        endpoint: String,
        form: FormBody,
        existingRefreshToken: String,
        nowMs: Long
    ): OAuthExchangeResult {
        return try {
            val request = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .post(form)
                .build()

            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                val parsed = try {
                    json.decodeFromString<OAuthTokenWireResponse>(bodyStr)
                } catch (_: Exception) {
                    null
                }
                if (!response.isSuccessful) {
                    val detail = parsed?.errorDescription ?: parsed?.error ?: bodyStr.take(160)
                    val retryable = response.code >= 500 || response.code == 429
                    return OAuthExchangeResult.Failure(
                        reason = "OAuth token HTTP ${response.code}: $detail",
                        retryable = retryable
                    )
                }
                if (parsed == null || parsed.accessToken.isBlank()) {
                    return OAuthExchangeResult.Failure("OAuth response missing access_token", retryable = false)
                }
                val expiresAt = if (parsed.expiresInSec > 0L) nowMs + (parsed.expiresInSec * 1000L) else 0L
                val finalRefresh = parsed.refreshToken?.takeIf { it.isNotBlank() } ?: existingRefreshToken
                OAuthExchangeResult.Success(
                    OAuthTokenRecord(
                        provider = provider,
                        accessToken = parsed.accessToken,
                        refreshToken = finalRefresh,
                        expiresAtMs = expiresAt,
                        tokenType = parsed.tokenType.ifBlank { "Bearer" }
                    )
                )
            }
        } catch (e: IOException) {
            val nonRetryable = SovereignTransportSecurityPolicy.isNonRetryableSecurityFailure(e)
            OAuthExchangeResult.Failure(
                if (nonRetryable) (e.message ?: "Transport security policy blocked OAuth call") else "OAuth network error: ${e.message}",
                retryable = !nonRetryable
            )
        } catch (t: Throwable) {
            OAuthExchangeResult.Failure("${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    companion object {
        const val DEFAULT_REDIRECT_URI = "com.aim.mobilebackup://oauth2redirect"

        private val BASE64URL_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray()

        internal fun base64UrlNoPad(input: ByteArray): String {
            val out = StringBuilder((input.size * 4 + 2) / 3)
            var i = 0
            while (i < input.size) {
                val b0 = input[i++].toInt() and 0xFF
                val hasB1 = i < input.size
                val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
                val hasB2 = i < input.size
                val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

                out.append(BASE64URL_ALPHABET[b0 ushr 2])
                out.append(BASE64URL_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                if (hasB1) {
                    out.append(BASE64URL_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
                }
                if (hasB2) {
                    out.append(BASE64URL_ALPHABET[b2 and 0x3F])
                }
            }
            return out.toString()
        }

        fun defaultClient(): OkHttpClient =
            SovereignTransportSecurityPolicy.buildHttpClient(
                connectTimeoutMs = TimeUnit.SECONDS.toMillis(15),
                readTimeoutMs = TimeUnit.SECONDS.toMillis(30),
                writeTimeoutMs = TimeUnit.SECONDS.toMillis(30),
                profile = EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )

        fun defaultCloudStreamClient(): OkHttpClient =
            SovereignTransportSecurityPolicy.buildHttpClient(
                connectTimeoutMs = TimeUnit.SECONDS.toMillis(15),
                readTimeoutMs = TimeUnit.MINUTES.toMillis(2),
                writeTimeoutMs = TimeUnit.MINUTES.toMillis(5),
                profile = EndpointSecurityProfile.CLOUD_OAUTH_STRICT
            )
    }
}

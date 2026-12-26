package com.example.smsbackuprestore.data.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.SyncConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates Play-Services-free OAuth 2.0 PKCE sign-in via the system browser / Custom Tab
 * and processes com.aim.mobilebackup://oauth2redirect callbacks back into OAuthTokenStore.
 */
object OAuthCallbackHandler {
    private val _authRevision = MutableStateFlow(0)
    val authRevision: StateFlow<Int> = _authRevision.asStateFlow()

    fun launchBrowserSignIn(
        context: Context,
        provider: OAuthProvider,
        clientId: String
    ): Boolean {
        val cleanClientId = clientId.trim()
        if (cleanClientId.isBlank()) {
            Toast.makeText(context, "Enter your ${provider.displayName} OAuth Client ID first", Toast.LENGTH_LONG).show()
            return false
        }

        val engine = OAuthPkceEngine()
        val verifier = engine.generateCodeVerifier()
        val challenge = engine.computeCodeChallengeS256(verifier)
        val state = engine.generateState()
        val authUrl = engine.buildAuthorizationUrl(
            provider = provider,
            clientId = cleanClientId,
            redirectUri = OAuthPkceEngine.DEFAULT_REDIRECT_URI,
            state = state,
            codeChallenge = challenge
        )

        val tokenStore = SyncConfigStore(context).createOAuthTokenStore()
        tokenStore.savePendingSession(
            PendingPkceSession(
                provider = provider,
                clientId = cleanClientId,
                state = state,
                codeVerifier = verifier,
                redirectUri = OAuthPkceEngine.DEFAULT_REDIRECT_URI,
                createdAtMs = System.currentTimeMillis()
            )
        )

        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            DiagnosticLog.recordError("OAuth", "Failed to open browser for ${provider.displayName}", e)
            Toast.makeText(context, "No browser available to complete OAuth sign-in", Toast.LENGTH_LONG).show()
            false
        }
    }

    fun handleRedirectIntent(context: Context, intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "com.aim.mobilebackup" || data.host != "oauth2redirect") return

        val appCtx = context.applicationContext
        val error = data.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            val desc = data.getQueryParameter("error_description") ?: error
            DiagnosticLog.record("OAuth", "Redirect error: $desc")
            Toast.makeText(appCtx, "OAuth sign-in cancelled: $desc", Toast.LENGTH_LONG).show()
            return
        }

        val code = data.getQueryParameter("code")
        val state = data.getQueryParameter("state")
        if (code.isNullOrBlank() || state.isNullOrBlank()) return

        val tokenStore = SyncConfigStore(appCtx).createOAuthTokenStore()
        val pending = tokenStore.readPendingSession()
        if (pending == null || pending.state != state) {
            DiagnosticLog.record("OAuth", "Redirect state mismatch or expired pending PKCE session")
            Toast.makeText(appCtx, "OAuth state verification failed; please try signing in again", Toast.LENGTH_LONG).show()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val result = OAuthPkceEngine().exchangeAuthorizationCode(
                provider = pending.provider,
                clientId = pending.clientId,
                code = code,
                codeVerifier = pending.codeVerifier,
                redirectUri = pending.redirectUri
            )
            tokenStore.clearPendingSession()
            when (result) {
                is OAuthExchangeResult.Success -> {
                    tokenStore.saveToken(result.token)
                    _authRevision.value = _authRevision.value + 1
                    DiagnosticLog.record("OAuth", "Signed in to ${pending.provider.displayName} via PKCE")
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appCtx, "Signed in to ${pending.provider.displayName}", Toast.LENGTH_SHORT).show()
                    }
                }
                is OAuthExchangeResult.Failure -> {
                    DiagnosticLog.record("OAuth", "Token exchange failed: ${result.reason}")
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appCtx, "OAuth exchange failed: ${result.reason}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}

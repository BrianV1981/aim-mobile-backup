package com.example.smsbackuprestore.data.auth

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OAuthPkceEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var engine: OAuthPkceEngine

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        engine = OAuthPkceEngine()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun pkceChallenge_matchesRfc7636TestVectorAndBuildsProviderAuthUrl() {
        // RFC 7636 Appendix B official test vector
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, engine.computeCodeChallengeS256(verifier))

        val url = engine.buildAuthorizationUrl(
            provider = OAuthProvider.GOOGLE_DRIVE,
            clientId = "test-client-id.apps.googleusercontent.com",
            state = "state-123",
            codeChallenge = expectedChallenge
        )
        assertTrue(url.contains("code_challenge=$expectedChallenge"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("access_type=offline"))
        assertTrue(url.contains("drive.file"))
    }

    @Test
    fun exchangeAndAutoRefresh_persistsRotatedTokensThroughOAuthTokenStore() {
        val store = OAuthTokenStore(tempFolder.newFolder("oauth_vault"))
        val tokenEndpoint = server.url("/token").toString()

        // 1. Exchange authorization code
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"access_token":"access-initial","refresh_token":"refresh-xyz","expires_in":3600,"token_type":"Bearer"}"""
            )
        )
        val initialNow = 1_766_750_000_000L
        val exchanged = engine.exchangeAuthorizationCode(
            provider = OAuthProvider.DROPBOX,
            clientId = "dbx-app-key",
            code = "auth-code-99",
            codeVerifier = "verifier-abc",
            tokenEndpointOverride = tokenEndpoint,
            nowMs = initialNow
        )
        assertTrue(exchanged is OAuthExchangeResult.Success)
        store.saveToken((exchanged as OAuthExchangeResult.Success).token)

        val exchangeReq = server.takeRequest()
        val exchangeBody = exchangeReq.body.readUtf8()
        assertTrue(exchangeBody.contains("grant_type=authorization_code"))
        assertTrue(exchangeBody.contains("code_verifier=verifier-abc"))

        // 2. While fresh, resolveValidAccessToken returns cached token with 0 HTTP calls
        val cachedRes = store.resolveValidAccessToken(
            provider = OAuthProvider.DROPBOX,
            clientId = "dbx-app-key",
            pkceEngine = engine,
            tokenEndpointOverride = tokenEndpoint,
            nowMs = initialNow + 10_000L
        )
        assertTrue(cachedRes is OAuthExchangeResult.Success)
        assertEquals("access-initial", (cachedRes as OAuthExchangeResult.Success).token.accessToken)
        assertEquals(1, server.requestCount)

        // 3. After expiry, transparently refreshes and retains refresh_token
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"access_token":"access-refreshed","expires_in":7200,"token_type":"Bearer"}"""
            )
        )
        val refreshedRes = store.resolveValidAccessToken(
            provider = OAuthProvider.DROPBOX,
            clientId = "dbx-app-key",
            pkceEngine = engine,
            tokenEndpointOverride = tokenEndpoint,
            nowMs = initialNow + 4_000_000L
        )
        assertTrue(refreshedRes is OAuthExchangeResult.Success)
        val refreshedToken = (refreshedRes as OAuthExchangeResult.Success).token
        assertEquals("access-refreshed", refreshedToken.accessToken)
        assertEquals("refresh-xyz", refreshedToken.refreshToken)
        assertEquals("access-refreshed", store.getToken(OAuthProvider.DROPBOX)?.accessToken)
    }
}

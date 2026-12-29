package blue.deniz.vantage.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIsNot
import kotlin.test.assertNotNull

private const val PROVIDER = "https://smallsync.test/"
private const val REDIRECT = "https://vantage.test/smallsync/signed-in"

class SmallsyncOAuthTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private var tokenAnswer = """{"access_token":"a1","token_type":"Bearer","expires_in":3600,"refresh_token":"r1"}"""
    private var tokenStatus = HttpStatusCode.OK
    private var tokenEndpoint = "https://smallsync.test/oauth/token"
    private var metadataIssuer = "https://smallsync.test"

    private val oauth = SmallsyncOAuth(
        HttpClient(
            MockEngine { request ->
                when (request.url.toString()) {
                    "https://smallsync.test/.well-known/oauth-protected-resource" ->
                        respond("""{"resource":"$PROVIDER","authorization_servers":["https://smallsync.test"]}""", headers = json)
                    "https://smallsync.test/.well-known/oauth-authorization-server" -> respond(
                        """{"issuer":"$metadataIssuer","authorization_endpoint":"https://smallsync.test/oauth/authorize","token_endpoint":"$tokenEndpoint"}""",
                        headers = json,
                    )
                    "https://smallsync.test/oauth/token" -> respond(tokenAnswer, tokenStatus, json)
                    else -> respond("", HttpStatusCode.NotFound)
                }
            },
        ),
    )

    private suspend fun signedIn(): SmallsyncSession {
        val request = oauth.startSignIn(PROVIDER, REDIRECT)
        return oauth.finishSignIn(request, "$REDIRECT?code=c&state=${request.authorization.state}&iss=https://smallsync.test")
    }

    @Test
    fun theSignInPageAsksForACodeWithAChallenge() = runTest {
        val page = Url(oauth.startSignIn(PROVIDER, REDIRECT).pageUrl)

        assertEquals("/oauth/authorize", page.encodedPath)
        assertEquals("vantage", page.parameters["client_id"])
        assertEquals("S256", page.parameters["code_challenge_method"])
        assertEquals(REDIRECT, page.parameters["redirect_uri"])
        assertNotNull(page.parameters["code_challenge"])
    }

    @Test
    fun aStoreWithoutSignInIsToldApartFromABrokenOne() = runTest {
        assertFailsWith<SmallsyncWithoutSignInException> { oauth.startSignIn("https://tokens-only.test/", REDIRECT) }
        metadataIssuer = "https://other.test"
        assertIsNot<SmallsyncWithoutSignInException>(assertFailsWith<SmallsyncSignInException> { oauth.startSignIn(PROVIDER, REDIRECT) })
    }

    @Test
    fun theCodeBecomesASession() = runTest {
        val session = signedIn()

        assertEquals("a1", session.accessToken)
        assertEquals("r1", session.refreshToken)
        assertEquals(PROVIDER, session.storeUrl)
    }

    @Test
    fun aDeadRefreshTokenEndsTheSession() = runTest {
        val session = signedIn()
        tokenStatus = HttpStatusCode.BadRequest
        tokenAnswer = """{"error":"invalid_grant"}"""

        assertFailsWith<SmallsyncSessionEndedException> { oauth.renew(session) }
    }

    @Test
    fun aBusyServerDoesNotEndTheSession() = runTest {
        val session = signedIn()
        tokenStatus = HttpStatusCode.TooManyRequests
        tokenAnswer = """{"error":"too-many-requests"}"""

        assertEquals(429, assertFailsWith<SmallsyncException> { oauth.renew(session) }.status)
    }

    @Test
    fun aTokenEndpointWithoutEncryptionIsRefused() = runTest {
        tokenEndpoint = "http://elsewhere.test/oauth/token"

        assertFailsWith<SmallsyncSignInException> { oauth.startSignIn(PROVIDER, REDIRECT) }
    }

    @Test
    fun metadataOfAnotherIssuerIsRefused() = runTest {
        metadataIssuer = "https://elsewhere.test"

        assertFailsWith<SmallsyncSignInException> { oauth.startSignIn(PROVIDER, REDIRECT) }
    }

    @Test
    fun anAnswerFromAnotherIssuerIsRefused() = runTest {
        val request = oauth.startSignIn(PROVIDER, REDIRECT)

        assertFailsWith<SmallsyncSignInException> {
            oauth.finishSignIn(request, "$REDIRECT?code=c&state=${request.authorization.state}&iss=https://elsewhere.test")
        }
    }
}

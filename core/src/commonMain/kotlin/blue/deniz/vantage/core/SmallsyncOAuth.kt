package blue.deniz.vantage.core

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.parseQueryString
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.publicvalue.multiplatform.oidc.DefaultOpenIdConnectClient
import org.publicvalue.multiplatform.oidc.Endpoints
import org.publicvalue.multiplatform.oidc.OpenIdConnectClientConfig
import org.publicvalue.multiplatform.oidc.OpenIdConnectException
import org.publicvalue.multiplatform.oidc.types.AuthCodeRequest
import org.publicvalue.multiplatform.oidc.types.remote.AccessTokenResponse
import org.publicvalue.multiplatform.oidc.types.remote.ErrorResponse
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private const val CLIENT_ID = "vantage"
private const val SCOPES = "read:* write:*"
private val ASSUMED_ACCESS_TOKEN_LIFETIME = 1.hours
private val LOOPBACK_HOSTS = setOf("127.0.0.1", "localhost", "[::1]")

@Serializable
data class SmallsyncSignInRequest(val storeUrl: String, val issuer: String, val authorization: AuthCodeRequest) {
    val pageUrl get() = authorization.url.toString()
}

@Serializable
data class SmallsyncSession(
    val storeUrl: String,
    val endpoints: Endpoints,
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String,
)

open class SmallsyncSignInException(message: String) : Exception(message)

class SmallsyncWithoutSignInException : SmallsyncSignInException("No sign-in there")

class SmallsyncSessionEndedException : Exception("Signed Out")

@Serializable
private class ProtectedResourceMetadata(
    val resource: String,
    @SerialName("authorization_servers") val authorizationServers: List<String> = emptyList(),
)

@Serializable
private class AuthorizationServerMetadata(
    val issuer: String,
    @SerialName("authorization_endpoint") val authorizationEndpoint: String,
    @SerialName("token_endpoint") val tokenEndpoint: String,
    @SerialName("revocation_endpoint") val revocationEndpoint: String? = null,
)

private val oauthJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

class SmallsyncOAuth(client: HttpClient, private val clock: Clock = Clock.System) {
    private val client = client.config { install(ContentNegotiation) { json(oauthJson) } }

    suspend fun startSignIn(storeUrl: String, redirectUri: String): SmallsyncSignInRequest {
        val address = SmallsyncAccess(storeUrl).normalizedStoreUrl
        val protected = metadataAt<ProtectedResourceMetadata>(wellKnownUrl(address, "oauth-protected-resource"))
        val issuer = protected.authorizationServers.firstOrNull() ?: throw SmallsyncWithoutSignInException()
        if (protected.resource.trimEnd('/') != address.trimEnd('/')) throw brokenSignIn()
        val server = metadataAt<AuthorizationServerMetadata>(wellKnownUrl(issuer, "oauth-authorization-server"))
        val endpoints = Endpoints(
            authorizationEndpoint = server.authorizationEndpoint,
            tokenEndpoint = server.tokenEndpoint,
            revocationEndpoint = server.revocationEndpoint,
        )
        val urls = listOfNotNull(issuer, server.authorizationEndpoint, server.tokenEndpoint, server.revocationEndpoint)
        if (server.issuer != issuer || !urls.all(::isEncryptedOrLocal)) throw brokenSignIn()
        return SmallsyncSignInRequest(address, issuer, oauthClient(endpoints, redirectUri).createAuthorizationCodeRequest())
    }

    suspend fun finishSignIn(request: SmallsyncSignInRequest, redirectedTo: String): SmallsyncSession {
        val reply = parseQueryString(redirectedTo.substringAfter('?', "").substringBefore('#'))
        if (reply["state"] != request.authorization.state) throw SmallsyncSignInException("Sign-in expired")
        reply["error"]?.let { error ->
            throw SmallsyncSignInException(if (error == "access_denied") "Sign-in cancelled" else reply["error_description"] ?: error)
        }
        if (reply["iss"]?.let { it != request.issuer } == true) throw SmallsyncSignInException("Sign-in failed")
        val code = reply["code"] ?: throw SmallsyncSignInException("Sign-in failed")
        val endpoints = requireNotNull(request.authorization.config.endpoints)
        val answer = try {
            oauthClient(endpoints, request.authorization.config.redirectUri).exchangeToken(request.authorization, code)
        } catch (_: OpenIdConnectException.UnsuccessfulTokenRequest) {
            throw SmallsyncSignInException("Sign-in refused")
        }
        val refreshToken = answer.refresh_token ?: throw SmallsyncSignInException("Sign-in failed")
        return sessionFrom(answer, request.storeUrl, endpoints, refreshToken)
    }

    suspend fun renew(session: SmallsyncSession): SmallsyncSession {
        val answer = try {
            oauthClient(session.endpoints, redirectUri = null).refreshToken(session.refreshToken)
        } catch (refused: OpenIdConnectException.UnsuccessfulTokenRequest) {
            if (refused.errorResponse?.error == ErrorResponse.Error.invalid_grant) throw SmallsyncSessionEndedException()
            throw SmallsyncException(refused.statusCode.value, refused.errorResponse?.error?.name, "The sign-in server answered ${refused.statusCode}")
        }
        return sessionFrom(answer, session.storeUrl, session.endpoints, answer.refresh_token ?: session.refreshToken)
    }

    suspend fun revoke(session: SmallsyncSession) {
        if (session.endpoints.revocationEndpoint == null) return
        oauthClient(session.endpoints, redirectUri = null).revokeToken(session.refreshToken)
    }

    private fun sessionFrom(answer: AccessTokenResponse, storeUrl: String, endpoints: Endpoints, refreshToken: String) = SmallsyncSession(
        storeUrl = storeUrl,
        endpoints = endpoints,
        accessToken = answer.access_token,
        accessTokenExpiresAt = clock.now() + (answer.expires_in?.seconds ?: ASSUMED_ACCESS_TOKEN_LIFETIME),
        refreshToken = refreshToken,
    )

    private fun oauthClient(endpoints: Endpoints, redirectUri: String?) = DefaultOpenIdConnectClient(
        client,
        OpenIdConnectClientConfig {
            this.clientId = CLIENT_ID
            this.scope = SCOPES
            this.redirectUri = redirectUri
            this.endpoints = endpoints
            this.disableNonce = true
        },
    )

    private suspend inline fun <reified T> metadataAt(url: String): T {
        val response = try {
            client.get(url)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw SmallsyncSignInException("Can't reach the store")
        }
        if (!response.status.isSuccess()) throw SmallsyncWithoutSignInException()
        return try {
            response.body<T>()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw SmallsyncWithoutSignInException()
        }
    }

    private fun brokenSignIn() = SmallsyncSignInException("Sign-in failed")

    private fun wellKnownUrl(url: String, name: String): String =
        URLBuilder(url).apply { encodedPathSegments = listOf("", ".well-known", name) + encodedPathSegments.filter { it.isNotEmpty() } }.buildString()

    private fun isEncryptedOrLocal(url: String): Boolean = Url(url).let { it.protocol == URLProtocol.HTTPS || it.host in LOOPBACK_HOSTS }
}

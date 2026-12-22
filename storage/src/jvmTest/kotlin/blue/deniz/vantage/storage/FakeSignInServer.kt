package blue.deniz.vantage.storage

import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import java.security.MessageDigest
import java.util.Base64

private const val ISSUER = "https://sync.test"
private val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")

class MemorySecretStorage : SecretStorage {
    val values = mutableMapOf<String, String>()

    override suspend fun read(key: String) = values[key]

    override suspend fun write(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

class FakeSignInServer(private val storeUrl: String) {
    private class Grant(val challenge: String, val redirectUri: String)

    private val grants = mutableMapOf<String, Grant>()
    private val accessTokens = mutableSetOf<String>()
    private var refreshToken: String? = null
    private var issued = 0

    var renewals = 0
        private set
    var revocations = 0
        private set

    fun approve(page: String): String {
        val asked = Url(page).parameters
        check(asked["client_id"] == "vantage" && asked["response_type"] == "code" && asked["scope"] == "read:* write:*")
        check(asked["code_challenge_method"] == "S256")
        val code = "code-${++issued}"
        grants[code] = Grant(asked["code_challenge"]!!, asked["redirect_uri"]!!)
        return "${asked["redirect_uri"]}?code=$code&state=${asked["state"]}&iss=$ISSUER"
    }

    fun accepts(authorization: String?) = authorization?.removePrefix("Bearer ") in accessTokens

    fun expireAccessTokens() = accessTokens.clear()

    fun endSession() {
        accessTokens.clear()
        refreshToken = null
    }

    fun MockRequestHandleScope.answerSignIn(request: HttpRequestData) = when (request.url.toString()) {
        "$ISSUER/.well-known/oauth-protected-resource${Url(storeUrl).encodedPath.trimEnd('/')}" ->
            respond("""{"resource":"$storeUrl","authorization_servers":["$ISSUER"]}""", headers = JSON_HEADERS)
        "$ISSUER/.well-known/oauth-authorization-server" -> respond(
            """{"issuer":"$ISSUER","authorization_endpoint":"$ISSUER/oauth/authorize","token_endpoint":"$ISSUER/oauth/token","revocation_endpoint":"$ISSUER/oauth/revoke"}""",
            headers = JSON_HEADERS,
        )
        "$ISSUER/oauth/token" -> answerToken((request.body as FormDataContent).formData)
        "$ISSUER/oauth/revoke" -> {
            revocations++
            endSession()
            respond("")
        }
        else -> null
    }

    private fun MockRequestHandleScope.answerToken(form: io.ktor.http.Parameters) = when (form["grant_type"]) {
        "authorization_code" -> {
            val grant = grants.remove(form["code"])
            val challenge = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(form["code_verifier"].orEmpty().encodeToByteArray()))
            if (grant != null && grant.challenge == challenge && grant.redirectUri == form["redirect_uri"]) issueTokens() else refuse()
        }
        "refresh_token" -> if (form["refresh_token"] == refreshToken) {
            renewals++
            issueTokens()
        } else {
            refuse()
        }
        else -> refuse()
    }

    private fun MockRequestHandleScope.issueTokens() = "${++issued}".let { number ->
        accessTokens += "access-$number"
        refreshToken = "refresh-$number"
        respond("""{"access_token":"access-$number","token_type":"Bearer","expires_in":3600,"refresh_token":"refresh-$number"}""", headers = JSON_HEADERS)
    }

    private fun MockRequestHandleScope.refuse() = respond("""{"error":"invalid_grant"}""", HttpStatusCode.BadRequest, JSON_HEADERS)
}

package blue.deniz.vantage.storage

import blue.deniz.vantage.core.SmallsyncOAuth
import blue.deniz.vantage.core.SmallsyncSession
import blue.deniz.vantage.core.SmallsyncSessionEndedException
import blue.deniz.vantage.core.SmallsyncSignInException
import blue.deniz.vantage.core.SmallsyncSignInRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

interface SecretStorage {
    suspend fun read(key: String): String?

    suspend fun write(key: String, value: String?)
}

private const val SESSION_KEY = "smallsyncSession"
private const val SIGN_IN_REQUEST_KEY = "smallsyncSignInRequest"
private val RENEW_BEFORE_EXPIRY = 1.minutes
private val REVOCATION_PATIENCE = 5.seconds

class SmallsyncSessions(private val secrets: SecretStorage, private val oauth: SmallsyncOAuth, private val clock: Clock = Clock.System) {
    private val mutex = Mutex()

    suspend fun startSignIn(storeUrl: String, redirectUri: String): String {
        val request = oauth.startSignIn(storeUrl, redirectUri)
        write(SIGN_IN_REQUEST_KEY, SmallsyncSignInRequest.serializer(), request)
        return request.pageUrl
    }

    suspend fun finishSignIn(redirectedTo: String): String {
        val request = read(SIGN_IN_REQUEST_KEY, SmallsyncSignInRequest.serializer())
            ?: throw SmallsyncSignInException("Sign-in expired")
        val session = oauth.finishSignIn(request, redirectedTo)
        mutex.withLock { write(SESSION_KEY, SmallsyncSession.serializer(), session) }
        secrets.write(SIGN_IN_REQUEST_KEY, null)
        return session.storeUrl
    }

    suspend fun accessToken(storeUrl: String): String = mutex.withLock {
        val session = sessionFor(storeUrl) ?: throw SmallsyncSessionEndedException()
        if (clock.now() < session.accessTokenExpiresAt - RENEW_BEFORE_EXPIRY) return@withLock session.accessToken
        withContext(NonCancellable) {
            val renewed = try {
                oauth.renew(session)
            } catch (ended: SmallsyncSessionEndedException) {
                secrets.write(SESSION_KEY, null)
                throw ended
            }
            write(SESSION_KEY, SmallsyncSession.serializer(), renewed)
            renewed.accessToken
        }
    }

    suspend fun expireAccessToken(storeUrl: String) = mutex.withLock {
        val session = sessionFor(storeUrl) ?: return@withLock
        write(SESSION_KEY, SmallsyncSession.serializer(), session.copy(accessTokenExpiresAt = Instant.DISTANT_PAST))
    }

    suspend fun end(): Unit = withContext(NonCancellable) {
        val session = mutex.withLock {
            read(SESSION_KEY, SmallsyncSession.serializer()).also { secrets.write(SESSION_KEY, null) }
        } ?: return@withContext
        withTimeoutOrNull(REVOCATION_PATIENCE) {
            try {
                oauth.revoke(session)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun sessionFor(storeUrl: String) = read(SESSION_KEY, SmallsyncSession.serializer())?.takeIf { it.storeUrl == storeUrl }

    private suspend fun <T> read(key: String, serializer: KSerializer<T>): T? {
        val stored = secrets.read(key) ?: return null
        return try {
            Json.decodeFromString(serializer, stored)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private suspend fun <T> write(key: String, serializer: KSerializer<T>, value: T) = secrets.write(key, Json.encodeToString(serializer, value))
}

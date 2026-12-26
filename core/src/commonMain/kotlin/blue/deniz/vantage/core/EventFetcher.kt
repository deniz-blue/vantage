package blue.deniz.vantage.core

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.fromHttpToGmtDate
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class FetchedEvent(val raw: String, val revision: Revision)

// OpenMeet's public site sends this id, read from https://platform.openmeet.net/config.json
private const val OPENMEET_TENANT_HEADER = "x-tenant-id"
private const val OPENMEET_TENANT_ID = "lsdfaopkljdfs"

internal fun JsonElement?.stringOrNull() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun failure(kind: EventError.Kind, message: String, status: Int? = null): Nothing =
    throw EventException(EventError(kind, message, status))

internal fun parseJsonObject(text: String, what: String): JsonObject =
    try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    } ?: failure(EventError.Kind.JsonParse, "$what is not a JSON object")

private fun HttpResponse.revision() = Revision(etag = headers[HttpHeaders.ETag], lastModified = headers[HttpHeaders.LastModified])

internal fun HttpResponse.retryNotBefore(now: Instant): Instant? {
    val retryAfter = headers[HttpHeaders.RetryAfter]?.trim() ?: return null
    return retryAfter.toLongOrNull()?.let { now + it.seconds }
        ?: runCatching { Instant.fromEpochMilliseconds(retryAfter.fromHttpToGmtDate().timestamp) }.getOrNull()
}

internal suspend fun HttpClient.getOk(url: String): HttpResponse {
    val response = get(url)
    if (!response.status.isSuccess()) {
        val error = EventError(EventError.Kind.Fetch, "$url answered ${response.status}", response.status.value)
        throw EventException(error, response.retryNotBefore(Clock.System.now()))
    }
    return response
}

internal suspend fun HttpClient.getXrpc(url: String): HttpResponse {
    val response = get(url)
    if (!response.status.isSuccess()) {
        val body = response.bodyAsText()
        val error = runCatching { parseJsonObject(body, "The error") }.getOrNull()
        val message = error?.get("message").stringOrNull() ?: error?.get("error").stringOrNull() ?: response.status.toString()
        failure(EventError.Kind.Xrpc, message, response.status.value)
    }
    return response
}

class EventFetcher(private val client: HttpClient, private val clock: Clock = Clock.System) {
    private val identity = AtIdentityResolver(client)

    suspend fun fetchIfChanged(source: EventSource.Remote, known: Revision): FetchedEvent? = when (source) {
        is EventSource.Http, is EventSource.Folio, is EventSource.WebDav -> fetchTextIfChanged(source.location, known)
        is EventSource.OpenMeet -> fetchTextIfChanged(source.dataUrl, known) { header(OPENMEET_TENANT_HEADER, OPENMEET_TENANT_ID) }
        is EventSource.MediaWiki -> fetchMediaWikiPageIfChanged(source, known)
        is EventSource.At -> fetchAtRecord(source.uri)
    }

    private suspend fun getIfChanged(url: String, known: Revision, configure: HttpRequestBuilder.() -> Unit = {}): HttpResponse? {
        val response = client.get(url) {
            configure()
            known.etag?.let { header(HttpHeaders.IfNoneMatch, it) }
            known.lastModified?.let { header(HttpHeaders.IfModifiedSince, it) }
        }
        if (response.status == HttpStatusCode.NotModified) return null
        if (!response.status.isSuccess()) {
            val error = EventError(EventError.Kind.Fetch, "$url answered ${response.status}", response.status.value)
            throw EventException(error, response.retryNotBefore(clock.now()))
        }
        return response
    }

    private suspend fun fetchTextIfChanged(url: String, known: Revision, configure: HttpRequestBuilder.() -> Unit = {}): FetchedEvent? {
        val response = getIfChanged(url, known, configure) ?: return null
        return FetchedEvent(response.bodyAsText(), response.revision())
    }

    private suspend fun fetchMediaWikiPageIfChanged(source: EventSource.MediaWiki, known: Revision): FetchedEvent? {
        val response = getIfChanged(source.location, known) ?: return null
        val page = parseJsonObject(response.bodyAsText(), "The MediaWiki page")
        val latest = page["latest"] as? JsonObject
        val raw = page["source"].stringOrNull() ?: failure(EventError.Kind.Fetch, "The MediaWiki page has no source")
        return FetchedEvent(
            raw = raw,
            revision = response.revision().copy(
                revisionId = (latest?.get("id") as? JsonPrimitive)?.longOrNull,
                revisionTimestamp = latest?.get("timestamp").stringOrNull()?.let(Instant::parseOrNull),
            ),
        )
    }

    private suspend fun fetchAtRecord(uri: AtUri): FetchedEvent {
        if (!uri.repoIsDid) failure(EventError.Kind.Fetch, "${uri.repo} is a handle; reading a record needs the DID")
        val endpoint = URLBuilder(identity.personalDataServerOf(uri.repo)).apply {
            appendPathSegments("xrpc", "com.atproto.repo.getRecord")
            parameters.append("repo", uri.repo)
            parameters.append("collection", uri.collection)
            parameters.append("rkey", uri.rkey)
        }.buildString()
        val response = client.getXrpc(endpoint)
        val body = response.bodyAsText()
        val record = parseJsonObject(body, "The record")
        val value = record["value"] as? JsonObject ?: failure(EventError.Kind.Xrpc, "The record has no value")
        return FetchedEvent(raw = value.toString(), revision = response.revision().copy(cid = record["cid"].stringOrNull()))
    }
}

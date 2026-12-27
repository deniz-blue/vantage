package blue.deniz.vantage.core

import io.ktor.http.parseUrl

data class EventIdentity(val documentUri: String?, val claimedId: String?) {
    fun isSameEventAs(other: EventIdentity): Boolean =
        (documentUri != null && documentUri == other.documentUri) || (claimedId != null && claimedId == other.claimedId)

    companion object {
        fun of(source: EventSource, documentId: String?): EventIdentity {
            val documentUri = source.documentUri
            val claimedId = documentId?.takeIf { documentUri != null && isOnSameSite(it, documentUri) }
            return EventIdentity(documentUri, claimedId)
        }
    }
}

val EventSource.documentUri: String?
    get() = when (this) {
        is EventSource.Remote -> location
        is EventSource.Calendar -> uid.takeIf { calendar is SubscribedCalendar.Store && (isHttpUrl(it) || AtUri.parseOrNull(it) != null) }
        is EventSource.Local, EventSource.Unknown -> null
    }

private fun isOnSameSite(id: String, documentUri: String): Boolean {
    if (!isHttpUrl(id) || !isHttpUrl(documentUri)) return false
    val idHost = parseUrl(id)?.host ?: return false
    return idHost.equals(parseUrl(documentUri)?.host, ignoreCase = true)
}

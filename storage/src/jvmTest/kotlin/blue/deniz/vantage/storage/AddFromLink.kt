package blue.deniz.vantage.storage

import blue.deniz.vantage.core.ResolvedEvent

internal suspend fun EventStore.addFromLink(text: String): String? =
    ResolvedEvent.fromLink(text)?.let { add(resolver.resolve(it)) }

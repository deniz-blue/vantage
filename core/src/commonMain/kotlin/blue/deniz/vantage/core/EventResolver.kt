package blue.deniz.vantage.core

import directory.evnt.InvalidOpenEvntException
import directory.evnt.convert.ConvertOptions
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerializationException
import kotlin.time.Clock

private fun Throwable.describe() = message ?: this::class.simpleName ?: "Unknown error"

private fun Throwable.toParseError() = when (this) {
    is EventException -> error
    is InvalidOpenEvntException -> EventError(EventError.Kind.Validation, "The event does not follow the OpenEvnt schema", issues = issues)
    is SerializationException -> EventError(EventError.Kind.JsonParse, describe())
    is IllegalArgumentException -> EventError(EventError.Kind.Parse, describe())
    else -> EventError(EventError.Kind.Unknown, describe())
}

class EventResolver(
    private val fetcher: EventFetcher,
    private val convertOptions: ConvertOptions = ConvertOptions(),
    private val clock: Clock = Clock.System,
) {
    var timeZoneId: () -> String = { convertOptions.timeZoneId }

    suspend fun resolve(event: ResolvedEvent): ResolvedEvent = parseIfMissing(if (event.raw == null) fetch(event) else event)

    suspend fun refresh(event: ResolvedEvent): ResolvedEvent {
        val refreshed = parseIfMissing(fetch(event))
        if (refreshed.data != null || event.data == null) return refreshed
        return event.copy(fetchError = null, parseError = refreshed.parseError, fetchAttemptedAt = refreshed.fetchAttemptedAt, fetchNotBefore = null)
    }

    suspend fun fetch(event: ResolvedEvent): ResolvedEvent {
        val source = event.source as? EventSource.Remote ?: return event
        val now = clock.now()
        val known = if (event.raw == null) Revision() else event.revision
        val fetched = try {
            fetcher.fetchIfChanged(source, known)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: EventException) {
            return event.copy(fetchError = failed.error, fetchAttemptedAt = now, fetchNotBefore = failed.retryNotBefore)
        } catch (failed: Exception) {
            return event.copy(fetchError = EventError(EventError.Kind.Fetch, failed.describe()), fetchAttemptedAt = now, fetchNotBefore = null)
        }
        if (fetched == null) {
            val parseError = event.parseError.takeIf { event.data == null }
            return event.copy(fetchError = null, parseError = parseError, updatedAt = now, fetchAttemptedAt = now, fetchNotBefore = null)
        }
        val format = if (event.format == EventFormat.Unknown) inferEventFormat(fetched.raw) else event.format
        return event.copy(
            raw = storedRawOf(fetched.raw, format),
            data = null,
            fetchError = null,
            revision = fetched.revision,
            format = format,
            updatedAt = now,
            fetchAttemptedAt = now,
            fetchNotBefore = null,
        )
    }

    fun parse(event: ResolvedEvent): ResolvedEvent {
        val raw = event.raw ?: return event
        val format = if (event.format == EventFormat.Unknown) inferEventFormat(raw) else event.format
        return try {
            val zone = timeZoneId()
            val thisYear = clock.now().toLocalDateTime(TimeZone.of(zone)).year
            val options = convertOptions.copy(timeZoneId = zone, repeatsWithin = LocalDate(thisYear - 1, 1, 1)..LocalDate(thisYear + 1, 12, 31))
            event.copy(format = format, data = parseEvent(raw, format, event.source, options), parseError = null)
        } catch (failed: Exception) {
            event.copy(format = format, data = null, parseError = failed.toParseError())
        }
    }

    private fun parseIfMissing(event: ResolvedEvent) = if (event.data == null) parse(event) else event
}

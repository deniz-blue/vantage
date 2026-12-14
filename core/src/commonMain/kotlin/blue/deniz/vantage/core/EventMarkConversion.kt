package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.Translations
import directory.evnt.withEditedText
import directory.evnt.writtenLanguages

fun ResolvedEvent.convertedToMark(markId: String, isTagged: Boolean): CalendarMark? {
    if (source !is EventSource.Local || error != null || isTagged) return null
    val event = data ?: return null
    val occurrence = event.occurrences?.singleOrNull() ?: return null
    val holdsOnlyWhatAMarkHolds = event.status == null && event.venue == null && event.components.isNullOrEmpty() &&
        occurrence.status == null && occurrence.activities.isNullOrEmpty() && occurrence.components.isNullOrEmpty()
    val start = occurrence.start?.takeIf { it.isDayOrTime() }
    val label = event.name.textInTheOnlyLanguage()
    if (!holdsOnlyWhatAMarkHolds || start == null || label == null) return null
    val end = occurrence.end ?: return CalendarMarker(markId, label, start)
    return if (end.isDayOrTime() && end.endInstant > start.startInstant) CalendarPeriod(markId, label, start, end) else null
}

fun CalendarMark.convertedToEvent(preferredLanguages: List<String>, eventId: String = newOpenEvntId()): OpenEvnt = OpenEvnt(
    id = eventId,
    name = emptyMap<String, String>().withEditedText(preferredLanguages, label),
    occurrences = listOf(
        when (this) {
            is CalendarMarker -> Occurrence(start = at)
            is CalendarPeriod -> Occurrence(start = start, end = end)
        },
    ),
)

private fun Translations.textInTheOnlyLanguage(): String? =
    writtenLanguages().singleOrNull()?.let(::get)?.trim()?.takeIf { it.isNotEmpty() }

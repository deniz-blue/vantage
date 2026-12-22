package directory.evnt.convert

import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import directory.evnt.Venue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs
import kotlin.time.Instant

private const val DESCRIPTION_OF_AN_UNDESCRIBED_EVENT = "No description provided"
private const val OPENMEET_LINK_SOURCE = "net.openmeet"

private fun JsonObject.primitive(key: String) = this[key] as? JsonPrimitive

private fun JsonObject.text(key: String) = primitive(key)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.child(key: String) = this[key] as? JsonObject

private fun didOf(atUri: String?) = atUri?.removePrefix("at://")?.substringBefore('/')?.takeIf { it.startsWith("did:") }

private fun openMeetLinksIn(record: JsonObject?) = (record?.get("uris") as? JsonArray).orEmpty()
    .filterIsInstance<JsonObject>()
    .filter { it.text("source") == OPENMEET_LINK_SOURCE }
    .mapNotNull { it.text("uri") }
    .toSet()

private fun coordinatesOf(event: JsonObject): Component.Coordinates? {
    val latitude = event.primitive("lat")?.doubleOrNull ?: return null
    val longitude = event.primitive("lon")?.doubleOrNull ?: return null
    return if (abs(latitude) <= 90 && abs(longitude) <= 180) Component.Coordinates(latitude, longitude) else null
}

object OpenMeet {
    fun read(text: String, options: ConvertOptions = ConvertOptions()): OpenEvnt {
        val language = options.language
        val event = Json.parseToJsonElement(text).jsonObject
        val record = event.child("atprotoRecord")
        val fromRecord = record?.let {
            CommunityLexicon.read(it.toString(), options.copy(did = didOf(event.text("sourceId") ?: event.text("atprotoUri"))))
        }

        val timeZoneId = listOfNotNull(event.text("timeZone")?.takeIf { it != "UTC" }, record?.text("timezone"), options.timeZoneId)
            .first { PartialDate.isTimeZoneId(it) }
        val isAllDay = event.primitive("isAllDay")?.booleanOrNull == true
        fun dateAt(key: String): PartialDate? {
            val time = event.text(key)?.let(Instant::parseOrNull)?.let { PartialDate.fromInstant(it, timeZoneId) } ?: return null
            return if (isAllDay) time.toDay() else time
        }
        val start = dateAt("startDate")
        val end = dateAt("endDate")?.takeUnless { it == start || start?.isAfter(it) == true }

        val recordVenueComponents = fromRecord?.venue?.components.orEmpty()
        val venueComponents = coordinatesOf(event)
            ?.let { recordVenueComponents.filter { component -> component !is Component.Coordinates } + it }
            ?: recordVenueComponents
        val venue = Venue(
            name = fromRecord?.venue?.name,
            address = event.text("location") ?: fromRecord?.venue?.address,
            countryCode = fromRecord?.venue?.countryCode,
            components = venueComponents.orNullIfEmpty(),
        ).takeIf { it != Venue() }

        val components = mutableListOf<Component>()
        event.text("locationOnline")?.let { components += linkTo(it, null, language) }
        val ownPages = openMeetLinksIn(record) + listOfNotNull(options.id)
        fromRecord?.components.orEmpty().filterIsInstance<Component.Link>()
            .filter { link -> link.url !in ownPages && components.none { it is Component.Link && it.url == link.url } }
            .forEach { components += it }

        val image = event.child("image")
        val imageUrl = image?.text("path")?.takeIf { it.startsWith("https://") }
        if (imageUrl != null) {
            components += Component.SplashMedia(Media(sources = listOf(Media.Source(imageUrl, image.text("mimeType")))), roles = listOf("background", "poster"))
        } else {
            components += fromRecord?.components.orEmpty().filterIsInstance<Component.SplashMedia>()
        }

        event.text("description")?.takeIf { it != DESCRIPTION_OF_AN_UNDESCRIBED_EVENT }?.let { components += plainText(it, language) }

        return OpenEvnt(
            id = options.documentId(),
            name = textIn(language, event.text("name")) ?: mapOf(language to "Untitled Event"),
            status = if (event.text("status") == "cancelled") OpenEvnt.Status.Cancelled else null,
            venue = venue,
            occurrences = if (start != null || end != null) listOf(Occurrence(start = start, end = end)) else null,
            components = components.orNullIfEmpty(),
        )
    }
}

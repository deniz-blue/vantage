package directory.evnt.convert

import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.Venue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

private val JSON_LD_SCRIPT = Regex(
    """<script\b[^>]*\btype\s*=\s*["']?application/ld\+json["']?[^>]*>([\s\S]*?)</script\s*>""",
    RegexOption.IGNORE_CASE,
)

private val SCRIPT_WRAPPERS = Regex("""^\s*(?://\s*)?(?:<!\[CDATA\[|<!--)|(?://\s*)?(?:]]>|-->)\s*$""")

private val EVENT_TYPES_NOT_ENDING_IN_EVENT = setOf("Festival", "Hackathon", "EventSeries")

private val LANGUAGE_TAG = Regex("""[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*""")

private val HTML_LINE_BREAK = Regex("""<br\s*/?>|</p>\s*<p[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_TAG = Regex("""<[^>]+>""")
private val HTML_ENTITY = Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);""")
private val NAMED_ENTITIES = mapOf(
    "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”",
    "laquo" to "«", "raquo" to "»", "bull" to "•", "middot" to "·", "copy" to "©", "reg" to "®", "trade" to "™", "euro" to "€", "pound" to "£",
    "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "euml" to "ë", "aacute" to "á", "agrave" to "à", "acirc" to "â", "auml" to "ä", "aring" to "å",
    "iacute" to "í", "icirc" to "î", "iuml" to "ï", "oacute" to "ó", "ocirc" to "ô", "ouml" to "ö", "oslash" to "ø", "uacute" to "ú", "ucirc" to "û",
    "uuml" to "ü", "ccedil" to "ç", "ntilde" to "ñ", "szlig" to "ß",
    "Eacute" to "É", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "Ccedil" to "Ç",
)

private const val FIRST_SUPPLEMENTARY_CODE_POINT = 0x10000
private const val LAST_CODE_POINT = 0x10FFFF
private const val FIRST_SURROGATE = 0xD800
private const val LAST_SURROGATE = 0xDFFF

private fun stringOfCodePoint(codePoint: Int): String? = when {
    codePoint < 1 || codePoint > LAST_CODE_POINT || codePoint in FIRST_SURROGATE..LAST_SURROGATE -> null
    codePoint < FIRST_SUPPLEMENTARY_CODE_POINT -> codePoint.toChar().toString()
    else -> {
        val offset = codePoint - FIRST_SUPPLEMENTARY_CODE_POINT
        "${(FIRST_SURROGATE + (offset shr 10)).toChar()}${(0xDC00 + (offset and 0x3FF)).toChar()}"
    }
}

private fun decodeEntities(text: String) = HTML_ENTITY.replace(text) { match ->
    val entity = match.groupValues[1]
    val codePoint = when {
        entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)
        entity.startsWith("#") -> entity.drop(1).toIntOrNull()
        else -> null
    }
    if (codePoint != null) stringOfCodePoint(codePoint) ?: match.value else NAMED_ENTITIES[entity] ?: match.value
}

private fun plainTextOfHtml(text: String) =
    decodeEntities(HTML_TAG.replace(HTML_LINE_BREAK.replace(text, "\n"), "")).trim()

private fun JsonElement?.items(): List<JsonElement> = when (this) {
    null -> emptyList()
    is JsonArray -> this
    else -> listOf(this)
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.text(key: String) = this[key].items().firstNotNullOfOrNull { it.text() }

private fun JsonObject.objects(key: String) = this[key].items().filterIsInstance<JsonObject>()

private fun JsonElement?.asNumber() = (this as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }

private fun JsonObject.types() = this["@type"].items().mapNotNull { it.text()?.substringAfterLast('/')?.substringAfterLast(':') }

private fun JsonObject.isEvent() = types().any { it.endsWith("Event") || it in EVENT_TYPES_NOT_ENDING_IN_EVENT }

private fun JsonObject.isOfType(type: String) = type in types()

private fun nodesIn(element: JsonElement): List<JsonObject> = when (element) {
    is JsonArray -> element.flatMap(::nodesIn)
    is JsonObject -> listOf(element) + element["@graph"].items().flatMap(::nodesIn)
    else -> emptyList()
}

private fun parseJsonOrNull(text: String): JsonElement? =
    try {
        Json.parseToJsonElement(text)
    } catch (_: IllegalArgumentException) {
        null
    }

private fun jsonLdBlocksIn(text: String): List<JsonElement> {
    parseJsonOrNull(text)?.let { return listOf(it) }
    return JSON_LD_SCRIPT.findAll(text).mapNotNull { match ->
        val script = match.groupValues[1]
        parseJsonOrNull(script) ?: parseJsonOrNull(SCRIPT_WRAPPERS.replace(script, ""))
    }.toList()
}

private class JsonLdNodes(val nodes: List<JsonObject>) {
    private val nodesById = nodes.mapNotNull { node -> node.text("@id")?.let { it to node } }.toMap()

    val events = nodes.filter { it.isEvent() }.ifEmpty { nodes.filter { it.text("name") != null && it.text("startDate") != null } }

    fun resolve(element: JsonElement): JsonElement =
        (element as? JsonObject)?.takeIf { it.keys == setOf("@id") }?.text("@id")?.let(nodesById::get) ?: element

    fun resolvedValuesOf(node: JsonObject, key: String) = node[key].items().map(::resolve)
}

private fun jsonLdNodesIn(text: String) = JsonLdNodes(jsonLdBlocksIn(text).flatMap(::nodesIn))

private fun coordinatesOf(place: JsonObject): Component.Coordinates? {
    val geo = place.objects("geo").firstOrNull() ?: place
    val latitude = geo["latitude"].asNumber() ?: return null
    val longitude = geo["longitude"].asNumber() ?: return null
    return if (abs(latitude) <= 90 && abs(longitude) <= 180) Component.Coordinates(latitude, longitude) else null
}

private fun countryCodeOf(address: JsonObject): String? {
    val country = address["addressCountry"].items().firstOrNull() ?: return null
    val written = country.text() ?: (country as? JsonObject)?.let { it.text("identifier") ?: it.text("name") }
    return written?.takeIf { Regex("[A-Za-z]{2}").matches(it) }?.uppercase()
}

private fun addressLineOf(address: JsonObject): String? =
    listOfNotNull(
        address.text("streetAddress"),
        listOfNotNull(address.text("postalCode"), address.text("addressLocality")).joinToString(" ").ifEmpty { null },
        address.text("addressRegion"),
    ).joinToString(", ").ifEmpty { null }?.let(::decodeEntities)

private fun eventStatusOf(event: JsonObject) = event.text("eventStatus")?.substringAfterLast('/')?.substringAfterLast(':')

private fun imageUrlOf(image: JsonElement): String? = image.text() ?: (image as? JsonObject)?.let { it.text("url") ?: it.text("contentUrl") }

object SchemaOrg {
    fun looksLikeSchemaOrgEvent(text: String) = jsonLdNodesIn(text).events.isNotEmpty()

    fun jsonLdOf(text: String): String = JsonArray(jsonLdBlocksIn(text)).toString()

    fun read(text: String, options: ConvertOptions = ConvertOptions()): OpenEvnt {
        val language = options.language
        val graph = jsonLdNodesIn(text)
        val events = graph.events
        val main = events.firstOrNull() ?: throw IllegalArgumentException("No schema.org event found in this page")
        val name = main.text("name")?.let(::decodeEntities)
        val showings = events.filter { it.text("name")?.let(::decodeEntities) == name }

        val occurrences = showings.mapNotNull { showing ->
            val (start, end) = parseWrittenRange(showing.text("startDate"), showing.text("endDate"), options.timeZoneId)
            if (start == null && end == null) return@mapNotNull null
            Occurrence(
                start = start,
                end = end?.takeIf { it != start },
                status = if (showings.size > 1 && eventStatusOf(showing) == "EventCancelled") Occurrence.Status.Cancelled else null,
            )
        }.distinct()

        val components = mutableListOf<Component>()
        val venueComponents = mutableListOf<Component>()
        var venueName: String? = null
        var address: String? = null
        var countryCode: String? = null

        for (location in graph.resolvedValuesOf(main, "location")) {
            location.text()?.let { venueName = venueName ?: decodeEntities(it) }
            val place = location as? JsonObject ?: continue
            if (place.isOfType("VirtualLocation")) {
                place.text("url")?.let { components += linkTo(it, place.text("name")?.let(::decodeEntities), language) }
                continue
            }
            if (place.isOfType("PostalAddress")) {
                address = address ?: addressLineOf(place)
                countryCode = countryCode ?: countryCodeOf(place)
                continue
            }
            venueName = venueName ?: place.text("name")?.let(::decodeEntities)
            val placeAddress = graph.resolvedValuesOf(place, "address").firstOrNull()
            address = address ?: placeAddress?.text()?.let(::decodeEntities) ?: (placeAddress as? JsonObject)?.let(::addressLineOf)
            countryCode = countryCode ?: (placeAddress as? JsonObject)?.let(::countryCodeOf)
            if (venueComponents.none { it is Component.Coordinates }) coordinatesOf(place)?.let { venueComponents += it }
        }

        val venue = Venue(
            name = textIn(language, venueName),
            address = address,
            countryCode = countryCode,
            components = venueComponents.orNullIfEmpty(),
        ).takeIf { it != Venue() }

        main.text("url")?.takeIf { it != options.id }?.let { components += linkTo(it, null, language) }
        graph.resolvedValuesOf(main, "offers").filterIsInstance<JsonObject>().mapNotNull { offer -> offer.text("url")?.let { it to offer.text("name") } }
            .distinctBy { it.first }
            .filter { (url, _) -> components.none { it is Component.Link && it.url == url } }
            .forEach { (url, offerName) -> components += linkTo(url, offerName?.let(::decodeEntities), language) }

        graph.resolvedValuesOf(main, "image").firstNotNullOfOrNull(::imageUrlOf)?.let { url ->
            components += Component.SplashMedia(media = Media(sources = listOf(Media.Source(url))), roles = listOf("background", "poster"))
        }

        main.text("description")?.let(::plainTextOfHtml)?.takeIf { it.isNotEmpty() }?.let { components += plainText(it, language) }

        main.text("inLanguage")?.takeIf { LANGUAGE_TAG.matches(it) }?.let {
            components += Component.Languages(listOf(Component.Languages.Language(it)))
        }

        val statuses = showings.map(::eventStatusOf)
        return OpenEvnt(
            id = options.documentId(),
            name = textIn(language, name) ?: mapOf(language to "Untitled Event"),
            status = when {
                statuses.all { it == "EventCancelled" } -> OpenEvnt.Status.Cancelled
                eventStatusOf(main) == "EventPostponed" -> OpenEvnt.Status.Postponed
                else -> null
            },
            venue = venue,
            occurrences = occurrences.orNullIfEmpty(),
            components = components.orNullIfEmpty(),
        )
    }
}

package blue.deniz.vantage.core

import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class DownloadedVenueMap(val geoJson: String, val map: VenueMap)

fun parseVenueMapGeoJsonText(text: String): VenueMap? =
    try {
        parseVenueMapGeoJson(Json.parseToJsonElement(text))
    } catch (_: SerializationException) {
        null
    }

suspend fun HttpClient.downloadVenueMap(url: String): DownloadedVenueMap? =
    try {
        val text = getOk(url).bodyAsText()
        parseVenueMapGeoJsonText(text)?.let { DownloadedVenueMap(text, it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

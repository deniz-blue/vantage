package blue.deniz.vantage.storage

import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.VenueMapSource
import blue.deniz.vantage.core.downloadVenueMap
import blue.deniz.vantage.core.mapSource
import blue.deniz.vantage.core.parseVenueMapGeoJson
import blue.deniz.vantage.core.parseVenueMapGeoJsonText
import directory.evnt.Venue
import io.ktor.client.HttpClient
import kotlin.time.Clock

class VenueMaps(private val database: VantageDatabase, private val client: HttpClient, private val clock: Clock = Clock.System) {
    private val downloads get() = database.venueMapDownloads()
    private val downloadedSinceStart = mutableMapOf<String, VenueMap>()

    suspend fun readWithoutNetwork(venue: Venue): VenueMap? = when (val source = venue.mapSource) {
        null -> null
        is VenueMapSource.Inline -> parseVenueMapGeoJson(source.geoJson)
        is VenueMapSource.Download -> downloadedSinceStart[source.url]
            ?: downloads.findNewestFrom(source.url)?.let { parseVenueMapGeoJsonText(it.geoJson) }
    }

    suspend fun download(venue: Venue, eventId: String?): VenueMap? {
        val source = venue.mapSource as? VenueMapSource.Download ?: return null
        val downloaded = client.downloadVenueMap(source.url) ?: return null
        downloadedSinceStart[source.url] = downloaded.map
        if (eventId != null && database.events().findEvent(eventId) != null) {
            downloads.upsert(VenueMapDownloadEntity(eventId, source.url, downloaded.geoJson, clock.now()))
        }
        return downloaded.map
    }
}

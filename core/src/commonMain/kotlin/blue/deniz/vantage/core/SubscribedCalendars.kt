package blue.deniz.vantage.core

import directory.evnt.OpenEvnt
import directory.evnt.convert.ConvertOptions
import directory.evnt.convert.ICalendar
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
sealed interface SubscribedCalendar {
    @Serializable
    @SerialName("ical")
    data class Link(val url: String) : SubscribedCalendar

    @Serializable
    @SerialName("device")
    data class OnDevice(val calendarId: Long) : SubscribedCalendar

    @Serializable
    @SerialName("store")
    data class Store(val url: String) : SubscribedCalendar {
        companion object {
            fun of(address: String) = Store(SmallsyncAccess(address).normalizedStoreUrl)
        }
    }

    companion object {
        fun linkFromAddress(address: String): Link? {
            val text = address.trim().replaceFirst(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://")
            return if (isHttpUrl(text)) Link(text) else null
        }
    }
}

data class CalendarEntry(val uid: String, val event: OpenEvnt)

data class CalendarContents(val name: String?, val entries: List<CalendarEntry>)

data class DeviceCalendar(val id: Long, val name: String, val account: String?, val color: Int?)

interface DeviceCalendars {
    fun hasPermission(): Boolean

    suspend fun list(): List<DeviceCalendar>

    suspend fun read(calendarId: Long, from: Instant, until: Instant, options: ConvertOptions): List<CalendarEntry>
}

sealed interface CalendarLinkAnswer {
    data class ICalendar(val contents: CalendarContents) : CalendarLinkAnswer

    data object OpenEvntIndex : CalendarLinkAnswer

    data object SmallsyncStore : CalendarLinkAnswer
}

class CalendarLinkReader(private val client: HttpClient) {
    suspend fun read(link: SubscribedCalendar.Link, within: ClosedRange<LocalDate>, options: ConvertOptions): CalendarLinkAnswer {
        val text = client.getOk(link.url).bodyAsText()
        return when {
            ICalendar.looksLikeICalendar(text) -> CalendarLinkAnswer.ICalendar(
                CalendarContents(
                    ICalendar.calendarName(text),
                    ICalendar.readEntries(text, within, options).map { CalendarEntry(it.uid, it.event) },
                ),
            )
            text.trimStart().startsWith("{") -> jsonAnswerOf(link, text)
            else -> unknownFormat(link)
        }
    }

    private fun unknownFormat(link: SubscribedCalendar.Link): Nothing =
        failure(EventError.Kind.UnknownFormat, "${link.url} is not an iCalendar file or a smallsync store")

    private fun jsonAnswerOf(link: SubscribedCalendar.Link, text: String): CalendarLinkAnswer {
        val body = parseJsonObject(text, link.url)
        return when {
            body["\$type"].stringOrNull() == SMALLSYNC_TYPE -> CalendarLinkAnswer.SmallsyncStore
            "version" in body && "items" in body -> CalendarLinkAnswer.OpenEvntIndex
            else -> unknownFormat(link)
        }
    }
}

package blue.deniz.vantage.core

import directory.evnt.convert.ConvertOptions
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class CalendarLinkReaderTest {
    private val within = LocalDate(2026, 1, 1)..LocalDate(2027, 1, 1)

    private val link = SubscribedCalendar.Link("https://example.com/feed")

    private suspend fun answerTo(body: String) =
        CalendarLinkReader(FakeServer(mapOf(link.url to { respond(body) })).client).read(link, within, ConvertOptions())

    @Test
    fun anICalendarFileIsReadAsCalendarEntries() = runTest {
        val answer = answerTo(
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//test//EN\r\nBEGIN:VEVENT\r\nUID:lecture@uni\r\nDTSTAMP:20261101T000000Z\r\n" +
                "DTSTART:20261110T100000Z\r\nDTEND:20261110T110000Z\r\nSUMMARY:Lecture\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n",
        )
        assertEquals(listOf("lecture@uni"), assertIs<CalendarLinkAnswer.ICalendar>(answer).contents.entries.map { it.uid })
    }

    @Test
    fun anOpenEvntIndexIsRecognizedSoItCanBeConverted() = runTest {
        assertEquals(CalendarLinkAnswer.OpenEvntIndex, answerTo("""{"version":1,"items":[{"href":"/events/1.evnt.json"}]}"""))
    }

    @Test
    fun aSmallsyncStoreIsRecognizedSoItCanBeFollowed() = runTest {
        assertEquals(CalendarLinkAnswer.SmallsyncStore, answerTo("""{"${'$'}type":"blue.deniz.smallsync#0","uuid":"u1","sse":false}"""))
    }

    @Test
    fun aServersRetryAfterComesWithTheFailure() = runTest {
        val server = FakeServer(mapOf(link.url to { respond("slow down", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "7200")) }))
        val before = Clock.System.now()

        val failed = assertFailsWith<EventException> { CalendarLinkReader(server.client).read(link, within, ConvertOptions()) }

        assertTrue(assertNotNull(failed.retryNotBefore) - before in 2.hours..2.hours + 1.minutes)
    }

    @Test
    fun aStoresRetryAfterComesWithTheFailure() = runTest {
        val url = "https://example.com/s/party"
        val server = FakeServer(mapOf("$url/pull?since=0&types=event" to { respond("{}", HttpStatusCode.ServiceUnavailable, headersOf(HttpHeaders.RetryAfter, "600")) }))
        val before = Clock.System.now()

        val failed = assertFailsWith<SmallsyncException> { SmallsyncClient(server.client).pull(SmallsyncAccess(url), since = 0, types = listOf("event")) }

        assertTrue(assertNotNull(failed.retryNotBefore) - before in 10.minutes..11.minutes)
    }

    @Test
    fun aLinkThatIsNoneOfThoseFails() = runTest {
        assertFailsWith<EventException> { answerTo("<html></html>") }
        assertFailsWith<EventException> { answerTo("""{"hello":"world"}""") }
    }
}

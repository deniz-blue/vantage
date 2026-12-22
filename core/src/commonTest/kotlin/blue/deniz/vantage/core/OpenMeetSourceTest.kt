package blue.deniz.vantage.core

import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val PAGE = "https://platform.openmeet.net/events/walk-abc123"
private const val DATA = "https://api.openmeet.net/api/events/walk-abc123"
private const val ANSWER = """{"slug":"walk-abc123","name":"Winter Walk","status":"published","startDate":"2026-12-26T16:00:00.000Z","timeZone":"Europe/Vilnius"}"""

class OpenMeetSourceTest {
    @Test
    fun openMeetLinksBecomeTheOpenMeetSource() {
        for (link in listOf(PAGE, "$PAGE/", DATA, EventsLink.shareLinkTo(EventSource.OpenMeet("walk-abc123"))!!)) {
            val event = recognizeLink(link)
            assertEquals(EventSource.OpenMeet("walk-abc123"), event?.source, link)
            assertEquals(EventFormat.OpenMeet, event?.format, link)
        }
        assertEquals(EventSource.Http("https://platform.openmeet.net/groups/walkers"), recognizeLink("https://platform.openmeet.net/groups/walkers")?.source)
    }

    @Test
    fun theEventIsReadFromTheApiWithTheSiteTenant() = runTest {
        var tenant: String? = null
        val server = FakeServer(
            mapOf(
                DATA to { request ->
                    tenant = request.headers["x-tenant-id"]
                    respond(ANSWER)
                },
            ),
        )

        val event = server.resolver().resolve(ResolvedEvent(source = EventSource.OpenMeet("walk-abc123"), format = EventFormat.OpenMeet))

        assertNull(event.error)
        assertEquals(mapOf("en" to "Winter Walk"), event.data?.name)
        assertEquals(PAGE, event.data?.id)
        assertEquals("lsdfaopkljdfs", tenant)
    }
}

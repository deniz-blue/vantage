package blue.deniz.vantage.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class DiscordTimeTest {
    private val seconds = 1798902245L
    private val vilnius = TimeZone.of("Europe/Vilnius")
    private val now = Instant.fromEpochSeconds(seconds)

    private fun format(style: Char, zone: TimeZone = vilnius) = DiscordTime.format(seconds, style, zone, now)

    @Test
    fun everyDateStyleReadsInTheReadersZone() {
        assertEquals("17:04", format('t'))
        assertEquals("17:04:05", format('T'))
        assertEquals("02/01/2027", format('d'))
        assertEquals("2 January 2027", format('D'))
        assertEquals("2 January 2027 at 17:04", format('f'))
        assertEquals("Saturday, 2 January 2027 at 17:04", format('F'))
    }

    @Test
    fun theClockMovesWithTheZone() {
        assertEquals("10:04", format('t', TimeZone.of("America/New_York")))
    }

    @Test
    fun relativeStyleCountsFromNow() {
        fun relative(distance: Long) = DiscordTime.format(seconds + distance, 'R', vilnius, now)
        assertEquals("30 seconds ago", relative(-30))
        assertEquals("in 2 hours", relative(7_200))
        assertEquals("yesterday", relative(-86_400))
        assertEquals("tomorrow", relative(86_400))
        assertEquals("in 3 days", relative(86_400 * 3))
        assertEquals("in 2 months", relative(86_400 * 70))
        assertEquals("2 years ago", relative(-86_400 * 800))
        assertEquals("now", relative(0))
        assertEquals("in 1 hour", relative(3_600))
    }

    @Test
    fun theFallbackIsUtc() {
        assertEquals("2 January 2027 at 15:04 UTC", DiscordTime.fallbackText(seconds))
    }
}

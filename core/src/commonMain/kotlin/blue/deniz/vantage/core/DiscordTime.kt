package blue.deniz.vantage.core

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DayOfWeekNames
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.toLocalDateTime

object DiscordTime {
    const val LATEST_UNIX_SECOND = 8_640_000_000_000L

    private val relativeUnits = listOf("year" to 31_536_000L, "month" to 2_592_000L, "day" to 86_400L, "hour" to 3_600L, "minute" to 60L, "second" to 1L)
    private val namedRelatives = mapOf(
        "year" to Triple("last year", "this year", "next year"),
        "month" to Triple("last month", "this month", "next month"),
        "day" to Triple("yesterday", "today", "tomorrow"),
        "hour" to Triple(null, "this hour", null),
        "minute" to Triple(null, "this minute", null),
        "second" to Triple(null, "now", null),
    )

    fun fallbackText(seconds: Long): String = format(seconds, 'f', TimeZone.UTC, Instant.fromEpochSeconds(seconds)) + " UTC"

    fun format(seconds: Long, style: Char, zone: TimeZone, now: Instant): String {
        if (style == 'R') return relative(seconds - now.epochSeconds)
        val time = Instant.fromEpochSeconds(seconds).toLocalDateTime(zone)
        fun two(value: Int) = value.toString().padStart(2, '0')
        val clock = "${two(time.hour)}:${two(time.minute)}"
        val longDate = "${time.day} ${MonthNames.ENGLISH_FULL.names[time.month.ordinal]} ${time.year}"
        return when (style) {
            't' -> clock
            'T' -> "$clock:${two(time.second)}"
            'd' -> "${two(time.day)}/${two(time.month.ordinal + 1)}/${time.year}"
            'D' -> longDate
            'F' -> "${DayOfWeekNames.ENGLISH_FULL.names[time.dayOfWeek.ordinal]}, $longDate at $clock"
            else -> "$longDate at $clock"
        }
    }

    private fun relative(distance: Long): String {
        val (unit, size) = relativeUnits.firstOrNull { abs(distance) >= it.second } ?: relativeUnits.last()
        val count = (distance.toDouble() / size).roundToLong()
        val (past, present, future) = namedRelatives.getValue(unit)
        val named = when {
            count < 0 -> past
            count == 0L -> present
            else -> future
        }
        if (named != null && (count in -1..1)) return named
        val plural = if (abs(count) == 1L) unit else "${unit}s"
        return if (count > 0) "in $count $plural" else "${abs(count)} $plural ago"
    }
}

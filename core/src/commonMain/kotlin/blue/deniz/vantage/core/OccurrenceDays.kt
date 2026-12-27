package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.PartialDate
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

fun Occurrence.lastDayIn(timeZone: TimeZone): LocalDate? {
    val start = start ?: return null
    val end = when (val end = end) {
        is PartialDate.Day -> return end.toLocalDate()
        is PartialDate.Time -> end
        else -> return null
    }
    val local = end.startInstant.toLocalDateTime(timeZone)
    val endsAtMidnight = local.time == LocalTime(0, 0) && end.startInstant > start.startInstant
    return if (endsAtMidnight) local.date.minus(DatePeriod(days = 1)) else local.date
}

fun Occurrence.daysIn(timeZone: TimeZone): ClosedRange<LocalDate>? {
    val first = when (val start = start) {
        is PartialDate.Day -> start.toLocalDate()
        is PartialDate.Time -> start.startInstant.toLocalDateTime(timeZone).date
        else -> return null
    }
    return first..maxOf(first, lastDayIn(timeZone) ?: first)
}

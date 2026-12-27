package directory.evnt.convert

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

private const val MAX_PERIODS = 20_000

private val SUPPORTED_PARTS = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "BYSETPOS", "WKST")

private fun LocalDate.lengthOfMonth() = LocalDate(year, month, 1).let { it.daysUntil(it.plus(1, DateTimeUnit.MONTH)) }

private fun daysOfMonth(year: Int, month: Int) = (1..LocalDate(year, month, 1).lengthOfMonth()).map { LocalDate(year, month, it) }

private fun LocalDate.lengthOfYear() = LocalDate(year, 1, 1).daysUntil(LocalDate(year + 1, 1, 1))

private fun <Item> List<Item>.atPosition(position: Int) = getOrNull(if (position > 0) position - 1 else size + position)

internal data class WeekdayRule(val ordinal: Int?, val day: DayOfWeek) {
    fun matches(date: LocalDate, countedWithinYear: Boolean): Boolean {
        if (date.dayOfWeek != day) return false
        if (ordinal == null) return true
        val position = if (countedWithinYear) date.dayOfYear else date.day
        val length = if (countedWithinYear) date.lengthOfYear() else date.lengthOfMonth()
        return ordinal == (position - 1) / 7 + 1 || ordinal == -((length - position) / 7 + 1)
    }
}

internal data class RecurrenceRule(
    val frequency: Frequency,
    val interval: Int = 1,
    val count: Int? = null,
    val lastDate: LocalDate? = null,
    val byDay: List<WeekdayRule> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val bySetPosition: List<Int> = emptyList(),
    val weekStartsOn: DayOfWeek = DayOfWeek.MONDAY,
) {
    enum class Frequency(val unit: DateTimeUnit.DateBased) {
        Daily(DateTimeUnit.DAY), Weekly(DateTimeUnit.WEEK), Monthly(DateTimeUnit.MONTH), Yearly(DateTimeUnit.YEAR)
    }

    fun datesFrom(start: LocalDate, until: LocalDate): Sequence<LocalDate> = sequence {
        var emitted = 0
        for (period in 0 until MAX_PERIODS) {
            val anchor = start.plus(period.toLong() * interval, frequency.unit)
            if (anchor.minus(1, frequency.unit) > until) return@sequence
            for (date in datesInPeriod(start, anchor).filter { it >= start }) {
                if (lastDate != null && date > lastDate) return@sequence
                if (count != null && emitted >= count) return@sequence
                yield(date)
                emitted++
            }
        }
    }

    private fun datesInPeriod(start: LocalDate, anchor: LocalDate): List<LocalDate> {
        val days = when (frequency) {
            Frequency.Daily -> listOf(anchor)
            Frequency.Weekly -> {
                val weekStart = anchor.minus((anchor.dayOfWeek.isoDayNumber - weekStartsOn.isoDayNumber + 7) % 7, DateTimeUnit.DAY)
                (0..6).map { weekStart.plus(it, DateTimeUnit.DAY) }
            }
            Frequency.Monthly -> daysOfMonth(anchor.year, anchor.month.number)
            Frequency.Yearly -> (1..12).flatMap { daysOfMonth(anchor.year, it) }
        }
        val namesDays = byDay.isNotEmpty() || byMonthDay.isNotEmpty()
        val months = byMonth.ifEmpty { if (frequency == Frequency.Yearly && !namesDays) listOf(start.month.number) else emptyList() }
        val countedWithinYear = frequency == Frequency.Yearly && byMonth.isEmpty()
        val matching = days.filter { date ->
            (months.isEmpty() || date.month.number in months) &&
                (byMonthDay.isEmpty() || date.day in byMonthDay || date.day - date.lengthOfMonth() - 1 in byMonthDay) &&
                (byDay.isEmpty() || byDay.any { it.matches(date, countedWithinYear) }) &&
                (namesDays || isOnTheStartsDay(date, start))
        }
        return if (bySetPosition.isEmpty()) matching else bySetPosition.mapNotNull { matching.atPosition(it) }.distinct().sorted()
    }

    private fun isOnTheStartsDay(date: LocalDate, start: LocalDate) = when (frequency) {
        Frequency.Daily -> true
        Frequency.Weekly -> date.dayOfWeek == start.dayOfWeek
        Frequency.Monthly, Frequency.Yearly -> date.day == start.day
    }

    companion object {
        private val WEEKDAY = Regex("""([+-]?\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)""")
        private val WEEKDAYS = mapOf(
            "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY, "TH" to DayOfWeek.THURSDAY,
            "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
        )

        fun parse(value: String, parseDate: (String) -> LocalDate?): RecurrenceRule? {
            val parts = value.split(';').filter { it.isNotBlank() }
                .associate { it.substringBefore('=').trim().uppercase() to it.substringAfter('=', "").trim().uppercase() }
            if (!SUPPORTED_PARTS.containsAll(parts.keys)) return null
            val frequency = Frequency.entries.find { it.name.uppercase() == parts["FREQ"] } ?: return null

            fun numbers(key: String): List<Int>? = parts[key]?.split(',')?.map { it.toIntOrNull() ?: return null }.orEmpty()
            fun positive(key: String): Int? = parts[key]?.toIntOrNull()?.takeIf { it > 0 }

            val byDay = parts["BYDAY"]?.split(',')?.map { entry ->
                val (ordinal, name) = WEEKDAY.matchEntire(entry)?.destructured ?: return null
                WeekdayRule(ordinal.takeIf { it.isNotEmpty() }?.toInt(), WEEKDAYS.getValue(name))
            }.orEmpty()
            val byMonthDay = numbers("BYMONTHDAY") ?: return null
            val countsNoWeekdays = frequency == Frequency.Daily || frequency == Frequency.Weekly
            if (countsNoWeekdays && byDay.any { it.ordinal != null }) return null
            if (frequency == Frequency.Weekly && byMonthDay.isNotEmpty()) return null
            if (listOf("INTERVAL", "COUNT").any { it in parts && positive(it) == null }) return null

            return RecurrenceRule(
                frequency = frequency,
                interval = positive("INTERVAL") ?: 1,
                count = positive("COUNT"),
                lastDate = parts["UNTIL"]?.let { parseDate(it) ?: return null },
                byDay = byDay,
                byMonthDay = byMonthDay,
                byMonth = numbers("BYMONTH") ?: return null,
                bySetPosition = numbers("BYSETPOS") ?: return null,
                weekStartsOn = parts["WKST"]?.let { WEEKDAYS[it] ?: return null } ?: DayOfWeek.MONDAY,
            )
        }
    }
}

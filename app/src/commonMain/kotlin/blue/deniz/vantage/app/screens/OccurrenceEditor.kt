package blue.deniz.vantage.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.DatePickerState
import blue.deniz.vantage.app.mondayFirstCalendarLocale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.BottomSheet
import blue.deniz.vantage.ui.BottomSheetScope
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.app.ui.EventFormatting
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.ListRowHeight
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.RemoveButton
import blue.deniz.vantage.ui.SegmentedControl
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.FieldFrame
import blue.deniz.vantage.ui.InputShape
import blue.deniz.vantage.ui.inputOutline
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.ui.SheetTitle
import blue.deniz.vantage.core.TypedTimeOfDay
import blue.deniz.vantage.core.localDateOrNull
import blue.deniz.vantage.core.withDatePrecision
import blue.deniz.vantage.core.withDefaultEnd
import blue.deniz.vantage.core.withLocalDate
import blue.deniz.vantage.core.withStart
import blue.deniz.vantage.core.withEndTimeOfDay
import blue.deniz.vantage.core.withTimeOfDay
import blue.deniz.vantage.core.withTimeZone
import blue.deniz.vantage.core.timeZoneDisplayName
import blue.deniz.vantage.core.withoutTimeOfDay
import directory.evnt.Occurrence
import directory.evnt.PartialDate
import kotlin.time.Instant
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.toLocalDateTime

private val TIME_BOX_WIDTH = 116.dp
private val MONTH_BOX_HEIGHT = 48.dp
private const val MONTHS_PER_ROW = 3

private val PRECISION_OPTIONS = listOf(
    PartialDate.Precision.Day to "Day",
    PartialDate.Precision.Month to "Month",
    PartialDate.Precision.Year to "Year",
)

private enum class DateEnd { Start, End }

private fun PartialDate.shownPrecision() = if (precision == PartialDate.Precision.Time) PartialDate.Precision.Day else precision

private fun EventFormatting.wallClockTime(date: PartialDate) = (date as? PartialDate.Time)?.let { formatClock(LocalTime(it.hour, it.minute)) }

private fun EventFormatting.wallClockDate(date: PartialDate) = date.localDateOrNull()?.let(::formatDay) ?: formatDate(date)

@Composable
fun BottomSheetScope.OccurrenceEditor(
    occurrence: Occurrence,
    formatting: EventFormatting,
    defaultTimeZoneId: String,
    now: Instant,
    onChange: (Occurrence) -> Unit,
    onDelete: (() -> Unit)?,
    onDone: () -> Unit,
    displayLanguage: String,
    timeZoneSuggestions: TimeZoneSuggestions,
    doneLabel: String = "Done",
) {
    val timeZoneId = occurrence.start?.timeZoneId ?: defaultTimeZoneId
    val start = occurrence.start ?: PartialDate.Day(now.toLocalDateTime(TimeZone.of(timeZoneId)).date, timeZoneId)
    var pickingTimeZone by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf<DateEnd?>(null) }
    var pickingTime by rememberSaveable { mutableStateOf<DateEnd?>(null) }
    if (pickingTimeZone) {
        TimeZonePickerBody("Time Zone", timeZoneId, now, displayLanguage, timeZoneSuggestions, onBack = { pickingTimeZone = false }) { picked ->
            pickingTimeZone = false
            onChange(occurrence.copy(start = start.withTimeZone(picked), end = occurrence.end?.withTimeZone(picked)))
        }
        return
    }
    ScrollingBody {
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            OccurrenceForm(
                occurrence, start, timeZoneId, now, formatting, onChange, onDelete, onDone, doneLabel,
                onPickDate = { pickingDate = it },
                onPickTime = { pickingTime = it },
                onPickTimeZone = { pickingTimeZone = true },
            )
        }
    }
    OccurrenceDatePickerSheet(occurrence, start, pickingDate, onClose = { pickingDate = null }, onChange)
    OccurrenceTimePickerSheet(occurrence, start, pickingTime, onClose = { pickingTime = null }, onChange)
}

private fun Occurrence.dateAt(which: DateEnd, shownStart: PartialDate) = if (which == DateEnd.Start) shownStart else end

private fun Occurrence.withDateAt(which: DateEnd, shownStart: PartialDate, date: PartialDate) =
    if (which == DateEnd.Start) withStart(date) else copy(start = shownStart, end = date)

@Composable
private fun OccurrenceDatePickerSheet(occurrence: Occurrence, start: PartialDate, picking: DateEnd?, onClose: () -> Unit, onChange: (Occurrence) -> Unit) {
    BottomSheet(item = picking, onDismiss = onClose) { which ->
        val date = occurrence.dateAt(which, start) ?: return@BottomSheet
        fun pick(picked: PartialDate) {
            onClose()
            onChange(occurrence.withDateAt(which, start, picked))
        }
        val title = if (which == DateEnd.Start) "Start Date" else "End Date"
        when (date.shownPrecision()) {
            PartialDate.Precision.Day -> DayPicker(title, date.localDateOrNull()!!) { pick(date.withLocalDate(it)) }
            PartialDate.Precision.Month -> MonthPicker(title, date.year, (date as PartialDate.Month).month) { year, month ->
                pick(PartialDate.Month(year, month ?: 1, date.timeZoneId))
            }
            else -> MonthPicker(title, date.year, null) { year, _ -> pick(PartialDate.Year(year, date.timeZoneId)) }
        }
    }
}

@Composable
private fun OccurrenceTimePickerSheet(occurrence: Occurrence, start: PartialDate, picking: DateEnd?, onClose: () -> Unit, onChange: (Occurrence) -> Unit) {
    BottomSheet(item = picking, onDismiss = onClose) { which ->
        val date = occurrence.dateAt(which, start) ?: return@BottomSheet
        val current = date as? PartialDate.Time
        val startTime = start as? PartialDate.Time
        TimePickerBody(
            title = if (which == DateEnd.Start) "Start Time" else "End Time",
            hour = current?.hour ?: startTime?.hour?.plus(1)?.coerceAtMost(23) ?: DEFAULT_START_HOUR,
            minute = current?.minute ?: startTime?.minute ?: 0,
        ) { hour, minute ->
            onClose()
            if (which == DateEnd.End) onChange(occurrence.copy(start = start).withEndTimeOfDay(hour, minute))
            else onChange(occurrence.withDateAt(which, start, date.withTimeOfDay(hour, minute)))
        }
    }
}

@Composable
private fun ColumnScope.OccurrenceForm(
    occurrence: Occurrence,
    start: PartialDate,
    timeZoneId: String,
    now: Instant,
    formatting: EventFormatting,
    onChange: (Occurrence) -> Unit,
    onDelete: (() -> Unit)?,
    onDone: () -> Unit,
    doneLabel: String,
    onPickDate: (DateEnd) -> Unit,
    onPickTime: (DateEnd) -> Unit,
    onPickTimeZone: () -> Unit,
) {
    val end = occurrence.end
    SheetTitle(formatting.occurrenceText(occurrence.copy(start = start)).headline)
    SegmentedControl(
        PRECISION_OPTIONS,
        selected = start.shownPrecision(),
        onSelect = { onChange(occurrence.copy(start = start).withDatePrecision(it)) },
    )
    DateRow(
        "Starts",
        start,
        formatting,
        onPickDate = { onPickDate(DateEnd.Start) },
        onPickTime = { onPickTime(DateEnd.Start) },
        onClearTime = { onChange(occurrence.copy(start = start.withoutTimeOfDay(), end = end?.withoutTimeOfDay())) },
    )
    if (end == null) {
        PickerBox("Ends", "Add End", onClick = { onChange(occurrence.copy(start = start).withDefaultEnd()) }, placeholder = true)
    } else {
        DateRow(
            "Ends",
            end,
            formatting,
            onPickDate = { onPickDate(DateEnd.End) },
            onPickTime = { onPickTime(DateEnd.End) },
            onClearTime = { onChange(occurrence.copy(end = end.withoutTimeOfDay())) },
            onRemove = { onChange(occurrence.copy(end = null)) },
        )
    }
    PickerBox("Time Zone", timeZoneDisplayName(TimeZone.of(timeZoneId), now), onClick = onPickTimeZone)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onDelete != null) TextButton(onClick = onDelete) { Text("Remove Date", color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.weight(1f))
        Button(doneLabel, onClick = onDone, primary = true)
    }
}

private const val DEFAULT_START_HOUR = 18

@Composable
internal fun DateRow(
    label: String,
    date: PartialDate,
    formatting: EventFormatting,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onClearTime: () -> Unit,
    onRemove: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PickerBox(label, formatting.wallClockDate(date), onPickDate, Modifier.weight(1f), onClear = onRemove, isError = isError)
        if (date.shownPrecision() == PartialDate.Precision.Day) {
            val time = formatting.wallClockTime(date)
            PickerBox(
                "Time",
                time ?: "Add Time",
                onPickTime,
                Modifier.width(TIME_BOX_WIDTH),
                placeholder = time == null,
                onClear = if (time != null) onClearTime else null,
            )
        }
    }
}

@Composable
internal fun PickerBox(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: Boolean = false,
    onClear: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    FieldFrame(label, modifier.fillMaxWidth(), isError = isError) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = ListRowHeight)
                .inputOutline(focused = false, isError = isError)
                .clip(InputShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onClick)
                .padding(start = Spacing.sm, end = if (onClear == null) Spacing.sm else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                value,
                Modifier.weight(1f),
                color = if (placeholder) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (onClear != null) RemoveButton("Clear $label", onClear)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(title: String, initial: LocalDate, onPick: (LocalDate) -> Unit) {
    val initialMillis = initial.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
    val pickerState = remember { DatePickerState(locale = mondayFirstCalendarLocale, initialSelectedDateMillis = initialMillis) }
    val currentOnPick by rememberUpdatedState(onPick)
    LaunchedEffect(pickerState) {
        snapshotFlow { pickerState.selectedDateMillis }
            .filterNotNull()
            .filter { it != initialMillis }
            .collect { currentOnPick(Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date) }
    }
    PickerSheetColumn {
        PickerHeader(title, onBack = null)
        DatePicker(pickerState, title = null, headline = null, showModeToggle = false, colors = DatePickerDefaults.colors(containerColor = BottomSheetDefaults.ContainerColor))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimePickerBody(title: String, hour: Int, minute: Int, onPick: (hour: Int, minute: Int) -> Unit) {
    var pickerState by remember { mutableStateOf(TimePickerState(hour, minute, is24Hour = true)) }
    val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf<TypedTimeOfDay?>(null) }
    var selectionToApply by remember { mutableStateOf<TimePickerSelectionMode?>(null) }
    LaunchedEffect(focus) { focus.requestFocus() }
    LaunchedEffect(pickerState) {
        selectionToApply?.let { pickerState.selection = it }
        selectionToApply = null
    }

    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
            onPick(pickerState.hour, pickerState.minute)
            return true
        }
        val selection = selectionToApply ?: pickerState.selection
        val shown = TypedTimeOfDay(pickerState.hour, pickerState.minute, typingMinute = selection == TimePickerSelectionMode.Minute)
        val current = typed?.takeIf { it.copy(firstDigit = null) == shown } ?: shown
        val char = event.utf16CodePoint.toChar()
        val next = when {
            char.isDigit() -> current.plusDigit(char.digitToInt())
            char == ':' -> current.typingMinuteNext()
            else -> return false
        }
        typed = next
        pickerState = TimePickerState(next.hour, next.minute, is24Hour = true)
        selectionToApply = TimePickerSelectionMode.Minute.takeIf { next.typingMinute }
        return true
    }

    PickerSheetColumn {
        PickerHeader(title, onBack = null) {
            Button("Set", onClick = { onPick(pickerState.hour, pickerState.minute) }, primary = true)
        }
        TimePicker(pickerState, Modifier.align(Alignment.CenterHorizontally).onKeyEvent(::onKey).focusRequester(focus).focusTarget())
    }
}

@Composable
private fun MonthPicker(title: String, initialYear: Int, initialMonth: Int?, onPick: (year: Int, month: Int?) -> Unit) = PickerSheetColumn {
    var year by remember { mutableIntStateOf(initialYear) }
    PickerHeader(title, onBack = null) {
        if (initialMonth == null) Button("Set", onClick = { onPick(year, null) }, primary = true)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(AppIcons.ChevronLeft, "Previous Year", onClick = { year-- })
        Text(year.toString(), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        IconButton(AppIcons.ChevronRight, "Next Year", onClick = { year++ })
    }
    if (initialMonth == null) return@PickerSheetColumn
    for (row in MonthNames.ENGLISH_ABBREVIATED.names.withIndex().chunked(MONTHS_PER_ROW)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            for ((index, name) in row) {
                val month = index + 1
                val selected = year == initialYear && month == initialMonth
                Text(
                    name,
                    Modifier
                        .weight(1f)
                        .heightIn(min = MONTH_BOX_HEIGHT)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onPick(year, month) }
                        .padding(vertical = Spacing.md),
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PickerSheetColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.md), content = content)
}

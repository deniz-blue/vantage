package blue.deniz.vantage.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import blue.deniz.vantage.app.DEFAULT_TIME_OF_DAY_FOR_DAY_ONLY_STARTS
import blue.deniz.vantage.app.ui.UNTITLED_EVENT

import blue.deniz.vantage.storage.HiddenCalendarEvent

import blue.deniz.vantage.ui.LoadingSpinner
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.app.rememberCalendarPermissionRequest
import blue.deniz.vantage.app.rememberNotificationPermissionRequest
import blue.deniz.vantage.app.rememberAppLabel
import blue.deniz.vantage.app.BuildInfo
import blue.deniz.vantage.ui.CheckBoxIcon
import blue.deniz.vantage.ui.ToggleSwitch
import blue.deniz.vantage.ui.SheetTitle
import kotlinx.datetime.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.SectionTitle
import blue.deniz.vantage.ui.TextInput
import blue.deniz.vantage.core.DeviceCalendar
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.timeZoneDisplayName
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import kotlinx.serialization.SerializationException
import kotlinx.coroutines.launch
import blue.deniz.vantage.storage.counts
import blue.deniz.vantage.storage.BackupCounts
import blue.deniz.vantage.storage.Backup
import blue.deniz.vantage.app.rememberSaveTextFile
import blue.deniz.vantage.app.rememberOpenTextFile
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import io.ktor.http.parseUrl
import androidx.compose.ui.platform.LocalUriHandler
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.CalendarSync
import blue.deniz.vantage.app.DEFAULT_CONTENT_LANGUAGE
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.contentLanguage
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.app.ThemeAccent
import blue.deniz.vantage.ui.BottomSheet
import blue.deniz.vantage.app.ui.LocalPendingUploads
import blue.deniz.vantage.app.ui.MapCredits
import blue.deniz.vantage.app.ui.accentColor
import blue.deniz.vantage.app.ui.isWallpaperAccentAvailable
import blue.deniz.vantage.ui.BottomSheetFrame
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.LocalTabBarHeight
import blue.deniz.vantage.ui.backdropSource
import blue.deniz.vantage.ui.LocalBackdrop
import blue.deniz.vantage.ui.ContentUnderOverlay
import blue.deniz.vantage.ui.MenuItem
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Text
import kotlinx.datetime.TimeZone
import blue.deniz.vantage.ui.ContentMaxWidth
import kotlinx.coroutines.flow.flow

internal enum class SettingsSheet { Language, TimeZone, MyLocation }

private data class AppLink(val label: String, val url: String)

private val APP_LINKS = listOf(
    AppLink("Bug Reports / Feedback", "https://github.com/deniz-blue/vantage/issues"),
    AppLink("Beta Testers Group", "https://groups.google.com/g/tsxlt"),
    AppLink("App on Google Play Store", "https://play.google.com/store/apps/details?id=lt.tsx.vantage"),
)

@Composable
fun SettingsScreen(state: AppState) {
    val settings = state.settings
    val tagCount = collectAcrossSession("tags", null) { state.store.observeTags() }
    val followedStoreCount = collectAcrossSession("followed stores", state.store) { state.store.observeFollowedStores() }?.size ?: 0
    val zone = settings.timeZone

    SettingsPage("Settings") {
        SettingsHeading("App", top = Spacing.sm)
        if (state.backgroundChecks != null) {
            SubpageRow("Notifications", AppIcons.Bell, supporting = if (settings.anyNotificationsOn) "On" else "Off") {
                state.navigator.open(Route.NotificationSettings)
            }
        }
        SubpageRow("Home Screen", AppIcons.Home, supporting = tileCountLabel(settings.homeTiles.size)) { state.navigator.open(Route.HomeSettings) }
        ListRow(
            "Appearance",
            leading = { ColorDot(MaterialTheme.colorScheme.primary) },
            onClick = { state.navigator.open(Route.AppearanceSettings) },
            trailing = { Icon(AppIcons.ChevronRight) },
        )
        SubpageRow(
            "Language & Region",
            AppIcons.World,
            supporting = "${contentLanguage(settings.contentLanguage).autonym} · ${zone.id.substringAfterLast('/').replace('_', ' ')}",
        ) { state.navigator.open(Route.LanguageAndRegionSettings) }

        SettingsHeading("Events")
        if (state.calendars.deviceCalendars != null || state.phoneCalendarCopy != null) {
            SubpageRow("Phone Calendars", AppIcons.Calendar, supporting = calendarCountLabel(settings.subscribedCalendars.count { it is SubscribedCalendar.OnDevice })) {
                state.navigator.open(Route.PhoneCalendarSettings)
            }
        }
        SubpageRow("Following", AppIcons.Rss, supporting = calendarCountLabel(settings.subscribedCalendars.count { it is SubscribedCalendar.Link } + followedStoreCount)) {
            state.navigator.open(Route.FollowingSettings)
        }
        SubpageRow("Tags", AppIcons.Tag, supporting = tagCount?.size?.let(::tagCountLabel)) { state.navigator.open(Route.TagSettings) }

        SettingsHeading("Data")
        state.storeSync?.let { sync ->
            val reading = collectAcrossSession("store sync status", sync) { sync.observeStatusReadings() }
            val status = reading?.status
            SubpageRow(
                "Sync",
                AppIcons.Cloud,
                supporting = when {
                    reading == null -> null
                    status == null -> "Off"
                    else -> "${storeLabel(status.storeUrl).substringBefore('/')} · ${status.problem ?: if (status.lastSyncedAt == null) "Not Synced Yet" else "Up to Date"}"
                },
            ) { state.navigator.open(Route.SyncSettings) }
        }
        val uploads = LocalPendingUploads.current.values
        if (uploads.isNotEmpty()) {
            val refused = uploads.count { it.isStuck }
            val waiting = uploads.size - refused
            SubpageRow(
                "Uploads",
                AppIcons.WorldUpload,
                supporting = listOfNotNull("$waiting Waiting".takeIf { waiting > 0 }, "$refused Refused".takeIf { refused > 0 }).joinToString(" · "),
            ) { state.navigator.open(Route.Uploads) }
        }
        SubpageRow("Backup", AppIcons.Database) { state.navigator.open(Route.BackupSettings) }

        Column(Modifier.padding(top = Spacing.md * 2)) {
            SubpageRow("About", AppIcons.Info) { state.navigator.open(Route.About) }
            SubpageRow("Developer Tools", AppIcons.Code) { state.navigator.open(Route.DeveloperTools) }
            ListRow("Run Setup Again", icon = AppIcons.Refresh, onClick = { state.navigator.open(Route.Setup) })
        }
        MapCredits(Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.md, top = Spacing.lg))
    }
}

@Composable
internal fun LanguageAndRegionRows(state: AppState, openSheet: (SettingsSheet) -> Unit) {
    val settings = state.settings
    val now = state.now
    val language = settings.contentLanguage
    ListRow(
        "Content Language",
        icon = AppIcons.Language,
        supporting = contentLanguage(language).autonymWithEnglishName,
        onClick = { openSheet(SettingsSheet.Language) },
    )
    if (language != DEFAULT_CONTENT_LANGUAGE) {
        ListRow("Use English", icon = AppIcons.ArrowUp, onClick = { settings.changeContentLanguage(DEFAULT_CONTENT_LANGUAGE) })
    }

    val zone = settings.timeZone
    val detected = settings.detectedTimeZone
    ListRow(
        "Time Zone",
        icon = AppIcons.World,
        supporting = timeZoneDisplayName(zone, now),
        onClick = { openSheet(SettingsSheet.TimeZone) },
    )
    if (settings.chosenTimeZone != null) {
        ListRow(
            "Use Detected: ${timeZoneDisplayName(detected, now)}",
            icon = AppIcons.ArrowUp,
            onClick = { settings.changeTimeZone(detected) },
        )
    }

    ListRow(
        "My Location",
        icon = AppIcons.MapPin,
        supporting = settings.myLocation?.name ?: "From Time Zone",
        onClick = { openSheet(SettingsSheet.MyLocation) },
    )
}

@Composable
internal fun LanguageAndRegionSheets(state: AppState, openSheet: SettingsSheet?, onDismiss: () -> Unit) {
    val settings = state.settings
    BottomSheetFrame(visible = openSheet == SettingsSheet.Language, onDismiss = onDismiss) {
        LanguagePickerBody("Content Language", listOf(settings.contentLanguage), suggestedCodes = listOf(DEFAULT_CONTENT_LANGUAGE)) { picked ->
            onDismiss()
            settings.changeContentLanguage(picked)
        }
    }
    BottomSheetFrame(visible = openSheet == SettingsSheet.TimeZone, onDismiss = onDismiss) {
        TimeZonePickerBody(
            "Time Zone",
            settings.timeZone.id,
            state.now,
            state.preferredLanguages.first(),
            TimeZoneSuggestions(homeZoneId = settings.detectedTimeZone.id),
        ) { picked ->
            onDismiss()
            settings.changeTimeZone(TimeZone.of(picked))
        }
    }
    MyLocationSheet(state, openSheet == SettingsSheet.MyLocation, onDismiss = onDismiss)
}

@Composable
fun AppearanceSettingsScreen(state: AppState) {
    SettingsPage("Appearance", onBack = { state.navigator.goBack() }) {
        ListSection(title = "Accent") {
            AccentRows(state.settings.themeAccent, onPick = state.settings::changeThemeAccent)
        }
    }
}

@Composable
fun LanguageAndRegionSettingsScreen(state: AppState) {
    var openSheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }
    SettingsPage("Language & Region", onBack = { state.navigator.goBack() }) {
        LanguageAndRegionRows(state) { openSheet = it }
    }
    LanguageAndRegionSheets(state, openSheet, onDismiss = { openSheet = null })
}

private val START_REMINDER_LEAD_CHOICES = listOf(1.days, 3.hours, 1.hours, 15.minutes)

private enum class NotificationSheet { StartReminderLeads, DayOnlyStartReminderTime }

private fun startReminderLeadLabel(lead: Duration) = when {
    lead.inWholeDays > 0 -> plural(lead.inWholeDays, "Day")
    lead.inWholeHours > 0 -> plural(lead.inWholeHours, "Hour")
    else -> plural(lead.inWholeMinutes, "Minute")
}

private fun plural(count: Long, unit: String) = if (count == 1L) "1 $unit" else "$count ${unit}s"

private fun startReminderLeadsLabel(leads: Set<Duration>): String {
    if (leads.isEmpty()) return "Off"
    val labels = leads.sortedDescending().map(::startReminderLeadLabel)
    return (if (labels.size == 1) labels.single() else labels.dropLast(1).joinToString(", ") + " and " + labels.last()) + " Before"
}

@Composable
fun NotificationSettingsScreen(state: AppState) {
    val settings = state.settings
    val reminders = settings.startReminders
    var openSheet by remember { mutableStateOf<NotificationSheet?>(null) }
    var refused by remember { mutableStateOf(false) }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val requestPermission = rememberNotificationPermissionRequest { granted ->
        refused = !granted
        if (granted) afterPermission?.invoke()
        afterPermission = null
    }
    fun turnOn(change: () -> Unit) {
        afterPermission = change
        requestPermission()
    }
    val errorColor = MaterialTheme.colorScheme.error
    val textColor = MaterialTheme.colorScheme.onSurface

    SettingsPage("Notifications", onBack = { state.navigator.goBack() }) {
        ListSection {
            ListRow(
                "Ongoing Event",
                icon = AppIcons.Broadcast,
                supporting = "Stays in notifications until it ends",
                trailing = { ToggleSwitch(settings.showsOngoingEvent) },
                onClick = {
                    if (settings.showsOngoingEvent) settings.changeShowsOngoingEvent(false)
                    else turnOn { settings.changeShowsOngoingEvent(true) }
                },
            )
        }
        ListSection(Modifier.padding(top = Spacing.md), title = "Reminders") {
            ListRow(
                "Remind Before Start",
                icon = AppIcons.Clock,
                supporting = if (refused) "Android has notifications turned off for Vantage" else startReminderLeadsLabel(reminders.leadsBeforeStart),
                color = if (refused) errorColor else textColor,
                onClick = { openSheet = NotificationSheet.StartReminderLeads },
            )
            ListRow(
                "Events Without a Time",
                icon = AppIcons.Sunny,
                supporting = reminders.timeOfDayForDayOnlyStarts?.let { "${state.formatting.formatClock(it)} That Day" } ?: "Off",
                onClick = { openSheet = NotificationSheet.DayOnlyStartReminderTime },
            )
        }
        ListSection(Modifier.padding(top = Spacing.md), title = "Updates") {
            ChangeNotificationsRow(state)
        }
    }

    BottomSheet(visible = openSheet == NotificationSheet.StartReminderLeads, onDismiss = { openSheet = null }) {
        SheetTitle("Remind Before Start", Modifier.padding(horizontal = Spacing.md))
        ListSection(Modifier.padding(top = Spacing.sm)) {
            for (lead in START_REMINDER_LEAD_CHOICES) {
                val picked = lead in reminders.leadsBeforeStart
                ListRow(
                    startReminderLeadLabel(lead),
                    trailing = { CheckBoxIcon(picked) },
                    onClick = {
                        val leads = settings.startReminders.leadsBeforeStart
                        when {
                            picked -> settings.changeStartReminderLeads(leads - lead)
                            leads.isEmpty() -> turnOn { settings.changeStartReminderLeads(settings.startReminders.leadsBeforeStart + lead) }
                            else -> settings.changeStartReminderLeads(leads + lead)
                        }
                    },
                )
            }
        }
    }

    BottomSheet(visible = openSheet == NotificationSheet.DayOnlyStartReminderTime, onDismiss = { openSheet = null }) {
        val time = reminders.timeOfDayForDayOnlyStarts ?: DEFAULT_TIME_OF_DAY_FOR_DAY_ONLY_STARTS
        TimePickerBody("Events Without a Time", time.hour, time.minute) { hour, minute ->
            openSheet = null
            turnOn { settings.changeDayOnlyStartReminderTime(LocalTime(hour, minute)) }
        }
        if (reminders.timeOfDayForDayOnlyStarts != null) {
            Button(
                "Turn Off",
                onClick = {
                    openSheet = null
                    settings.changeDayOnlyStartReminderTime(null)
                },
                Modifier.fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm),
            )
        }
    }
}

@Composable
fun BackupSettingsScreen(state: AppState) {
    SettingsPage("Backup", onBack = { state.navigator.goBack() }) {
        ListSection {
            BackupRows(state)
        }
    }
}

private fun backupCountsLabel(counts: BackupCounts) = listOf(
    eventCountLabel(counts.events),
    tagCountLabel(counts.tags),
    if (counts.markers == 1) "1 Marker" else "${counts.markers} Markers",
    if (counts.periods == 1) "1 Period" else "${counts.periods} Periods",
).joinToString(" · ")

@Composable
private fun BackupRows(state: AppState) {
    val scope = rememberCoroutineScope()
    var exported by remember { mutableStateOf<BackupCounts?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    val saveFile = rememberSaveTextFile { saved ->
        exportStatus = if (saved) exported?.let { "Saved ${backupCountsLabel(it)}" } else "Couldn't write the file"
    }
    val openFile = rememberOpenTextFile { text ->
        scope.launch {
            importStatus = "Importing…"
            importStatus = try {
                val backup = Backup.fromJson(text)
                state.importBackup(backup)
                "Imported ${backupCountsLabel(backup.counts)}"
            } catch (_: SerializationException) {
                "Not a Vantage backup"
            } catch (_: IllegalArgumentException) {
                "Not a Vantage backup"
            }
        }
    }
    ListRow(
        "Export Data",
        icon = AppIcons.FileUpload,
        supporting = exportStatus ?: "Events, tags, markers, periods and settings in one file",
        onClick = {
            scope.launch {
                val backup = state.exportBackup()
                exported = backup.counts
                saveFile("vantage-${state.today}.json", backup.toJson())
            }
        },
    )
    ListRow(
        "Import Data",
        icon = AppIcons.FileDownload,
        supporting = importStatus ?: "Adds what's in a backup; items it shares with this one are replaced",
        onClick = openFile,
    )
}

@Composable
internal fun ChangeNotificationsRow(state: AppState) {
    val on = state.settings.notifiesAboutChanges
    var refused by remember { mutableStateOf(false) }
    val requestPermission = rememberNotificationPermissionRequest { granted ->
        refused = !granted
        if (granted) state.settings.changeNotifiesAboutChanges(true)
    }
    ListRow(
        "Notify About Changes",
        icon = AppIcons.Bell,
        supporting = if (refused) "Android has notifications turned off for Vantage" else "Checks more often as events get closer",
        color = if (refused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        trailing = { ToggleSwitch(on) },
        onClick = { if (on) state.settings.changeNotifiesAboutChanges(false) else requestPermission() },
    )
}

@Composable
internal fun PhoneCalendarCopyRow(state: AppState, onPermitted: () -> Unit) {
    val on = state.settings.copiesEventsToPhoneCalendar
    var refused by remember { mutableStateOf(false) }
    val requestPermission = rememberCalendarPermissionRequest(writes = true) { granted ->
        refused = !granted
        if (granted) {
            onPermitted()
            state.changeCopiesEventsToPhoneCalendar(true)
        }
    }
    val failure = if (refused) "Android has calendar access turned off for Vantage" else state.phoneCalendarCopyFailure
    ListRow(
        "Copy Events to Phone Calendar",
        icon = AppIcons.Copy,
        supporting = failure ?: "Shows your events in other calendar apps",
        color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        trailing = { ToggleSwitch(on) },
        onClick = { if (on) state.changeCopiesEventsToPhoneCalendar(false) else requestPermission() },
    )
}

private fun tileCountLabel(count: Int) = when (count) {
    0 -> "Empty"
    1 -> "1 Tile"
    else -> "$count Tiles"
}

private fun calendarCountLabel(count: Int) = when (count) {
    0 -> "None"
    1 -> "1 Calendar"
    else -> "$count Calendars"
}

@Composable
fun PhoneCalendarSettingsScreen(state: AppState) {
    val sync = state.calendars
    val subscribed = state.settings.subscribedCalendars
    val device = sync.deviceCalendars
    var permitted by remember { mutableStateOf(device?.hasPermission() == true) }
    val requestPermission = rememberCalendarPermissionRequest { granted -> permitted = granted }
    val deviceCalendars = collectAcrossSession("phone calendars", permitted) { flow { emit(if (permitted) device?.list() else null) } }
    var choosingPhoneCalendars by rememberSaveable { mutableStateOf(false) }

    SettingsPage("Phone Calendars", onBack = { state.navigator.goBack() }) {
        ListSection {
            if (device != null) {
                val listed = deviceCalendars
                when {
                    !permitted -> ListRow(
                        "Allow Calendar Access",
                        icon = AppIcons.Calendar,
                        onClick = requestPermission,
                    )
                    listed == null -> LoadingSpinner()
                    listed.isEmpty() -> ListRow("No Calendars on This Phone", icon = AppIcons.CalendarOff)
                    else -> {
                        val failure = listed.firstNotNullOfOrNull { sync.failures[SubscribedCalendar.OnDevice(it.id)] }
                        val shownCount = listed.count { SubscribedCalendar.OnDevice(it.id) in subscribed }
                        ListRow(
                            "Phone Calendars",
                            icon = AppIcons.Calendar,
                            supporting = failure ?: "$shownCount of ${listed.size} shown",
                            color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            onClick = { choosingPhoneCalendars = true },
                        )
                    }
                }
            }
            if (state.phoneCalendarCopy != null) PhoneCalendarCopyRow(state, onPermitted = { permitted = true })
        }
        CalendarSyncSection(state, subscribed.filterIsInstance<SubscribedCalendar.OnDevice>())
    }

    BottomSheet(visible = choosingPhoneCalendars && !deviceCalendars.isNullOrEmpty(), onDismiss = { choosingPhoneCalendars = false }) {
        PhoneCalendarChecklist(deviceCalendars.orEmpty(), subscribed, sync)
    }
}

@Composable
fun FollowingSettingsScreen(state: AppState) {
    val sync = state.calendars
    val links = state.settings.subscribedCalendars.filterIsInstance<SubscribedCalendar.Link>()
    val stores = collectAcrossSession("followed stores", state.store) { state.store.observeFollowedStores() }.orEmpty()
    var linkAddress by rememberSaveable { mutableStateOf("") }
    var showsLinkProblem by rememberSaveable { mutableStateOf(false) }
    fun unfollow(calendar: SubscribedCalendar) {
        sync.unsubscribe(calendar) { removed -> state.offerUndo("Unfollowed") { sync.restore(removed) } }
    }
    fun newLinkFrom(address: String) = SubscribedCalendar.linkFromAddress(address)?.takeIf { it !in links && SubscribedCalendar.Store.of(it.url) !in stores }
    val link = newLinkFrom(linkAddress)
    val linkProblem = when {
        linkAddress.isBlank() -> null
        SubscribedCalendar.linkFromAddress(linkAddress) == null -> "Calendar links start with https:// or webcal://"
        link == null -> "Already followed"
        else -> null
    }
    fun addLink() {
        val added = newLinkFrom(linkAddress)
        if (added == null) {
            showsLinkProblem = true
            return
        }
        sync.subscribe(added)
        linkAddress = ""
        showsLinkProblem = false
    }

    SettingsPage("Following", onBack = { state.navigator.goBack() }) {
        if (links.isNotEmpty() || stores.isNotEmpty()) ListSection {
            for (followed in links) {
                val name = sync.linkNames[followed]
                FollowedRow(
                    name ?: followed.url,
                    AppIcons.Link,
                    supporting = sync.failures[followed] ?: followed.url.takeIf { name != null },
                    failed = followed in sync.failures,
                    onUnfollow = { unfollow(followed) },
                )
            }
            for (followed in stores) {
                FollowedRow(
                    parseUrl(followed.url)?.host ?: followed.url,
                    AppIcons.Rss,
                    supporting = sync.failures[followed],
                    failed = followed in sync.failures,
                    onUnfollow = { unfollow(followed) },
                )
            }
        }
        Column(
            Modifier.padding(horizontal = Spacing.md).padding(top = if (links.isEmpty() && stores.isEmpty()) 0.dp else Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            TextInput(
                value = linkAddress,
                onValueChange = { linkAddress = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "https://….ics or webcal://…",
                supportingText = "An iCalendar link, like Google Calendar's \"Secret address in iCal format\", or a smallsync store",
                problem = linkProblem,
                showsProblem = showsLinkProblem,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addLink() }),
            )
            link?.let { Button("Follow", onClick = ::addLink, primary = true, modifier = Modifier.fillMaxWidth()) }
        }
        CalendarSyncSection(state, links + stores)
    }
}

@Composable
private fun FollowedRow(title: String, icon: ImageVector, supporting: String?, failed: Boolean, onUnfollow: () -> Unit) {
    ListRow(
        title,
        icon = icon,
        supporting = supporting,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        trailing = { IconButton(AppIcons.Trash, "Unfollow", onClick = onUnfollow) },
    )
}

@Composable
private fun CalendarSyncSection(state: AppState, calendars: List<SubscribedCalendar>) {
    if (calendars.isEmpty()) return
    val sync = state.calendars
    var choosingHiddenEvents by rememberSaveable { mutableStateOf(false) }
    val hidden = collectAcrossSession("hidden calendar events", state.store) { state.store.observeHiddenCalendarEvents() }.orEmpty()
        .filter { it.source.calendar in calendars }
    ListSection(Modifier.padding(top = Spacing.md)) {
        MenuItem(
            "Sync Now",
            onClick = sync::syncAll,
            leadingIcon = AppIcons.Refresh,
            supportingText = sync.lastSyncedAt?.let { synced -> "Last synced at ${state.formatting.formatClock(synced.toLocalDateTime(state.timeZone).time)}" },
            busy = sync.syncing,
        )
        AnimatedVisibility(hidden.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            ListRow(
                "Hidden Events",
                icon = AppIcons.Hidden,
                supporting = eventCountLabel(hidden.size),
                onClick = { choosingHiddenEvents = true },
            )
        }
    }
    BottomSheet(visible = choosingHiddenEvents && hidden.isNotEmpty(), onDismiss = { choosingHiddenEvents = false }) {
        HiddenEventList(state, hidden, sync)
    }
}

@Composable
private fun HiddenEventList(state: AppState, hidden: List<HiddenCalendarEvent>, sync: CalendarSync) {
    val formatting = state.formatting
    Column {
        SectionTitle("Tap to Show Again", Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.sm, bottom = Spacing.xs))
        for (event in hidden) {
            ListRow(
                event.title ?: UNTITLED_EVENT,
                supporting = event.startsAt?.let { formatting.formatDay(it.toLocalDateTime(state.timeZone).date) },
                trailing = { Icon(AppIcons.Hidden, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                enabled = !sync.syncing,
                onClick = { sync.unhide(event.source) },
            )
        }
    }
}

@Composable
internal fun PhoneCalendarChecklist(calendars: List<DeviceCalendar>, subscribed: List<SubscribedCalendar>, sync: CalendarSync) {
    Column {
        for ((account, accountCalendars) in calendars.groupBy { it.account }) {
            SectionTitle(account ?: "This Phone", Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.sm, bottom = Spacing.xs))
            for (calendar in accountCalendars) {
                val subscription = SubscribedCalendar.OnDevice(calendar.id)
                val on = subscription in subscribed
                ListRow(
                    calendar.name,
                    supporting = sync.failures[subscription],
                    color = if (subscription in sync.failures) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    leading = { CalendarColorDot(calendar.color) },
                    trailing = { CheckBoxIcon(on) },
                    onClick = { if (on) sync.unsubscribe(subscription) else sync.subscribe(subscription) },
                )
            }
        }
    }
}

@Composable
internal fun AccentRows(picked: ThemeAccent, onPick: (ThemeAccent) -> Unit) {
    val dark = isSystemInDarkTheme()
    val wallpaperAvailable = isWallpaperAccentAvailable()
    for (accent in ThemeAccent.entries) {
        if (accent == ThemeAccent.Wallpaper && !wallpaperAvailable) continue
        PickerRow(accent.name, supporting = null, selected = accent == picked, onClick = { onPick(accent) }, leading = { ColorDot(accentColor(accent, dark)) })
    }
}

@Composable
internal fun ColorDot(color: Color) {
    Box(Modifier.size(Spacing.md).clip(CircleShape).background(color))
}

@Composable
private fun CalendarColorDot(color: Int?) {
    ColorDot(color?.let(::Color) ?: MaterialTheme.colorScheme.primary)
}

@Composable
fun AboutScreen(state: AppState) {
    val uriHandler = LocalUriHandler.current
    val appLabel = rememberAppLabel()
    SettingsPage("About", onBack = { state.navigator.goBack() }) {
        ListSection {
            for (link in APP_LINKS) {
                ListRow(
                    link.label,
                    onClick = { uriHandler.openUri(link.url) },
                    onLongClick = { state.openLinkActionsSheet(link.url, link.label) },
                    trailing = { Icon(AppIcons.ExternalLink) },
                )
            }
        }
        Text(
            "Flags from Twemoji, CC BY 4.0\nLexend by The Lexend Project Authors, SIL OFL 1.1",
            Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.md),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "$appLabel ${BuildInfo.versionName} (${BuildInfo.versionCode}) · ${BuildInfo.commit}",
            Modifier.padding(start = Spacing.md, end = Spacing.md, top = Spacing.md),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun SettingsPage(
    title: String,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ContentUnderOverlay(overlay = { ScreenHeader(title, onBack = onBack) }, modifier = Modifier.fillMaxSize()) { headerHeight ->
        Column(
            Modifier.fillMaxSize().backdropSource(LocalBackdrop.current).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val bottomInset = if (onBack != null) Modifier.navigationBarsPadding() else Modifier
            Column(
                Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().then(bottomInset).padding(top = headerHeight, bottom = Spacing.md + LocalTabBarHeight.current),
                content = content,
            )
        }
    }
}

@Composable
private fun SettingsHeading(text: String, top: Dp = Spacing.md) {
    SectionTitle(text, Modifier.padding(start = Spacing.md, end = Spacing.md, top = top, bottom = Spacing.xs))
}

@Composable
internal fun SubpageRow(label: String, icon: ImageVector, supporting: String? = null, onClick: () -> Unit) {
    ListRow(label, icon = icon, supporting = supporting, onClick = onClick, trailing = { Icon(AppIcons.ChevronRight) })
}

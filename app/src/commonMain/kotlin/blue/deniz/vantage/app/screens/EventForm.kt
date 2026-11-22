package blue.deniz.vantage.app.screens

import blue.deniz.vantage.app.ui.displayName
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.core.coordinates
import blue.deniz.vantage.core.heldInLanguages
import blue.deniz.vantage.core.withHeldInLanguageToggled
import blue.deniz.vantage.core.withHeldInLanguages
import blue.deniz.vantage.core.CountryTimeZones
import blue.deniz.vantage.ui.LanguageBar
import blue.deniz.vantage.ui.LanguageChips
import directory.evnt.languageToEdit
import directory.evnt.textIn
import directory.evnt.withTextIn
import directory.evnt.writtenLanguages
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.LocalStackDepth
import blue.deniz.vantage.app.OccurrenceSaver
import blue.deniz.vantage.app.OpenEvntSaver
import blue.deniz.vantage.ui.SystemBackHandler
import blue.deniz.vantage.ui.FailureRow
import blue.deniz.vantage.ui.BottomSheet
import blue.deniz.vantage.ui.BottomSheetFrame
import blue.deniz.vantage.ui.MarkdownToolbar
import blue.deniz.vantage.ui.HeaderButton
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.core.backgroundSplashMedia
import blue.deniz.vantage.core.findEventLink
import blue.deniz.vantage.core.withBackgroundSplashMedia
import blue.deniz.vantage.core.withLinkMoved
import directory.evnt.Component
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import directory.evnt.Venue
import directory.evnt.withEditedText
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import blue.deniz.vantage.ui.ContentMaxWidth

private const val NEW_COMPONENT = -1

private fun OpenEvnt.description() = components.orEmpty().filterIsInstance<Component.MarkdownText>().firstOrNull()

private fun OpenEvnt.withComponent(index: Int, component: Component?): OpenEvnt =
    copy(components = components.orEmpty().toMutableList().apply { if (component == null) removeAt(index) else set(index, component) })

private fun PartialDate.nextDay(): PartialDate = when (this) {
    is PartialDate.Day -> PartialDate.Day(toLocalDate().plus(DatePeriod(days = 1)), timeZoneId)
    is PartialDate.Time -> PartialDate.Day(toLocalDate().plus(DatePeriod(days = 1)), timeZoneId).toTime(hour, minute)
    else -> this
}

private fun OpenEvnt.nextOccurrence(today: PartialDate) = Occurrence(start = occurrences?.lastOrNull()?.start?.nextDay() ?: today)

private fun OpenEvnt.hasNoName() = name.values.all { it.isBlank() }

@Composable
internal fun EventForm(
    state: AppState,
    title: String,
    initial: OpenEvnt,
    unchanged: OpenEvnt,
    onDiscard: (OpenEvnt) -> Unit,
    offersImport: Boolean = false,
    sharedLink: String? = null,
    subtitle: String? = null,
    onCancel: (() -> Unit)? = null,
    destinationRow: (@Composable () -> Unit)? = null,
    save: suspend (OpenEvnt) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val preferredLanguages = state.preferredLanguages
    val formatting = state.formatting
    var event by rememberSaveable(initial, stateSaver = OpenEvntSaver) { mutableStateOf(initial) }
    var issues by remember { mutableStateOf(emptyList<String>()) }
    var showsNameProblem by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (event.hasNoName()) nameFocus.requestFocus() }
    var saveError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var editingDate by rememberSaveable { mutableStateOf<Int?>(null) }
    var newDate by rememberSaveable(stateSaver = OccurrenceSaver) { mutableStateOf<Occurrence?>(null) }
    var editingLink by rememberSaveable { mutableStateOf<Int?>(null) }
    var editingRelation by rememberSaveable { mutableStateOf<Int?>(null) }
    var editingCover by rememberSaveable { mutableStateOf(false) }
    var searchingPlace by rememberSaveable { mutableStateOf(false) }
    var editingPlace by rememberSaveable { mutableStateOf(false) }
    var dismissedLinks by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var chosenLanguage by rememberSaveable { mutableStateOf<String?>(null) }
    var nameFocused by remember { mutableStateOf(false) }
    var addingLanguage by rememberSaveable { mutableStateOf(false) }
    var pickingHeldInLanguages by rememberSaveable { mutableStateOf(false) }
    val placeTimeZone = remember(event.venue) { event.venue?.let { CountryTimeZones.ofPlace(it.countryCode, it.coordinates) } }
    val savedEvents = collectAcrossSession("all events", null) { state.store.observeList() }.orEmpty()
    val usedTimeZoneIds = remember(savedEvents) {
        savedEvents.flatMap { it.data?.occurrences.orEmpty() }.mapNotNull { it.start?.timeZoneId }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    val timeZoneSuggestions = TimeZoneSuggestions(
        placeZoneId = placeTimeZone?.id,
        placeName = event.venue?.displayName(preferredLanguages),
        homeZoneId = state.timeZone.id,
        usedZoneIds = usedTimeZoneIds,
    )
    val nameLanguage = chosenLanguage ?: event.name.languageToEdit(preferredLanguages)
    val descriptionLanguage = chosenLanguage ?: event.description()?.content.languageToEdit(preferredLanguages)
    val eventLanguages = (event.name.writtenLanguages() + event.description()?.content.writtenLanguages() + listOfNotNull(chosenLanguage)).distinct()
    val nameText = event.name.textIn(nameLanguage)
    val descriptionText = event.description()?.content.textIn(descriptionLanguage)
    var descriptionEdit by remember { mutableStateOf(TextFieldValue(descriptionText)) }
    val description = descriptionEdit.takeIf { it.text == descriptionText } ?: TextFieldValue(descriptionText, TextRange(descriptionText.length))
    var editingDescription by remember { mutableStateOf(false) }
    fun changeDescription(value: TextFieldValue) {
        descriptionEdit = value
        event = event.withDescriptionIn(descriptionLanguage, value.text)
    }
    val linkInName = findEventLink(nameText)
    val offeredLink = (linkInName ?: sharedLink).takeIf { offersImport && it !in dismissedLinks }

    fun discardIfChanged() {
        if (event.cleaned() != unchanged.cleaned()) onDiscard(event)
    }

    fun close() {
        if (onCancel != null) return onCancel()
        state.navigator.goBack()
        discardIfChanged()
    }
    SystemBackHandler(enabled = true, onBack = ::close)
    val currentDiscardIfChanged by rememberUpdatedState(::discardIfChanged)
    val depth = LocalStackDepth.current
    DisposableEffect(state.navigator, depth) {
        state.navigator.setClearAction(depth) { currentDiscardIfChanged() }
        onDispose {}
    }

    fun submit() {
        if (saving) return
        val cleaned = event.cleaned()
        val nameMissing = cleaned.hasNoName()
        val found = OpenEvnt.issuesOf(cleaned.toJson())
        showsNameProblem = nameMissing
        issues = found.filterNot { nameMissing && it.path.firstOrNull() == "name" }.map(cleaned::describe)
        if (found.isNotEmpty()) {
            if (nameMissing) nameFocus.requestFocus()
            return
        }
        saving = true
        saveError = null
        scope.launch {
            try {
                save(cleaned)
            } catch (error: Exception) {
                saveError = error.message ?: "Couldn't save the event"
            } finally {
                saving = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            ScreenHeader(title, onClose = ::close) {
                HeaderButton("Save", onClick = ::submit, busy = saving)
            }
            subtitle?.let { FormSubtitle(it) }
            val problems = issues + listOfNotNull(saveError)
            AnimatedVisibility(problems.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    FailureRow(problems.joinToString("\n"), onRetry = null, Modifier.widthIn(max = ContentMaxWidth).padding(horizontal = Spacing.md))
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()) {
                    NameField(
                        event,
                        nameLanguage,
                        preferredLanguages,
                        nameFocus,
                        isError = showsNameProblem && event.hasNoName(),
                        onFocusChange = { nameFocused = it },
                        onChange = { event = it },
                    )
                    AnimatedContent(
                        offeredLink,
                        transitionSpec = { fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90)) },
                    ) { link ->
                        if (link == null) return@AnimatedContent
                        LinkImportCard(
                            state,
                            link,
                            onAddAsLink = {
                                dismissedLinks += link
                                val name = if (link == linkInName) event.name.withTextIn(nameLanguage, nameText.replace(link, "").trim()) else event.name
                                event = event.copy(name = name, components = event.components.orEmpty() + Component.Link(url = link))
                            },
                            onDismiss = { dismissedLinks += link },
                        )
                    }
                    destinationRow?.let { row -> ListSection(Modifier.padding(top = Spacing.md)) { row() } }
                    ListSection(Modifier.padding(top = Spacing.md), title = "Time & Place") {
                        StatusRow(event.status, onSelect = { event = event.copy(status = it) })
                    }
                    ListSection(Modifier.padding(top = Spacing.sm)) {
                        DateRows(
                            event.occurrences.orEmpty(),
                            formatting,
                            deviceTimeZoneId = state.timeZone.id,
                            onEdit = { editingDate = it },
                            onRemove = { event = event.withOccurrence(it, null) },
                            onAdd = { newDate = event.nextOccurrence(PartialDate.Day(state.today, placeTimeZone?.id ?: state.timeZone.id)) },
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.sm)) {
                        PlaceRow(
                            event.venue,
                            state.preferredLanguages,
                            onEdit = { editingPlace = true },
                            onRemove = { event = event.copy(venue = null) },
                            onAdd = { searchingPlace = true },
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.md), title = "Details") {
                        DescriptionField(
                            description,
                            onChange = ::changeDescription,
                            onEditingChange = { editingDescription = it },
                            onLinkClick = state::openLinkActionsSheet,
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.sm)) {
                        HeldInLanguagesRow(
                            event.heldInLanguages(),
                            onEdit = { pickingHeldInLanguages = true },
                            onRemove = { event = event.withHeldInLanguages(emptyList()) },
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.sm)) {
                        CoverImageRow(
                            event.backgroundSplashMedia(),
                            state.preferredLanguages,
                            onEdit = { editingCover = true },
                            onRemove = { event = event.withBackgroundSplashMedia(null) },
                            onAdd = { editingCover = true },
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.md), title = "Links") {
                        LinkRows(
                            event.links(),
                            state.preferredLanguages,
                            onEdit = { editingLink = it },
                            onRemove = { event = event.withComponent(it, null) },
                            onMove = { from, to -> event = event.copy(components = event.components.orEmpty().withLinkMoved(from, to)) },
                            onAdd = { editingLink = NEW_COMPONENT },
                            onLongPress = state::openLinkActionsSheet,
                        )
                    }
                    ListSection(Modifier.padding(top = Spacing.md), title = "Related") {
                        RelatedRows(
                            state,
                            event,
                            onEdit = { editingRelation = it },
                            onRemove = { event = event.withComponent(it, null) },
                            onAdd = { editingRelation = NEW_COMPONENT },
                        )
                    }
                    Spacer(Modifier.navigationBarsPadding().height(Spacing.xl))
                }
            }
            AnimatedVisibility(nameFocused && !editingDescription, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                LanguageBar(eventLanguages, nameLanguage, onEdit = { chosenLanguage = it }, onAdd = { addingLanguage = true })
            }
            AnimatedVisibility(editingDescription, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                MarkdownToolbar(description, ::changeDescription) {
                    LanguageChips(eventLanguages, descriptionLanguage, onEdit = { chosenLanguage = it }, onAdd = { addingLanguage = true })
                }
            }
        }

        BottomSheetFrame(visible = pickingHeldInLanguages, onDismiss = { pickingHeldInLanguages = false }) {
            LanguagePickerBody("Languages", event.heldInLanguages(), suggestedCodes = preferredLanguages + eventLanguages) { event = event.withHeldInLanguageToggled(it) }
        }

        BottomSheetFrame(visible = addingLanguage, onDismiss = { addingLanguage = false }) {
            LanguagePickerBody("Add Language", selectedCodes = emptyList(), suggestedCodes = event.heldInLanguages() + preferredLanguages - eventLanguages.toSet()) {
                chosenLanguage = it
                addingLanguage = false
            }
        }

        val editedOccurrence = editingDate?.let { index -> event.occurrences.orEmpty().getOrNull(index)?.let { IndexedValue(index, it) } }
        BottomSheetFrame(item = editedOccurrence, onDismiss = { editingDate = null }) { (index, occurrence) ->
            key(index) {
                OccurrenceEditor(
                    occurrence = occurrence,
                    formatting = formatting,
                    defaultTimeZoneId = state.timeZone.id,
                    now = state.now,
                    onChange = { event = event.withOccurrence(index, it) },
                    onDelete = {
                        editingDate = null
                        event = event.withOccurrence(index, null)
                    },
                    onDone = { editingDate = null },
                    displayLanguage = preferredLanguages.first(),
                    timeZoneSuggestions = timeZoneSuggestions,
                )
            }
        }

        BottomSheetFrame(item = newDate, onDismiss = { newDate = null }) { occurrence ->
            OccurrenceEditor(
                occurrence = occurrence,
                formatting = formatting,
                defaultTimeZoneId = state.timeZone.id,
                now = state.now,
                onChange = { newDate = it },
                onDelete = null,
                onDone = {
                    newDate = null
                    event = event.copy(occurrences = event.occurrences.orEmpty() + occurrence)
                },
                displayLanguage = preferredLanguages.first(),
                timeZoneSuggestions = timeZoneSuggestions,
                doneLabel = "Add",
            )
        }

        BottomSheet(item = editingLink, onDismiss = { editingLink = null }) { index ->
            val link = event.components?.getOrNull(index) as? Component.Link
            key(index) {
                LinkForm(link, preferredLanguages) { saved ->
                    editingLink = null
                    event = if (link == null) event.copy(components = event.components.orEmpty() + saved) else event.withComponent(index, saved)
                }
            }
        }

        RelatedEventSheet(state, event, editingRelation, onDismiss = { editingRelation = null }) { index, saved ->
            editingRelation = null
            event = if (index == null) event.copy(components = event.components.orEmpty() + saved) else event.withComponent(index, saved)
        }

        BottomSheet(visible = editingCover, onDismiss = { editingCover = false }) {
            CoverImageForm(event.backgroundSplashMedia(), preferredLanguages) { saved ->
                editingCover = false
                event = event.withBackgroundSplashMedia(saved)
            }
        }

        BottomSheetFrame(item = event.venue.takeIf { editingPlace }, onDismiss = { editingPlace = false }) { venue ->
            PlaceForm(
                venue,
                preferredLanguages,
                onChange = { event = event.copy(venue = it) },
                onSearch = {
                    editingPlace = false
                    searchingPlace = true
                },
                onDone = { editingPlace = false },
            )
        }

        PlaceSearchSheet(
            visible = searchingPlace,
            title = "Place",
            state = state,
            onDismiss = { searchingPlace = false },
            onPick = {
                searchingPlace = false
                event = event.copy(venue = it)
            },
            onNewPlace = { name ->
                searchingPlace = false
                event = event.copy(venue = Venue(name = null.withEditedText(preferredLanguages, name)))
                editingPlace = true
            },
            currentSpot = event.venue?.coordinates,
        )
    }
}

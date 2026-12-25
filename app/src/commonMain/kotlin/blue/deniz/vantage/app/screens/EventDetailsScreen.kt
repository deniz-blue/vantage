package blue.deniz.vantage.app.screens

import blue.deniz.vantage.ui.ListRowIconGap
import blue.deniz.vantage.core.Languages
import blue.deniz.vantage.core.codesLine
import blue.deniz.vantage.core.heldInLanguages
import blue.deniz.vantage.app.ui.color
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.layout.ContentScale
import blue.deniz.vantage.ui.SystemBackHandler
import blue.deniz.vantage.app.ui.BACKGROUND_DIM_ALPHA
import blue.deniz.vantage.app.ui.OpenEvntImage
import blue.deniz.vantage.app.ui.hasPlaceholder
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.text.font.FontWeight
import blue.deniz.vantage.ui.Spinner
import blue.deniz.vantage.app.ui.EventBackground
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.core.statusOn
import blue.deniz.vantage.core.CalendarMarks
import blue.deniz.vantage.core.nextOrLastOccurrenceAt
import directory.evnt.sortedByStart
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.ui.FailureRow
import blue.deniz.vantage.storage.PendingUploadKind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.app.ui.describe
import blue.deniz.vantage.app.ShareChoices
import blue.deniz.vantage.ui.BottomSheet
import androidx.compose.runtime.saveable.rememberSaveable
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.ui.Card
import blue.deniz.vantage.app.ui.EventFormatting
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.app.ui.LocalMarkdownTimeText
import blue.deniz.vantage.app.ui.MarkdownView
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.SectionTitle
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.core.galleryMedia
import blue.deniz.vantage.core.shownSplashMedia
import blue.deniz.vantage.app.ui.label
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.core.EventError
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.isEditableHere
import blue.deniz.vantage.core.EventsLink
import blue.deniz.vantage.core.DiscordOrganizers
import blue.deniz.vantage.core.DiscordResolved
import blue.deniz.vantage.core.DiscordThreadLink
import blue.deniz.vantage.core.DiscordTime
import blue.deniz.vantage.core.Markdown
import blue.deniz.vantage.core.MarkdownBlock
import blue.deniz.vantage.core.MarkdownEmbed
import blue.deniz.vantage.core.ResolvedEvent
import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.translate
import kotlin.time.Instant
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.draw.alpha
import blue.deniz.vantage.ui.ContentMaxWidth

private val COVER_HEIGHT = 80.dp
private val PULL_STRETCH_AT_THRESHOLD = 160.dp
private const val PULLED_COVER_DIM_ALPHA = 0.25f
private const val EVENT_ART_KEY = "event art"

private data class GalleryImageKey(val index: Int)
private const val REFRESH_PILL_ALPHA = 0.7f
private val REFRESH_PILL_BORDER_WIDTH = 1.dp
private const val COVER_ANIMATION_MILLIS = 300
private val HEADER_SHADOW_ELEVATION = 4.dp
private const val LONG_HEADER_TITLE_LENGTH = 40
private val WIDE_LAYOUT_MIN_WIDTH = 768.dp
private val WIDE_CONTENT_MAX_WIDTH = 1080.dp

fun eventPageKey(id: String) = "event $id"

@Composable
fun EventDetailsScreen(state: AppState, id: String) {
    val event = collectAcrossSession(eventPageKey(id), null) { state.store.observe(id) }
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                state.store.refresh(id)
            } finally {
                refreshing = false
            }
        }
    }

    val current = event
    EventDetailsLayout(
        state,
        current,
        actions = {
            IconButton(AppIcons.DotsVertical, "More", onClick = { current?.let(state::openActionsSheet) ?: state.openActionsSheet(id) })
        },
        tags = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { EventTags(state, id) }
                if (current?.isEditableHere == true) {
                    IconButton(AppIcons.Pencil, "Edit", onClick = { state.navigator.open(Route.EditEvent(id)) })
                }
                ShareButton(state, current)
            }
        },
        changes = {
            PendingUploadRow(state, id)
            UnseenChanges(state, id)
        },
        onRefresh = if (current?.source is EventSource.Remote) ::refresh else null,
        refreshing = refreshing,
    )
}

@Composable
private fun ShareButton(state: AppState, event: ResolvedEvent?) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val link = event?.source?.let(EventsLink::shareLinkTo) ?: return
    IconButton(AppIcons.Share, "Share", onClick = { choosing = true })
    BottomSheet(visible = choosing, onDismiss = { choosing = false }) {
        ShareChoices(state, event, link, onShare = { choosing = false })
    }
}

@Composable
internal fun PendingUploadRow(state: AppState, id: String) {
    val pending = collectAcrossSession("pending upload $id", id) { state.store.observePendingUpload(id) } ?: return
    val scope = rememberCoroutineScope()
    var retrying by remember(id) { mutableStateOf(false) }

    fun retry() {
        if (retrying) return
        retrying = true
        val upload = state.retryUpload(id)
        scope.launch {
            upload.join()
            retrying = false
        }
    }

    if (pending.isStuck) {
        FailureRow("Folio Refused: ${pending.problem}", ::retry, retrying = retrying)
        Button(
            if (pending.kind == PendingUploadKind.Create) "Keep on This Device" else "Discard Edit",
            onClick = { scope.launch { state.store.discardPendingUpload(id) } },
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(AppIcons.CloudOff, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = Spacing.sm)) {
            Text("Not Uploaded", style = MaterialTheme.typography.bodyMedium)
            pending.problem?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        }
        IconButton(AppIcons.Refresh, if (retrying) "Retrying" else "Retry", onClick = ::retry, enabled = !retrying, busy = retrying)
    }
}

@Composable
private fun UnseenChanges(state: AppState, id: String) {
    val formatting = state.formatting
    val unseenByEvent = collectAcrossSession("unseen differences", null) { state.store.observeUnseenDifferences() }
    val unseen = unseenByEvent?.get(id).orEmpty()
    var shown by remember(id) { mutableStateOf(unseen) }
    LaunchedEffect(unseen) {
        if (unseen.isEmpty()) return@LaunchedEffect
        shown = (shown + unseen).distinct()
        state.store.markChangesSeen(id)
    }
    if (shown.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Text("What Changed", style = MaterialTheme.typography.titleSmall)
        for (difference in shown) Text(formatting.describe(difference, state.preferredLanguages), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun EventFromLinkScreen(state: AppState, intent: EventsLink.Intent) {
    val linked = remember(intent) { ResolvedEvent.fromEventsLinkIntent(intent) }
    if (linked == null) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader("Event", onBack = { state.navigator.goBack() })
            Text("No event reference provided.", Modifier.padding(Spacing.md), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    var storedCopy by remember(linked) { mutableStateOf<StoredCopy?>(null) }
    LaunchedEffect(linked) { storedCopy = StoredCopy(state.store.findStoredCopyId(linked)) }
    val copy = storedCopy
    when {
        copy == null -> EventDetailsLayout(state, state.previews.lastResolved(linked))
        copy.id != null -> EventDetailsScreen(state, copy.id)
        else -> RemoteEventDetails(state, linked, onStoredCopyFound = { storedCopy = StoredCopy(it) })
    }
}

private data class StoredCopy(val id: String?)

@Composable
private fun RemoteEventDetails(state: AppState, linked: ResolvedEvent, onStoredCopyFound: (id: String) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var retrying by remember { mutableStateOf(false) }
    val event by produceState(state.previews.lastResolved(linked), linked, attempt) {
        value = state.previews.resolve(linked)
        retrying = false
    }
    LaunchedEffect(event) { event?.let { state.store.findStoredCopyId(it) }?.let(onStoredCopyFound) }
    EventDetailsLayout(state, event, actions = {
        ShareButton(state, event)
        event?.let { resolved -> IconButton(AppIcons.DotsVertical, "More", onClick = { state.openActionsSheet(resolved) }) }
    }, importAction = {
        event?.let { resolved -> AddToMyEventsButton(state, resolved) }
    }, onRefresh = {
        retrying = true
        attempt++
    }, refreshing = retrying)
}

@Composable
private fun AddToMyEventsButton(state: AppState, event: ResolvedEvent) {
    if (event.source == EventSource.Unknown || event.format == EventFormat.Unknown) return
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    Button(
        "Add to My Events",
        busy = adding,
        onClick = {
            adding = true
            scope.launch {
                try {
                    state.navigator.replace(Route.EventDetails(state.store.add(event)))
                } finally {
                    adding = false
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
        primary = event.data?.let { it.statusOn(it.nextOrLastOccurrenceAt(state.now)) } != OpenEvnt.Status.Cancelled,
        enabled = !adding,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun EventDetailsLayout(
    state: AppState,
    event: ResolvedEvent?,
    actions: @Composable RowScope.() -> Unit = {},
    importAction: @Composable () -> Unit = {},
    tags: @Composable () -> Unit = {},
    changes: @Composable () -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
) {
    val formatting = state.formatting
    val marks = rememberCalendarMarks(state, shown = true)
    val splash = remember(event?.data) { event?.data?.shownSplashMedia() }
    var failedSplash by remember { mutableStateOf<Media?>(null) }
    val cover = splash?.takeUnless { it == failedSplash && !it.hasPlaceholder }
    val title = event?.data?.translatedName(state.preferredLanguages) ?: UNTITLED_EVENT.takeIf { event != null }
    val next = remember(event?.data, state.now) { event?.data?.nextOrLastOccurrenceAt(state.now) }
    val nextStatus = next?.let { event?.data?.statusOn(it) }
    val whenNext = next?.let { formatting.relativeWhen(it, nextStatus, state.now) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var titleRowHeight by remember { mutableIntStateOf(0) }
    val coverHeight by animateDpAsState(if (cover != null) COVER_HEIGHT else 0.dp, tween(COVER_ANIMATION_MILLIS))
    val shownCoverHeight = (coverHeight - with(density) { scroll.value.toDp() }).coerceAtLeast(0.dp)
    val pull = rememberPullToRefreshState()
    val pullStretch = PULL_STRETCH_AT_THRESHOLD * pull.distanceFraction.coerceAtLeast(0f)
    val coverDimAlpha = BACKGROUND_DIM_ALPHA + (PULLED_COVER_DIM_ALPHA - BACKGROUND_DIM_ALPHA) * pull.distanceFraction.coerceIn(0f, 1f)
    val gallery = remember(event?.data) { event?.data?.galleryMedia().orEmpty() }
    var viewingImage by remember { mutableStateOf<Int?>(null) }

    SharedTransitionLayout {
        val art = rememberSharedContentState(EVENT_ART_KEY)
        val galleryImageTransition: @Composable (index: Int) -> Modifier = { index ->
            Modifier.sharedElementWithCallerManagedVisibility(rememberSharedContentState(GalleryImageKey(index)), visible = viewingImage != index)
        }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .pullToRefresh(refreshing, pull, enabled = cover != null || onRefresh != null, onRefresh = { onRefresh?.invoke() }),
        ) {
            val wide = maxWidth >= WIDE_LAYOUT_MIN_WIDTH
            val contentWidth = if (wide) WIDE_CONTENT_MAX_WIDTH else ContentMaxWidth
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Spacer(Modifier.statusBarsPadding().height(with(density) { titleRowHeight.toDp() } + coverHeight + pullStretch))
                if (event != null) {
                    EventPageBody(
                        state,
                        event,
                        formatting,
                        marks,
                        state.preferredLanguages,
                        now = state.now,
                        importAction,
                        tags,
                        changes,
                        onRefresh,
                        refreshing,
                        onOpenLinkActions = state::openLinkActionsSheet,
                        gallery = gallery,
                        onOpenImage = { viewingImage = it },
                        galleryImageTransition = galleryImageTransition,
                        wide = wide,
                        modifier = Modifier.widthIn(max = contentWidth).fillMaxWidth().align(Alignment.CenterHorizontally),
                    )
                }
                Spacer(Modifier.navigationBarsPadding().height(Spacing.xl))
            }
            EventPageHeader(
                title = title,
                whenNext = whenNext,
                whenNextIsCancelled = nextStatus == OpenEvnt.Status.Cancelled,
                cover = cover,
                coverHeight = shownCoverHeight + pullStretch,
                refreshPullFraction = if (onRefresh != null) pull.distanceFraction else 0f,
                loading = event == null || refreshing,
                contentWidth = contentWidth,
                onBack = { state.navigator.goBack() },
                onTitleRowHeightChanged = { titleRowHeight = it },
                onCoverClick = { viewingImage = 0 },
                background = {
                    if (cover != null) {
                        AnimatedVisibility(viewingImage == null, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
                            EventBackground(cover, state.preferredLanguages, Modifier.sharedBounds(art, this).fillMaxSize(), dimAlpha = coverDimAlpha, onFailed = { failedSplash = cover })
                        }
                    }
                },
                actions = actions,
            )
            AnimatedVisibility(viewingImage != null, enter = fadeIn(), exit = fadeOut()) {
                EventGalleryViewer(
                    gallery,
                    viewingImage ?: 0,
                    state.preferredLanguages,
                    transitionModifier = { page ->
                        if (cover != null && page == 0) {
                            Modifier.sharedBounds(art, this@AnimatedVisibility)
                        } else {
                            Modifier.sharedElement(rememberSharedContentState(GalleryImageKey(page)), this@AnimatedVisibility)
                        }
                    },
                    onPageChange = { page -> if (viewingImage != null) viewingImage = page },
                    onOpenImageActions = { url -> state.openLinkActionsSheet(url, title = null) },
                    onClose = { viewingImage = null },
                )
            }
        }
    }
}

@Composable
private fun EventPageHeader(
    title: String?,
    whenNext: String?,
    whenNextIsCancelled: Boolean,
    cover: Media?,
    coverHeight: Dp,
    refreshPullFraction: Float,
    loading: Boolean,
    contentWidth: Dp,
    onBack: () -> Unit,
    onTitleRowHeightChanged: (Int) -> Unit,
    onCoverClick: () -> Unit,
    background: @Composable BoxScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val contentColor = if (cover != null) Color.White else MaterialTheme.colorScheme.onSurface
    Box(Modifier.fillMaxWidth().shadow(HEADER_SHADOW_ELEVATION).background(MaterialTheme.colorScheme.surface)) {
        background()
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Box(
                    Modifier.fillMaxWidth().height(coverHeight).clickable(enabled = cover != null, onClickLabel = "View Art", onClick = onCoverClick),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    if (refreshPullFraction > 0f) {
                        Surface(
                            Modifier.padding(top = Spacing.sm).alpha(refreshPullFraction.coerceAtMost(1f)),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.background.copy(alpha = REFRESH_PILL_ALPHA),
                            border = BorderStroke(REFRESH_PILL_BORDER_WIDTH, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            if (loading) {
                                Box(Modifier.padding(Spacing.xs)) { Spinner(IconSize.md) }
                            } else {
                                Text(
                                    if (refreshPullFraction >= 1f) "Release to Refresh" else "Pull to Refresh",
                                    Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier
                        .widthIn(max = contentWidth)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                        .onSizeChanged { onTitleRowHeightChanged(it.height) }
                        .padding(horizontal = Spacing.xs, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    IconButton(AppIcons.ArrowLeft, "Back", onClick = onBack)
                    if (loading) Spinner(IconSize.md, contentColor)
                    Column(Modifier.weight(1f)) {
                        Text(
                            title.orEmpty(),
                            Modifier.fillMaxWidth(),
                            color = contentColor,
                            fontWeight = FontWeight.Bold,
                            style = if (title.orEmpty().length > LONG_HEADER_TITLE_LENGTH) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        )
                        whenNext?.let { Text(it, Modifier.fillMaxWidth(), color = if (whenNextIsCancelled) MaterialTheme.colorScheme.error else if (cover != null) contentColor else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
                    }
                    actions()
                }
            }
        }
    }
}

@Composable
private fun EventPageBody(
    state: AppState,
    event: ResolvedEvent,
    formatting: EventFormatting,
    marks: CalendarMarks,
    preferredLanguages: List<String>,
    now: Instant,
    importAction: @Composable () -> Unit,
    tags: @Composable () -> Unit,
    changes: @Composable () -> Unit,
    onRetry: (() -> Unit)?,
    retrying: Boolean,
    onOpenLinkActions: (url: String, title: String?) -> Unit,
    gallery: List<Media>,
    onOpenImage: (index: Int) -> Unit,
    galleryImageTransition: @Composable (index: Int) -> Modifier,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val data = event.data
    val occurrences = remember(data) { data?.occurrences.orEmpty().sortedByStart() }
    val next = remember(data, now) { data?.nextOrLastOccurrenceAt(now) }
    Column(modifier.padding(top = Spacing.sm)) {
        EventHeadline(data?.statusOn(next)?.takeIf { it != OpenEvnt.Status.Cancelled })
        Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            tags()
            changes()
            event.error?.let { EventErrorRow(it, onRetry, retrying) }
            importAction()
        }
        val links = data?.components.orEmpty().filterIsInstance<Component.Link>()
        val organizers = remember(data) { DiscordOrganizers.of(data?.components.orEmpty()) }
        val discordThread = remember(data) { DiscordThreadLink.of(data?.components.orEmpty()) }
        val related = rememberRelatedEvents(state, event)
        val thumbnails = if (data?.shownSplashMedia() != null) gallery.drop(1) else gallery
        val galleryRow = @Composable {
            if (thumbnails.isNotEmpty()) {
                val skipped = gallery.size - thumbnails.size
                EventGalleryRow(
                    thumbnails,
                    preferredLanguages,
                    { onOpenImage(it + skipped) },
                    Modifier.padding(top = Spacing.md),
                    transitionModifier = { galleryImageTransition(it + skipped) },
                )
            }
        }
        val whenAndWhere = @Composable {
            if (occurrences.isNotEmpty()) ListSection(Modifier.padding(top = Spacing.sm)) {
                OccurrenceRows(state, data?.translatedName(preferredLanguages) ?: UNTITLED_EVENT, data, occurrences, marks)
            }
            data?.venue?.let { venue -> ListSection(Modifier.padding(top = Spacing.sm)) { VenueCard(state, venue, viewedEventId = event.id) } }
        }
        if (wide) {
            Row {
                Column(Modifier.weight(2f)) {
                    whenAndWhere()
                    OrganizerSection(organizers)
                    data?.let { Description(it, preferredLanguages, formatting, now, onOpenLinkActions) }
                    DiscordThreadButton(discordThread) { onOpenLinkActions(it, null) }
                    galleryRow()
                }
                Column(Modifier.weight(1f)) {
                    RelatedSection(state, related, atColumnTop = true)
                    LinkSection(links, preferredLanguages, onOpenLinkActions, atColumnTop = related.isEmpty())
                    DataSection(event, formatting, onOpenLinkActions, atColumnTop = links.isEmpty() && related.isEmpty())
                }
            }
        } else {
            whenAndWhere()
            OrganizerSection(organizers)
            data?.let { Description(it, preferredLanguages, formatting, now, onOpenLinkActions) }
            DiscordThreadButton(discordThread) { onOpenLinkActions(it, null) }
            galleryRow()
            RelatedSection(state, related)
            LinkSection(links, preferredLanguages, onOpenLinkActions)
            DataSection(event, formatting, onOpenLinkActions)
        }
    }
}

@Composable
private fun EventHeadline(status: OpenEvnt.Status?) {
    if (status == null) return
    Text(
        status.label,
        Modifier.padding(horizontal = Spacing.md),
        color = status.color,
        style = MaterialTheme.typography.labelLarge,
    )
}

private fun EventFormatting.relativeWhen(next: Occurrence, status: OpenEvnt.Status?, now: Instant): String? =
    if (status == OpenEvnt.Status.Cancelled) "Cancelled" else listOfNotNull(
        next.start?.let(::localDateOrNull)?.let(::relativeDay),
        formatStartingSoon(next, now, status),
    ).joinToString(" · ").ifEmpty { null }

@Composable
private fun SectionLabel(text: String, atColumnTop: Boolean = false) {
    SectionTitle(text, Modifier.padding(start = Spacing.md, end = Spacing.md, top = if (atColumnTop) 0.dp else Spacing.lg, bottom = Spacing.xs))
}

@Composable
private fun EventErrorRow(error: EventError, onRetry: (() -> Unit)?, retrying: Boolean) {
    FailureRow(
        "${headingOf(error.kind)}: ${error.message}",
        onRetry,
        details = error.issues.orEmpty().map { "${it.path}: ${it.message}" },
        retrying = retrying,
    )
}

private fun headingOf(kind: EventError.Kind) = when (kind) {
    EventError.Kind.Fetch -> "Fetch Error"
    EventError.Kind.JsonParse -> "JSON Parse Error"
    EventError.Kind.Validation -> "Validation Error"
    EventError.Kind.Xrpc -> "XRPC Error"
    EventError.Kind.Parse -> "Parse Error"
    EventError.Kind.UnknownFormat -> "Unknown Format"
    EventError.Kind.Unknown -> "Error"
}

private sealed interface DescriptionText {
    data class Plain(val text: String) : DescriptionText
    data class Formatted(val blocks: List<MarkdownBlock>) : DescriptionText
}

private fun OpenEvnt.descriptionTexts(preferredLanguages: List<String>): List<DescriptionText> {
    val resolved = DiscordResolved.of(components.orEmpty())
    return components.orEmpty().mapNotNull { component ->
        when (component) {
            is Component.PlainText -> component.content.translate(preferredLanguages).takeIf { it.isNotBlank() }?.let(DescriptionText::Plain)
            is Component.MarkdownText -> Markdown.parse(component.content.translate(preferredLanguages), component.flavor, resolved).takeIf { it.isNotEmpty() }?.let(DescriptionText::Formatted)
            else -> null
        }
    }
}

@Composable
private fun Description(
    data: OpenEvnt,
    preferredLanguages: List<String>,
    formatting: EventFormatting,
    now: Instant,
    onOpenLinkActions: (url: String, title: String?) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val texts = remember(data, preferredLanguages) { data.descriptionTexts(preferredLanguages) }
    val languages = remember(data) { data.heldInLanguages() }
    if (texts.isEmpty() && languages.isEmpty()) return
    val timeText = remember(formatting.timeZone, now) { { time: MarkdownEmbed.Time -> DiscordTime.format(time.seconds, time.style, formatting.timeZone, now) } }
    SectionLabel("About")
    SelectionContainer {
        CompositionLocalProvider(LocalMarkdownTimeText provides timeText) {
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                for (text in texts) when (text) {
                    is DescriptionText.Plain -> Text(text.text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    is DescriptionText.Formatted -> MarkdownView(text.blocks, onLinkClick = { url, _ -> uriHandler.openUri(url) }, onLinkLongPress = onOpenLinkActions)
                }
                if (languages.isNotEmpty()) HeldInLanguagesLine(languages)
            }
        }
    }
}

@Composable
private fun HeldInLanguagesLine(codes: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ListRowIconGap)) {
        Icon(AppIcons.Language, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Languages.codesLine(codes), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

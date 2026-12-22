package blue.deniz.vantage.app

import blue.deniz.vantage.app.ui.removal

import blue.deniz.vantage.app.ui.EventRemoval

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import blue.deniz.vantage.app.screens.EventTagPickerBody
import blue.deniz.vantage.app.screens.MarkKind
import blue.deniz.vantage.app.screens.PendingUploadRow
import blue.deniz.vantage.app.screens.PickerHeader
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.BottomSheet
import blue.deniz.vantage.ui.BottomSheetFrame
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.app.ui.EventQrCode
import blue.deniz.vantage.app.ui.EventTitle
import blue.deniz.vantage.ui.MenuItem
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.app.ui.discordSummary
import blue.deniz.vantage.app.ui.markdownSummary
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.EventsLink
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.canUploadToFolio
import blue.deniz.vantage.core.convertedToMark
import blue.deniz.vantage.core.editLink
import blue.deniz.vantage.core.isEditableHere
import blue.deniz.vantage.core.newCalendarMarkId
import blue.deniz.vantage.ui.SystemBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private const val COPIED_LABEL_MILLIS = 2000L

fun actionsSheetEventKey(id: String) = "actions sheet event $id"

@Composable
fun EventActionsSheet(state: AppState) {
    val id = state.actionsSheetEventId
    val stored = id?.let { collectAcrossSession(actionsSheetEventKey(it), null) { state.store.observe(it).filterNotNull() } }
    val scope = rememberCoroutineScope()
    var choosingTags by remember(id) { mutableStateOf(false) }
    LaunchedEffect(state.actionsSheetOpen) { if (state.actionsSheetOpen) choosingTags = false }
    val current = stored ?: state.actionsSheetEvent
    BottomSheetFrame(visible = state.actionsSheetOpen, onDismiss = state::closeActionsSheet) {
        when {
            id != null && current != null -> key(id) {
                if (choosingTags) {
                    EventTagPickerBody(state, setOf(id), onBack = { choosingTags = false })
                } else {
                    ScrollingBody { EventActions(state, id, current, scope, onChooseTags = { choosingTags = true }) }
                }
            }
            current != null -> key(current) { ScrollingBody { EventActions(state, null, current, scope, onChooseTags = {}) } }
        }
    }
}

@Composable
private fun EventActions(state: AppState, id: String?, event: ResolvedEvent, scope: CoroutineScope, onChooseTags: () -> Unit) {
    val share = rememberShareText()
    val formatting = state.formatting
    var refreshing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var uploadProblem by remember { mutableStateOf<String?>(null) }
    var confirmingUpload by remember { mutableStateOf(false) }
    var viewedData by remember { mutableStateOf<String?>(null) }
    val source = event.source
    val shareLink = EventsLink.shareLinkTo(source)
    val isTagged = id?.let { collectAcrossSession("tags of event $it", it) { state.store.observeTagsOf(it).map { tags -> tags.isNotEmpty() } } }
    val pendingUpload = id?.let { collectAcrossSession("pending upload $it", it) { state.store.observePendingUpload(it) } }
    val markId = remember(id) { newCalendarMarkId() }
    val mark = event.convertedToMark(markId, isTagged = isTagged != false)

    SystemBackHandler(enabled = viewedData != null, handlesEscape = true) { viewedData = null }
    EventTitle(event, state.preferredLanguages, Modifier.padding(horizontal = Spacing.md))
    viewedData?.let { text ->
        DataView(text)
        return
    }
    SystemBackHandler(enabled = confirmingUpload && !uploading, handlesEscape = true) { confirmingUpload = false }
    if (id != null && confirmingUpload) {
        FolioUploadConfirmation(
            uploading = uploading,
            problem = uploadProblem,
            onCancel = {
                confirmingUpload = false
                uploadProblem = null
            },
            onUpload = {
                uploading = true
                uploadProblem = null
                scope.launch {
                    try {
                        val uploaded = state.store.uploadToFolio(id)
                        confirmingUpload = false
                        uploaded?.let(EventsLink::shareLinkTo)?.let(share)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        uploadProblem = "Couldn't upload to Folio: ${error.message ?: "no answer"}"
                    } finally {
                        uploading = false
                    }
                }
            },
        )
        return
    }
    Column {
        if (id == null && source != EventSource.Unknown && event.format != EventFormat.Unknown) {
            ActionButton("Add to My Events", AppIcons.Plus, busy = adding) {
                adding = true
                scope.launch {
                    try {
                        val addedId = state.store.add(event)
                        state.closeActionsSheet()
                        if (state.navigator.current is Route.EventFromLink) state.navigator.replace(Route.EventDetails(addedId))
                    } finally {
                        adding = false
                    }
                }
            }
        }
        if (id != null && source is EventSource.Remote) {
            ActionButton("Refresh", AppIcons.Refresh, busy = refreshing) {
                refreshing = true
                scope.launch {
                    try {
                        state.store.refresh(id)
                    } finally {
                        refreshing = false
                    }
                }
            }
        }
        if (event.error != null) {
            event.data?.let { data ->
                ActionButton("View: Resolved Data", AppIcons.Code) { viewedData = data.toJson().toString() }
            }
            event.raw?.let { raw -> ActionButton("View: Raw Data", AppIcons.Code) { viewedData = raw } }
            if (event.format != EventFormat.OpenEvnt) event.raw?.let { raw -> CopyMenuItem("Copy Raw Data") { raw } }
            when (source) {
                is EventSource.Http -> CopyMenuItem("Copy Data URL") { source.url }
                is EventSource.At -> CopyMenuItem("Copy at-uri") { source.uri.toString() }
                else -> {}
            }
        }
        if (id != null) ActionButton("Tags", AppIcons.Tag, onClick = onChooseTags)
        if (shareLink != null) ActionButton("Share", AppIcons.Share) { share(shareLink) }
        if (id != null && pendingUpload != null) {
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { PendingUploadRow(state, id) }
        } else if (id != null && source.canUploadToFolio) {
            ActionButton("Upload to Folio", AppIcons.WorldUpload) {
                confirmingUpload = true
            }
        }
        event.data?.let { data ->
            if (shareLink != null) CopyMenuItem("Copy for Discord") { data.discordSummary(formatting, state.preferredLanguages, shareLink) }
            else CopyMenuItem("Copy Summary") { data.markdownSummary(formatting, state.preferredLanguages) }
        }
        event.editLink?.let { link -> ActionButton("Share Editing Link", AppIcons.UserEdit) { share(link) } }
        if (id != null && event.isEditableHere) {
            ActionButton("Edit", AppIcons.Pencil) {
                state.closeActionsSheet()
                state.navigator.open(Route.EditEvent(id))
            }
        }
        if (id != null && mark != null) {
            val kind = MarkKind.of(mark)
            ActionButton("Convert to ${kind.label}", kind.icon) {
                state.closeActionsSheet()
                state.convertEventToMark(id, mark)
            }
        }
        if (id != null) {
            val removal = source.removal
            ActionButton(removal.action, removal.icon, danger = removal == EventRemoval.Delete) {
                state.closeActionsSheet()
                if ((state.navigator.current as? Route.EventDetails)?.id == id) state.navigator.goBack()
                state.removeEvent(id)
            }
        }
    }
}

@Composable
private fun FolioUploadConfirmation(uploading: Boolean, problem: String?, onCancel: () -> Unit, onUpload: () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Upload to Folio?", style = MaterialTheme.typography.titleMedium)
        Text("Anyone with the link can see it.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End)) {
            Button("Cancel", onClick = onCancel, enabled = !uploading)
            Button(if (problem == null) "Upload" else "Try Again", onClick = onUpload, primary = true, busy = uploading)
        }
    }
}

@Composable
private fun DataView(text: String) {
    val shown = remember(text) { prettyPrintJsonOrNull(text) ?: text }
    CopyMenuItem("Copy") { shown }
    SelectionContainer(Modifier.padding(horizontal = Spacing.md)) {
        Text(shown, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalSerializationApi::class)
private val prettyJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

private fun prettyPrintJsonOrNull(text: String) = try {
    prettyJson.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(text))
} catch (_: IllegalArgumentException) {
    null
}

@Composable
fun LinkActionsSheet(state: AppState) {
    val url = state.linkActionsSheetUrl
    val uriHandler = LocalUriHandler.current
    val share = rememberShareText()
    BottomSheet(visible = state.linkActionsSheetOpen, onDismiss = state::closeLinkActionsSheet) {
        if (url == null) return@BottomSheet
        Column(Modifier.padding(horizontal = Spacing.md)) {
            state.linkActionsSheetTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
            Text(
                url,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Column {
            ActionButton("Open", AppIcons.ExternalLink) {
                state.closeLinkActionsSheet()
                uriHandler.openUri(url)
            }
            key(url) { CopyMenuItem("Copy", text = { url }) }
            ActionButton("Share", AppIcons.Share) {
                state.closeLinkActionsSheet()
                share(url)
            }
        }
    }
}

@Composable
fun ShareChoices(state: AppState, event: ResolvedEvent, link: String, onShare: () -> Unit) {
    val share = rememberShareText()
    var showingQrCode by remember { mutableStateOf(false) }
    if (showingQrCode) {
        PickerHeader("QR Code", onBack = { showingQrCode = false }, Modifier.padding(horizontal = Spacing.md))
        EventQrCode(event, link, state.preferredLanguages)
        return
    }
    Column {
        ActionButton("Share", AppIcons.Share) {
            onShare()
            share(link)
        }
        ActionButton("QR Code", AppIcons.QrCode) { showingQrCode = true }
        CopyMenuItem("Copy Link") { link }
        event.data?.let { data -> CopyMenuItem("Copy for Discord") { data.discordSummary(state.formatting, state.preferredLanguages, link) } }
    }
}

@Composable
fun CopyMenuItem(label: String, supportingText: String? = null, text: () -> String) {
    val feedback = rememberCopyFeedback(label)
    ActionButton(feedback.label, feedback.icon, supportingText = supportingText) { feedback.copy(text()) }
}

class CopyFeedback(val label: String, val icon: ImageVector, val copy: (String) -> Unit)

@Composable
fun rememberCopyFeedback(label: String): CopyFeedback {
    val copy = rememberCopyText()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_LABEL_MILLIS)
            copied = false
        }
    }
    return CopyFeedback(if (copied) "Copied!" else label, if (copied) AppIcons.Check else AppIcons.Copy) { text ->
        copy(text)
        copied = true
    }
}

@Composable
private fun ActionButton(
    label: String,
    icon: ImageVector,
    danger: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    supportingText: String? = null,
    onClick: () -> Unit,
) {
    MenuItem(label, onClick, leadingIcon = icon, supportingText = supportingText, busy = busy, danger = danger, enabled = enabled)
}

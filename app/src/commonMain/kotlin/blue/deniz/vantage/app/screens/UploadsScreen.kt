package blue.deniz.vantage.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.app.ui.LocalPendingUploads
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.storage.PendingUploadEntity
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.Spinner
import kotlinx.coroutines.launch

@Composable
fun UploadsScreen(state: AppState) {
    SettingsPage("Uploads", onBack = { state.navigator.goBack() }) {
        val uploads = LocalPendingUploads.current
        if (uploads.isNotEmpty()) ListSection {
            for (pending in uploads.values) key(pending.eventId) { UploadRow(state, pending) }
        }
    }
}

@Composable
private fun UploadRow(state: AppState, pending: PendingUploadEntity) {
    val id = pending.eventId
    val event = collectAcrossSession(eventPageKey(id), null) { state.store.observe(id) }
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    ListRow(
        event?.data?.translatedName(state.preferredLanguages) ?: UNTITLED_EVENT,
        icon = AppIcons.CloudOff,
        supporting = if (pending.isStuck) "Folio Refused: ${pending.problem}" else "Not Uploaded",
        onClick = { state.navigator.open(Route.EventDetails(id)) },
        trailing = {
            if (retrying) Spinner(IconSize.md)
            else IconButton(AppIcons.Refresh, "Retry", onClick = {
                retrying = true
                val upload = state.retryUpload(id)
                scope.launch {
                    upload.join()
                    retrying = false
                }
            })
        },
    )
}

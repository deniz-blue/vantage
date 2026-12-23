package blue.deniz.vantage.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import blue.deniz.vantage.storage.PendingUploadEntity
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconSize

val LocalPendingUploads = compositionLocalOf<Map<String, PendingUploadEntity>> { emptyMap() }

@Composable
fun PendingUploadIcon(eventId: String?) {
    val pending = eventId?.let { LocalPendingUploads.current[it] } ?: return
    Icon(
        AppIcons.CloudOff,
        Modifier.semantics { contentDescription = if (pending.isStuck) "Upload Refused" else "Not Uploaded" },
        size = IconSize.xs,
        tint = if (pending.isStuck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

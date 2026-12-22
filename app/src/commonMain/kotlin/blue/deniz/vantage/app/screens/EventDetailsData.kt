package blue.deniz.vantage.app.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.app.ui.icon
import blue.deniz.vantage.app.ui.EventFormatting
import blue.deniz.vantage.app.ui.LinkText
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.SectionTitle
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.core.DiscordThreadLink
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.ResolvedEvent
import directory.evnt.Component
import kotlinx.datetime.toLocalDateTime

@Composable
internal fun DataSection(event: ResolvedEvent, formatting: EventFormatting, onOpenLinkActions: (url: String, title: String?) -> Unit, atColumnTop: Boolean = false) {
    val uriHandler = LocalUriHandler.current
    val updatedAt = event.updatedAt?.toLocalDateTime(formatting.timeZone)
    val components = event.data?.components.orEmpty()
    val threadUrl = DiscordThreadLink.of(components)?.url
    val sources = components.filterIsInstance<Component.Source>().filter { it.url != threadUrl }
    SectionTitle("Data", Modifier.padding(start = Spacing.md, end = Spacing.md, top = (if (atColumnTop) 0.dp else Spacing.md) + Spacing.sm, bottom = Spacing.xs))
    Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        DataLine(event.source.icon, "Source", sourceLabelOf(event.source))
        DataLine(AppIcons.Database, "Format", formatLabelOf(event.format))
        DataLine(AppIcons.Clock, "Last Updated", updatedAt?.let { "${formatting.formatDay(it.date)} ${formatting.formatClock(it.time)}" } ?: "Unknown")
    }
    if (sources.isNotEmpty()) ListSection(Modifier.padding(top = Spacing.sm)) {
        for (source in sources) {
            LinkButton(
                LinkText.of(source.url, name = null),
                onClick = { uriHandler.openUri(source.url) },
                onLongClick = { onOpenLinkActions(source.url, null) },
                enabled = true,
            )
        }
    }
}

@Composable
private fun DataLine(icon: ImageVector, label: String, value: String) {
    val style = MaterialTheme.typography.bodyMedium
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(icon, size = IconSize.sm, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("$label:", fontWeight = FontWeight.Bold, style = style)
        Text(value, Modifier.weight(1f, fill = false), style = style)
    }
}

private fun sourceLabelOf(source: EventSource) = when (source) {
    EventSource.Unknown -> "Unknown Source"
    is EventSource.Local -> if (source.isTestEvent) "Test Event" else "Browser/Device"
    is EventSource.At -> "Atmosphere (AT Protocol)"
    is EventSource.Http -> "Internet (HTTP)"
    is EventSource.Folio -> "Internet (Folio)"
    is EventSource.MediaWiki -> "MediaWiki"
    is EventSource.OpenMeet -> "Internet (OpenMeet)"
    is EventSource.WebDav -> "WebDAV"
    is EventSource.Calendar -> when (source.calendar) {
        is SubscribedCalendar.OnDevice -> "Calendar on This Phone"
        is SubscribedCalendar.Link -> "Calendar Link"
        is SubscribedCalendar.Store -> "Followed Store"
    }
}

private fun formatLabelOf(format: EventFormat) = when (format) {
    EventFormat.Unknown -> "Unknown Format"
    EventFormat.OpenEvnt -> "Open Evnt"
    EventFormat.ICalendar -> "iCalendar (ICS)"
    EventFormat.CommunityLexicon -> "Community Lexicon"
    EventFormat.SchemaOrg -> "schema.org"
    EventFormat.OpenMeet -> "OpenMeet"
}

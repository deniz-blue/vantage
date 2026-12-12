package blue.deniz.vantage.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.core.DiscordOrganizer
import blue.deniz.vantage.core.DiscordThreadLink
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Text
import coil3.compose.AsyncImage

private val DISCORD_TILE_SIZE = 40.dp
private const val PATH_SEPARATOR = " › "

@Composable
internal fun OrganizerSection(organizers: List<DiscordOrganizer>) {
    if (organizers.isEmpty()) return
    ListSection(Modifier.padding(top = Spacing.sm), title = "Organized by") {
        for (organizer in organizers) {
            ListRow(
                organizer.name,
                supporting = organizer.username?.let { "@$it" },
                leading = { DiscordImage(organizer.avatarUrl, CircleShape) },
            )
        }
    }
}

@Composable
internal fun DiscordThreadButton(link: DiscordThreadLink?, onLongClick: (url: String) -> Unit) {
    if (link == null) return
    val uriHandler = LocalUriHandler.current
    ListRow(
        "Open in Discord",
        modifier = Modifier.padding(top = Spacing.md),
        supporting = link.path.joinToString(PATH_SEPARATOR).ifEmpty { null },
        leading = { GuildTile(link) },
        trailing = { Icon(AppIcons.ExternalLink, size = IconSize.xs, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = { uriHandler.openUri(link.url) },
        onLongClick = { onLongClick(link.url) },
    )
}

@Composable
private fun GuildTile(link: DiscordThreadLink) {
    val shape = RoundedCornerShape(Radius.sm)
    val initials = link.guildInitials
    val iconUrl = link.guildIconUrl
    when {
        iconUrl != null -> DiscordImage(iconUrl, shape)
        else -> Box(Modifier.size(DISCORD_TILE_SIZE).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            if (initials != null) Text(initials, style = MaterialTheme.typography.labelLarge)
            else Icon(AppIcons.World, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiscordImage(url: String, shape: Shape) {
    AsyncImage(
        url,
        null,
        Modifier.size(DISCORD_TILE_SIZE).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentScale = ContentScale.Crop,
    )
}

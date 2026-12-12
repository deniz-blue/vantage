package blue.deniz.vantage.core

import directory.evnt.Component
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val CDN = "https://cdn.discordapp.com"
private const val CDN_IMAGE_SIZE = 128
private const val DEFAULT_AVATAR_COUNT = 6
private const val SNOWFLAKE_TIMESTAMP_SHIFT = 22

object DiscordCdn {
    fun avatar(userId: String, user: DiscordUser?, guildId: String?): String = when {
        user?.memberAvatar != null && guildId != null -> "$CDN/guilds/$guildId/users/$userId/avatars/${user.memberAvatar}.webp?size=$CDN_IMAGE_SIZE"
        user?.avatar != null -> "$CDN/avatars/$userId/${user.avatar}.webp?size=$CDN_IMAGE_SIZE"
        else -> defaultAvatar(userId)
    }

    fun guildIcon(guild: DiscordGuild): String? = guild.icon?.let { "$CDN/icons/${guild.id}/$it.webp?size=$CDN_IMAGE_SIZE" }

    private fun defaultAvatar(userId: String): String {
        val index = userId.toLongOrNull()?.let { (it shr SNOWFLAKE_TIMESTAMP_SHIFT) % DEFAULT_AVATAR_COUNT } ?: 0
        return "$CDN/embed/avatars/$index.png"
    }
}

data class DiscordOrganizer(val userId: String, val name: String, val username: String?, val avatarUrl: String)

object DiscordOrganizers {
    const val TYPE_ID = "lt.tsx.protocal.organizer#0"

    fun of(components: List<Component>, resolved: DiscordResolved? = DiscordResolved.of(components)): List<DiscordOrganizer> =
        components.filterIsInstance<Component.Unknown>()
            .filter { it.typeId == TYPE_ID }
            .mapNotNull { (it.fields["user_id"] as? JsonPrimitive)?.contentOrNull }
            .distinct()
            .mapNotNull { id ->
                val user = resolved?.users?.get(id)
                val name = user?.displayName ?: return@mapNotNull null
                DiscordOrganizer(id, name, user.username?.takeIf { it != name }, DiscordCdn.avatar(id, user, resolved.guildId))
            }
}

data class DiscordThreadLink(val url: String, val guildName: String?, val guildIconUrl: String?, val path: List<String>) {
    val guildInitials get() = guildName.orEmpty().split(" ").mapNotNull { word -> word.firstOrNull()?.takeIf { it.isLetterOrDigit() } }.take(2).joinToString("").uppercase().ifEmpty { null }

    companion object {
        private const val URL_PREFIX = "https://discord.com/channels/"

        fun of(components: List<Component>, resolved: DiscordResolved? = DiscordResolved.of(components)): DiscordThreadLink? {
            val url = components.filterIsInstance<Component.Source>().map { it.url }.firstOrNull { it.startsWith(URL_PREFIX) } ?: return null
            val threadId = url.removePrefix(URL_PREFIX).split("/").getOrNull(1)
            val thread = resolved?.channels?.get(threadId)
            val forum = thread?.parentId?.let { resolved.channels[it] }
            val guild = resolved?.guild
            return DiscordThreadLink(
                url = url,
                guildName = guild?.name,
                guildIconUrl = guild?.let(DiscordCdn::guildIcon),
                path = listOfNotNull(guild?.name, forum?.let { "#${it.name}" }, thread?.name),
            )
        }
    }
}

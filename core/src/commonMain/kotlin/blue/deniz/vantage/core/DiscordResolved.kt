package blue.deniz.vantage.core

import directory.evnt.Component
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

data class DiscordUser(
    val username: String? = null,
    val globalName: String? = null,
    val nick: String? = null,
    val avatar: String? = null,
    val memberAvatar: String? = null,
) {
    val displayName get() = nick ?: globalName ?: username
}

data class DiscordRole(val name: String, val color: Int? = null)

data class DiscordChannel(val name: String, val parentId: String? = null)

data class DiscordGuild(val id: String, val name: String, val icon: String? = null)

data class DiscordResolved(
    val guildId: String? = null,
    val guild: DiscordGuild? = null,
    val users: Map<String, DiscordUser> = emptyMap(),
    val roles: Map<String, DiscordRole> = emptyMap(),
    val channels: Map<String, DiscordChannel> = emptyMap(),
) {
    companion object {
        const val TYPE_ID = "lt.tsx.protocal.discord.resolved#0"
        private const val MAX_NAME_LENGTH = 100
        private const val LARGEST_COLOR = 0xFFFFFF
        private val SNOWFLAKE = Regex("\\d{1,25}")
        private val AVATAR_HASH = Regex("(a_)?[0-9a-f]{1,64}")

        fun of(components: List<Component>): DiscordResolved? {
            val fields = components.filterIsInstance<Component.Unknown>().filter { it.typeId == TYPE_ID }.map { it.fields }
            return fields.takeIf { it.isNotEmpty() }?.fold(DiscordResolved()) { resolved, next -> resolved.merged(next) }
        }

        private fun DiscordResolved.merged(fields: JsonObject): DiscordResolved {
            val members = entries(fields["members"])
            val users = entries(fields["users"]).mapValues { (id, user) ->
                val member = members[id]
                DiscordUser(
                    username = name(user["username"]),
                    globalName = name(user["global_name"]),
                    nick = member?.let { name(it["nick"]) },
                    avatar = hash(user["avatar"]),
                    memberAvatar = member?.let { hash(it["avatar"]) },
                )
            }
            val roles = entries(fields["roles"]).mapNotNull { (id, role) ->
                name(role["name"])?.let { id to DiscordRole(it, color(role["color"])) }
            }.toMap()
            val channels = entries(fields["channels"]).mapNotNull { (id, channel) ->
                name(channel["name"])?.let { id to DiscordChannel(it, text(channel["parent_id"])?.takeIf(SNOWFLAKE::matches)) }
            }.toMap()
            val guild = (fields["guild"] as? JsonObject)?.let { guild ->
                val id = text(guild["id"])?.takeIf(SNOWFLAKE::matches)
                val guildName = name(guild["name"])
                if (id != null && guildName != null) DiscordGuild(id, guildName, hash(guild["icon"])) else null
            }
            return copy(
                guildId = text(fields["guild_id"])?.takeIf(SNOWFLAKE::matches) ?: guildId,
                guild = guild ?: this.guild,
                users = this.users + users,
                roles = this.roles + roles,
                channels = this.channels + channels,
            )
        }

        private fun entries(value: JsonElement?): Map<String, JsonObject> =
            (value as? JsonObject)?.entries?.mapNotNull { (id, entry) -> (entry as? JsonObject)?.takeIf { SNOWFLAKE.matches(id) }?.let { id to it } }?.toMap().orEmpty()

        private fun text(value: JsonElement?) = (value as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun name(value: JsonElement?) = text(value)?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NAME_LENGTH)

        private fun hash(value: JsonElement?) = text(value)?.takeIf(AVATAR_HASH::matches)

        private fun color(value: JsonElement?) = (value as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..LARGEST_COLOR }
    }
}

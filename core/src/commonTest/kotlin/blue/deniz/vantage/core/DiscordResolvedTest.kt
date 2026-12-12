package blue.deniz.vantage.core

import directory.evnt.Component
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class DiscordResolvedTest {
    private fun resolvedComponent(json: String) = Component.Unknown(DiscordResolved.TYPE_ID, Json.parseToJsonElement(json) as JsonObject)

    private val full = resolvedComponent(
        """
        {
          "guild_id": "42",
          "guild": { "id": "42", "name": "Furs of Lithuania", "icon": "abc123" },
          "users": {
            "111": { "id": "111", "username": "mon", "global_name": "Mon", "avatar": "abc123" },
            "222": { "id": "222", "username": "plain_user", "avatar": null },
            "444": { "id": "444", "username": "bad", "avatar": "../evil" }
          },
          "members": { "111": { "nick": "Mon (host)", "avatar": "def456" } },
          "roles": { "10": { "id": "10", "name": "Helpers", "color": 1752220 }, "11": { "id": "11", "name": "Plain", "color": 0 } },
          "channels": { "20": { "id": "20", "name": "meets", "type": 15 }, "21": { "id": "21", "name": "klaipeda", "type": 11, "parent_id": "20" } }
        }
        """,
    )

    @Test
    fun noResolvedComponentGivesNothing() {
        assertNull(DiscordResolved.of(emptyList()))
        assertNull(DiscordResolved.of(listOf(Component.Unknown("lt.tsx.other#0", JsonObject(emptyMap())))))
    }

    @Test
    fun readsUsersMembersRolesChannelsAndGuild() {
        val resolved = DiscordResolved.of(listOf(full))!!
        assertEquals("42", resolved.guildId)
        assertEquals(DiscordGuild("42", "Furs of Lithuania", "abc123"), resolved.guild)
        assertEquals(DiscordUser("mon", "Mon", "Mon (host)", "abc123", "def456"), resolved.users["111"])
        assertEquals(DiscordUser(username = "plain_user"), resolved.users["222"])
        assertEquals(DiscordRole("Helpers", 1752220), resolved.roles["10"])
        assertEquals(DiscordRole("Plain", null), resolved.roles["11"])
        assertEquals(DiscordChannel("klaipeda", "20"), resolved.channels["21"])
    }

    @Test
    fun anUnsafeAvatarHashIsDropped() {
        assertNull(DiscordResolved.of(listOf(full))!!.users["444"]?.avatar)
    }

    @Test
    fun theDisplayNameIsNickThenGlobalNameThenUsername() {
        val resolved = DiscordResolved.of(listOf(full))!!
        assertEquals("Mon (host)", resolved.users["111"]?.displayName)
        assertEquals("plain_user", resolved.users["222"]?.displayName)
    }
}

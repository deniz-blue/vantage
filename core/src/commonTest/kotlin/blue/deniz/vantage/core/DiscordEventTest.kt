package blue.deniz.vantage.core

import directory.evnt.Component
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DiscordEventTest {
    private fun unknown(typeId: String, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = Component.Unknown(typeId, buildJsonObject(build))

    private fun organizer(id: String) = unknown(DiscordOrganizers.TYPE_ID) { put("user_id", id) }

    private val resolved = unknown(DiscordResolved.TYPE_ID) {
        put("guild_id", "400")
        put("guild", buildJsonObject { put("id", "400"); put("name", "Baltic Cosplay"); put("icon", "9c8d") })
        put("users", buildJsonObject {
            put("1", buildJsonObject { put("username", "mira_k"); put("global_name", "Mira"); put("avatar", "ffff") })
            put("2", buildJsonObject { put("username", "tomas"); put("avatar", "5e6f") })
            put("3", buildJsonObject { put("username", "ruta") })
        })
        put("members", buildJsonObject { put("1", buildJsonObject { put("nick", "Mira the Host"); put("avatar", "1a2b") }) })
        put("channels", buildJsonObject {
            put("30", buildJsonObject { put("name", "picnic"); put("type", 11); put("parent_id", "31") })
            put("31", buildJsonObject { put("name", "meetups"); put("type", 15) })
        })
    }

    @Test fun memberAvatarComesBeforeUserAvatar() {
        val organizers = DiscordOrganizers.of(listOf(resolved, organizer("1")))
        assertEquals("https://cdn.discordapp.com/guilds/400/users/1/avatars/1a2b.webp?size=128", organizers.single().avatarUrl)
    }

    @Test fun userAvatarComesBeforeDefaultAvatar() {
        val organizers = DiscordOrganizers.of(listOf(resolved, organizer("2")))
        assertEquals("https://cdn.discordapp.com/avatars/2/5e6f.webp?size=128", organizers.single().avatarUrl)
    }

    @Test fun defaultAvatarIsPickedFromTheSnowflakeTimestamp() {
        assertEquals("https://cdn.discordapp.com/embed/avatars/0.png", DiscordCdn.avatar("3", DiscordUser(username = "ruta"), "400"))
        assertEquals("https://cdn.discordapp.com/embed/avatars/1.png", DiscordCdn.avatar((1L shl 22).toString(), null, "400"))
        assertEquals("https://cdn.discordapp.com/embed/avatars/5.png", DiscordCdn.avatar((5L shl 22).toString(), null, null))
    }

    @Test fun organizersKeepOrderDropDuplicatesAndSkipUnresolvedUsers() {
        val components = listOf(resolved, organizer("2"), organizer("999"), organizer("1"), organizer("2"))
        assertEquals(listOf("2", "1"), DiscordOrganizers.of(components).map { it.userId })
    }

    @Test fun organizerNameIsNickThenGlobalNameThenUsername() {
        val names = DiscordOrganizers.of(listOf(resolved, organizer("1"), organizer("2"), organizer("3"))).map { it.name to it.username }
        assertEquals(listOf("Mira the Host" to "mira_k", "tomas" to null, "ruta" to null), names)
    }

    @Test fun organizersNeedAResolvedComponent() {
        assertEquals(emptyList(), DiscordOrganizers.of(listOf(organizer("1"))))
    }

    @Test fun threadLinkIsLabelledGuildForumThread() {
        val link = DiscordThreadLink.of(listOf(resolved, Component.Source("https://discord.com/channels/400/30")))!!
        assertEquals(listOf("Baltic Cosplay", "#meetups", "picnic"), link.path)
        assertEquals("https://cdn.discordapp.com/icons/400/9c8d.webp?size=128", link.guildIconUrl)
        assertEquals("BC", link.guildInitials)
    }

    @Test fun threadLinkWithoutResolvedHasNoLabel() {
        val link = DiscordThreadLink.of(listOf(Component.Source("https://discord.com/channels/400/30")))!!
        assertEquals(emptyList(), link.path)
        assertNull(link.guildIconUrl)
        assertNull(link.guildInitials)
    }

    @Test fun threadLinkIgnoresOtherSources() {
        assertNull(DiscordThreadLink.of(listOf(resolved, Component.Source("https://example.com/event"))))
    }

    @Test fun guildInitialsSkipSymbols() {
        assertEquals("AB", DiscordThreadLink("u", "Alpha - Beta", null, emptyList()).guildInitials)
        assertNull(DiscordThreadLink("u", "★ ☆", null, emptyList()).guildInitials)
    }
}

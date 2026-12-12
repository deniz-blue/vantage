package blue.deniz.vantage.core

sealed interface MarkdownEmbed {
    data class Emoji(val name: String, val id: String, val animated: Boolean) : MarkdownEmbed {
        val url get() = "https://cdn.discordapp.com/emojis/$id.webp?size=48" + if (animated) "&animated=true" else ""
    }

    data class Time(val seconds: Long, val style: Char) : MarkdownEmbed

    data class Mention(val label: String, val color: Int? = null) : MarkdownEmbed
}

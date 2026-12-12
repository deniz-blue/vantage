package blue.deniz.vantage.core

internal const val ESCAPED_PIPE = ""
private const val SPOILER_MARK = "||"

private val ANGLE_CONSTRUCT = Regex("<(?:t:(-?\\d{1,15})(?::([tTdDfFR]))?|(a?):(\\w{2,32}):(\\d{1,25})|@([!&]?)(\\d{1,25})|#(\\d{1,25}))>")

internal object DiscordInline {
    fun decorate(spans: List<MarkdownSpan>, resolved: DiscordResolved?): List<MarkdownSpan> =
        spoilers(spans.flatMap { withAngleConstructs(it, resolved) }).map { it.copy(text = it.text.replace(ESCAPED_PIPE, "|")) }.merged()

    private fun isPlainText(span: MarkdownSpan) = !span.code && span.embed == null

    private fun withAngleConstructs(span: MarkdownSpan, resolved: DiscordResolved?): List<MarkdownSpan> {
        if (!isPlainText(span)) return listOf(span)
        val pieces = mutableListOf<MarkdownSpan>()
        var last = 0
        for (match in ANGLE_CONSTRUCT.findAll(span.text)) {
            val embed = embedOf(match, resolved) ?: continue
            if (match.range.first > last) pieces += span.copy(text = span.text.substring(last, match.range.first))
            pieces += span.copy(text = embedFallbackText(embed), embed = embed)
            last = match.range.last + 1
        }
        if (last < span.text.length) pieces += span.copy(text = span.text.substring(last))
        return pieces
    }

    private fun embedOf(match: MatchResult, resolved: DiscordResolved?): MarkdownEmbed? {
        val (seconds, timeStyle, animated, name, id, mentionKind, mentionId, channelId) = match.destructured
        return when {
            seconds.isNotEmpty() -> seconds.toLongOrNull()?.takeIf { kotlin.math.abs(it) <= DiscordTime.LATEST_UNIX_SECOND }
                ?.let { MarkdownEmbed.Time(it, timeStyle.firstOrNull() ?: 'f') }
            name.isNotEmpty() -> MarkdownEmbed.Emoji(name, id, animated == "a")
            channelId.isNotEmpty() -> MarkdownEmbed.Mention(resolved?.channels?.get(channelId)?.let { "#${it.name}" } ?: "#channel")
            mentionKind == "&" -> resolved?.roles?.get(mentionId)?.let { MarkdownEmbed.Mention("@${it.name}", it.color) } ?: MarkdownEmbed.Mention("@role")
            else -> MarkdownEmbed.Mention(resolved?.users?.get(mentionId)?.displayName?.let { "@$it" } ?: "@user")
        }
    }

    private fun embedFallbackText(embed: MarkdownEmbed) = when (embed) {
        is MarkdownEmbed.Emoji -> ":${embed.name}:"
        is MarkdownEmbed.Time -> DiscordTime.fallbackText(embed.seconds)
        is MarkdownEmbed.Mention -> embed.label
    }

    private sealed interface Item {
        data class Mark(val style: MarkdownSpan) : Item
        data class Piece(val span: MarkdownSpan) : Item
    }

    private fun items(spans: List<MarkdownSpan>): List<Item> = spans.flatMap { span ->
        if (!isPlainText(span) || SPOILER_MARK !in span.text) return@flatMap listOf(Item.Piece(span))
        span.text.split(SPOILER_MARK).flatMapIndexed { index, piece ->
            listOfNotNull(
                Item.Mark(span.copy(text = "")).takeIf { index > 0 },
                Item.Piece(span.copy(text = piece)).takeIf { piece.isNotEmpty() },
            )
        }
    }

    private fun pairedMarks(items: List<Item>): Map<Int, Int> {
        val closeToOpen = mutableMapOf<Int, Int>()
        var open: Int? = null
        items.forEachIndexed { index, item ->
            if (item !is Item.Mark) return@forEachIndexed
            val openItem = open?.let { items[it] as Item.Mark }
            if (open != null && openItem == item && index - open!! > 1) {
                closeToOpen[index] = open!!
                open = null
            } else open = index
        }
        return closeToOpen
    }

    private fun spoilers(spans: List<MarkdownSpan>): List<MarkdownSpan> {
        val items = items(spans)
        val closeToOpen = pairedMarks(items)
        val opens = closeToOpen.values.sorted()
        val result = mutableListOf<MarkdownSpan>()
        var current: Int? = null
        items.forEachIndexed { index, item ->
            when {
                item is Item.Mark && index in opens -> current = opens.indexOf(index)
                item is Item.Mark && index in closeToOpen -> current = null
                item is Item.Mark -> result += item.style.copy(text = SPOILER_MARK, spoiler = current)
                item is Item.Piece -> result += item.span.copy(spoiler = current)
            }
        }
        return result
    }
}

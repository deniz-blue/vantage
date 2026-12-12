package blue.deniz.vantage.app.ui

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import blue.deniz.vantage.core.MarkdownEmbed
import blue.deniz.vantage.core.MarkdownSpan

private const val NO_BREAK_SPACE = "\u00A0"
private const val ROLE_BACKGROUND_ALPHA = 0.22f
private const val ROLE_TEXT_LIGHTEN = 0.5f

private fun roleColor(rgb: Int) = Color(0xFF000000.toInt() or rgb)

private fun roleTextColor(rgb: Int) = lerp(roleColor(rgb), Color.White, ROLE_TEXT_LIGHTEN)

internal data class SpanLook(
    val link: TextLinkStyles,
    val textColor: Color,
    val codeBackground: Color,
    val hiddenSpoilerBackground: Color,
    val timeText: (MarkdownEmbed.Time) -> String,
    val failedEmoji: Set<String>,
    val spoilerProgress: List<Float>,
)

internal fun annotatedSpans(
    spans: List<MarkdownSpan>,
    look: SpanLook,
    onLinkClick: (url: String, text: String) -> Unit,
    onRevealSpoiler: (Int) -> Unit,
    spoilerTag: String,
): AnnotatedString = buildAnnotatedString {
    fun appendText(text: String, style: SpanStyle) = withStyle(style) { append(text) }

    fun appendStyled(span: MarkdownSpan) {
        val decorations = listOfNotNull(TextDecoration.LineThrough.takeIf { span.strikethrough }, TextDecoration.Underline.takeIf { span.underline })
        val style = SpanStyle(
            fontWeight = FontWeight.Bold.takeIf { span.bold },
            fontStyle = FontStyle.Italic.takeIf { span.italic },
            fontFamily = FontFamily.Monospace.takeIf { span.code },
            background = if (span.code || span.embed is MarkdownEmbed.Mention || span.spoiler != null) look.codeBackground else Color.Unspecified,
            textDecoration = decorations.takeIf { it.isNotEmpty() }?.let(TextDecoration::combine),
        )
        when (val embed = span.embed) {
            is MarkdownEmbed.Emoji -> if (embed.url in look.failedEmoji) appendText(span.text, style) else appendInlineContent(embed.url, span.text)
            is MarkdownEmbed.Time -> appendText(look.timeText(embed), style)
            is MarkdownEmbed.Mention -> appendText("$NO_BREAK_SPACE${span.text}$NO_BREAK_SPACE", embed.color?.let { style.copy(color = roleTextColor(it), background = roleColor(it).copy(alpha = ROLE_BACKGROUND_ALPHA)) } ?: style)
            null -> appendText(span.text, style)
        }
    }

    fun appendHiddenSpoiler(run: List<MarkdownSpan>, id: Int, progress: Float) {
        val style = SpanStyle(color = look.textColor.copy(alpha = progress), background = lerp(look.hiddenSpoilerBackground, look.codeBackground, progress))
        val tapped = LinkAnnotation.Clickable("$spoilerTag$id", TextLinkStyles(style)) { onRevealSpoiler(id) }
        withLink(tapped) {
            for (span in run) when (val embed = span.embed) {
                is MarkdownEmbed.Time -> append(look.timeText(embed))
                is MarkdownEmbed.Mention -> append("$NO_BREAK_SPACE${span.text}$NO_BREAK_SPACE")
                else -> append(span.text)
            }
        }
    }

    fun isHidden(span: MarkdownSpan) = span.spoiler?.let { look.spoilerProgress.getOrElse(it) { 1f } < 1f } == true

    var start = 0
    while (start < spans.size) {
        val first = spans[start]
        var end = start + 1
        when {
            isHidden(first) -> {
                while (end < spans.size && spans[end].spoiler == first.spoiler) end++
                appendHiddenSpoiler(spans.subList(start, end), first.spoiler!!, look.spoilerProgress[first.spoiler!!])
            }
            first.link == null -> appendStyled(first)
            else -> {
                while (end < spans.size && spans[end].link == first.link && !isHidden(spans[end])) end++
                val run = spans.subList(start, end)
                val link = checkNotNull(first.link)
                val linkText = run.joinToString("") { it.text }
                withLink(LinkAnnotation.Clickable(link, look.link) { onLinkClick(link, linkText) }) { run.forEach(::appendStyled) }
            }
        }
        start = end
    }
}

package blue.deniz.vantage.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.em
import blue.deniz.vantage.core.DiscordTime
import blue.deniz.vantage.core.MarkdownEmbed
import blue.deniz.vantage.core.MarkdownSpan
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private val EMOJI_SIZE = 1.2.em
private const val SPOILER_REVEAL_MILLIS = 200

val LocalMarkdownTimeText = staticCompositionLocalOf<(MarkdownEmbed.Time) -> String> { { DiscordTime.fallbackText(it.seconds) } }

fun emojiInlineContent(spans: List<MarkdownSpan>, onFailed: (url: String) -> Unit): Map<String, InlineTextContent> =
    spans.mapNotNull { (it.embed as? MarkdownEmbed.Emoji)?.let { emoji -> emoji.url to emoji.name } }.toMap().mapValues { (url, name) ->
        InlineTextContent(Placeholder(EMOJI_SIZE, EMOJI_SIZE, PlaceholderVerticalAlign.AboveBaseline)) {
            AsyncImage(
                model = url,
                contentDescription = ":$name:",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                onError = { onFailed(url) },
            )
        }
    }

class SpoilerReveal(private val progress: List<Animatable<Float, AnimationVector1D>>, private val onReveal: (Int) -> Unit) {
    val values: List<Float> get() = progress.map { it.value }

    fun reveal(index: Int) = onReveal(index)
}

@Composable
fun rememberSpoilerReveal(spans: List<MarkdownSpan>): SpoilerReveal {
    val count = (spans.maxOfOrNull { it.spoiler ?: -1 } ?: -1) + 1
    val scope = rememberCoroutineScope()
    return remember(count) {
        val progress = List(count) { Animatable(0f) }
        SpoilerReveal(progress) { index -> scope.launch { progress[index].animateTo(1f, tween(SPOILER_REVEAL_MILLIS)) } }
    }
}

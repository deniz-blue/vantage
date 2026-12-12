package blue.deniz.vantage.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.em
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Icon

private const val EXTERNAL_LINK_ICON = "external link icon"
private val EXTERNAL_LINK_ICON_PLACEHOLDER = Placeholder(width = 1.em, height = 1.em, placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter)

private fun AnnotatedString.Builder.appendExternalLink(name: String, url: String, styles: TextLinkStyles) {
    withLink(LinkAnnotation.Url(url, styles)) {
        append(name)
        appendInlineContent(EXTERNAL_LINK_ICON)
    }
}

@Composable
fun MapCredits(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val credits = remember(color) {
        val styles = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.None))
        buildAnnotatedString {
            appendExternalLink("OpenFreeMap", "https://openfreemap.org", styles)
            append(" ©\u00A0")
            appendExternalLink("OpenMapTiles", "https://www.openmaptiles.org/", styles)
            append(" Data\u00A0from\u00A0")
            appendExternalLink("OpenStreetMap", "https://www.openstreetmap.org/copyright", styles)
        }
    }
    Text(
        credits,
        modifier,
        color = color,
        textAlign = TextAlign.Center,
        inlineContent = mapOf(EXTERNAL_LINK_ICON to InlineTextContent(EXTERNAL_LINK_ICON_PLACEHOLDER) { Icon(AppIcons.ExternalLink, Modifier.fillMaxSize(), tint = color) }),
        style = MaterialTheme.typography.labelSmall,
    )
}

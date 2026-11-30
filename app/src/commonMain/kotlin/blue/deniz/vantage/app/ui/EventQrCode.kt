package blue.deniz.vantage.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Spacing
import io.github.alexzhirkevich.qrose.rememberQrCodePainter

private val QR_CODE_MAX_WIDTH = 320.dp

@Composable
fun EventQrCode(event: ResolvedEvent, link: String, preferredLanguages: List<String>) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        QrCode(link, Modifier.widthIn(max = QR_CODE_MAX_WIDTH).fillMaxWidth())
        EventTitle(
            event,
            preferredLanguages,
            maxLines = Int.MAX_VALUE,
            style = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun QrCode(text: String, modifier: Modifier = Modifier) {
    Image(
        rememberQrCodePainter(text),
        contentDescription = text,
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(Radius.lg))
            .background(Color.White)
            .padding(Spacing.lg),
    )
}

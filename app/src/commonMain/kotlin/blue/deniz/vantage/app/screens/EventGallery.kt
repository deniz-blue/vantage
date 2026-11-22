package blue.deniz.vantage.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.runsInBrowser
import blue.deniz.vantage.app.ui.OpenEvntImage
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.SystemBackHandler
import blue.deniz.vantage.ui.Text
import directory.evnt.Media
import kotlinx.coroutines.launch

private val THUMBNAIL_MAX_WIDTH = 192.dp
private const val THUMBNAIL_ASPECT = 2f / 3f
private const val VISIBLE_THUMBNAILS = 2.4f
private val COUNTER_BACKDROP = Color.Black.copy(alpha = 0.5f)

@Composable
internal fun EventGalleryRow(images: List<Media>, preferredLanguages: List<String>, onOpen: (index: Int) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val thumbnailWidth = minOf(THUMBNAIL_MAX_WIDTH, (maxWidth - Spacing.md * 2) / VISIBLE_THUMBNAILS)
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            itemsIndexed(images) { index, image ->
                OpenEvntImage(
                    image,
                    preferredLanguages,
                    Modifier
                        .size(thumbnailWidth, thumbnailWidth * THUMBNAIL_ASPECT)
                        .clip(RoundedCornerShape(Radius.md))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(onClickLabel = "View Image") { onOpen(index) },
                )
            }
        }
    }
}

@Composable
internal fun EventGalleryViewer(
    images: List<Media>,
    startIndex: Int,
    preferredLanguages: List<String>,
    firstImageModifier: Modifier,
    onClose: () -> Unit,
) {
    SystemBackHandler(enabled = true, handlesEscape = true, onBack = onClose)
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(images.indices)) { images.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
            Box(Modifier.fillMaxSize().clickable(onClickLabel = "Close", onClick = onClose)) {
                OpenEvntImage(
                    images[page],
                    preferredLanguages,
                    (if (page == 0) firstImageModifier else Modifier).fillMaxSize().systemBarsPadding(),
                    contentScale = ContentScale.Fit,
                )
            }
        }
        if (runsInBrowser) {
            val scope = rememberCoroutineScope()
            if (pager.currentPage > 0) {
                IconButton(AppIcons.ChevronLeft, "Previous Image", onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, Modifier.align(Alignment.CenterStart).padding(Spacing.xs), tint = Color.White)
            }
            if (pager.currentPage < images.lastIndex) {
                IconButton(AppIcons.ChevronRight, "Next Image", onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.align(Alignment.CenterEnd).padding(Spacing.xs), tint = Color.White)
            }
        }
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(Spacing.xs)) {
            if (images.size > 1) {
                Text(
                    "${pager.currentPage + 1} / ${images.size}",
                    Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(Radius.lg))
                        .background(COUNTER_BACKDROP)
                        .padding(horizontal = Spacing.md, vertical = Spacing.xs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                )
            }
            IconButton(AppIcons.X, "Close", onClick = onClose, Modifier.align(Alignment.CenterEnd), tint = Color.White)
        }
    }
}

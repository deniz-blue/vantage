package blue.deniz.vantage.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.runsInBrowser
import blue.deniz.vantage.app.ui.OpenEvntImage
import blue.deniz.vantage.app.ui.ViewedImageState
import blue.deniz.vantage.app.ui.viewedImageGestures
import blue.deniz.vantage.core.aspectRatio
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Spinner
import blue.deniz.vantage.ui.SystemBackHandler
import blue.deniz.vantage.ui.Text
import directory.evnt.Media
import directory.evnt.hasText
import directory.evnt.translate
import kotlinx.coroutines.launch

private val GALLERY_ROW_HEIGHT = 160.dp
private val LONE_IMAGE_MAX_HEIGHT = 520.dp
private const val UNKNOWN_IMAGE_ASPECT_RATIO = 4f / 3f
private val VIEWER_SCRIM = Color.Black.copy(alpha = 0.6f)
private val CAPTION_MAX_HEIGHT = 320.dp
private const val CAPTION_COLLAPSED_LINES = 3

@Composable
internal fun EventGalleryRow(
    images: List<Media>,
    preferredLanguages: List<String>,
    onOpen: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    transitionModifier: @Composable (index: Int) -> Modifier = { Modifier },
) {
    if (images.size == 1) {
        BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = Spacing.md)) {
            GalleryImage(images.single(), preferredLanguages, transitionModifier(0), onClick = { onOpen(0) }) { aspectRatio ->
                Modifier.width(minOf(maxWidth, LONE_IMAGE_MAX_HEIGHT * aspectRatio)).aspectRatio(aspectRatio)
            }
        }
        return
    }
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        itemsIndexed(images) { index, image ->
            GalleryImage(image, preferredLanguages, transitionModifier(index), onClick = { onOpen(index) }) { aspectRatio ->
                Modifier.height(GALLERY_ROW_HEIGHT).aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
            }
        }
    }
}

@Composable
private fun GalleryImage(
    media: Media,
    preferredLanguages: List<String>,
    transitionModifier: Modifier,
    onClick: () -> Unit,
    sizeForAspectRatio: (Float) -> Modifier,
) {
    var loadedAspectRatio by remember(media) { mutableStateOf<Float?>(null) }
    val aspectRatio by animateFloatAsState(media.aspectRatio() ?: loadedAspectRatio ?: UNKNOWN_IMAGE_ASPECT_RATIO)
    OpenEvntImage(
        media,
        preferredLanguages,
        sizeForAspectRatio(aspectRatio)
            .then(transitionModifier)
            .clip(RoundedCornerShape(Radius.md))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "View Image", onClick = onClick),
        contentScale = ContentScale.Fit,
        onLoaded = { ratio -> ratio?.let { loadedAspectRatio = it } },
    )
}

@Composable
internal fun EventGalleryViewer(
    images: List<Media>,
    startIndex: Int,
    preferredLanguages: List<String>,
    transitionModifier: @Composable (index: Int) -> Modifier,
    onPageChange: (index: Int) -> Unit,
    onOpenImageActions: (url: String) -> Unit,
    onClose: () -> Unit,
) {
    SystemBackHandler(enabled = true, handlesEscape = true, onBack = onClose)
    val pager = rememberPagerState(initialPage = startIndex.coerceIn(images.indices)) { images.size }
    val scope = rememberCoroutineScope()
    val pageStates = remember(images) { images.map { ViewedImageState(scope) } }
    var controlsShown by remember { mutableStateOf(true) }
    val current = pageStates.getOrNull(pager.currentPage)
    val dismissFraction = current?.dismissFraction ?: 0f
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(pager.settledPage) {
        onPageChange(pager.settledPage)
        pageStates.forEachIndexed { index, state -> if (index != pager.settledPage) state.reset() }
    }
    fun showPage(page: Int) {
        if (page in images.indices) scope.launch { pager.animateScrollToPage(page) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black.copy(alpha = 1f - dismissFraction)) }
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> showPage(pager.currentPage - 1)
                    Key.DirectionRight -> showPage(pager.currentPage + 1)
                    else -> return@onKeyEvent false
                }
                true
            },
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
            ViewedImagePage(
                images[page],
                preferredLanguages,
                pageStates[page],
                transitionModifier = if (page == pager.currentPage) transitionModifier(page) else Modifier,
                onTap = { controlsShown = !controlsShown },
                onDismiss = onClose,
            )
        }
        val showControls = controlsShown && dismissFraction == 0f
        AnimatedVisibility(showControls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            ViewerTopBar(if (images.size > 1) "${pager.currentPage + 1} / ${images.size}" else null, onClose = onClose) {
                IconButton(
                    AppIcons.DotsVertical,
                    "More",
                    onClick = { images.getOrNull(pager.currentPage)?.sources?.firstOrNull()?.url?.let(onOpenImageActions) },
                    tint = Color.White,
                )
            }
        }
        if (runsInBrowser) {
            AnimatedVisibility(showControls && pager.currentPage > 0, Modifier.align(Alignment.CenterStart), enter = fadeIn(), exit = fadeOut()) {
                IconButton(AppIcons.ChevronLeft, "Previous Image", onClick = { showPage(pager.currentPage - 1) }, Modifier.padding(Spacing.xs), tint = Color.White)
            }
            AnimatedVisibility(showControls && pager.currentPage < images.lastIndex, Modifier.align(Alignment.CenterEnd), enter = fadeIn(), exit = fadeOut()) {
                IconButton(AppIcons.ChevronRight, "Next Image", onClick = { showPage(pager.currentPage + 1) }, Modifier.padding(Spacing.xs), tint = Color.White)
            }
        }
        val caption = images.getOrNull(pager.currentPage)?.alt?.takeIf { it.hasText() }?.translate(preferredLanguages)
        AnimatedVisibility(showControls && caption != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            caption?.let { ViewerCaption(it) }
        }
    }
}

private enum class ImageLoad { Loading, Loaded, Failed }

@Composable
private fun ViewedImagePage(
    media: Media,
    preferredLanguages: List<String>,
    state: ViewedImageState,
    transitionModifier: Modifier,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    var load by remember(media) { mutableStateOf(ImageLoad.Loading) }
    var attempt by remember(media) { mutableIntStateOf(0) }
    var loadedAspectRatio by remember(media) { mutableStateOf<Float?>(null) }
    val aspectRatio = media.aspectRatio() ?: loadedAspectRatio
    SideEffect { state.imageAspectRatio = aspectRatio }
    Box(Modifier.fillMaxSize().viewedImageGestures(state, onTap, onDismiss), contentAlignment = Alignment.Center) {
        key(attempt) {
            OpenEvntImage(
                media,
                preferredLanguages,
                (if (aspectRatio != null) Modifier.aspectRatio(aspectRatio) else Modifier.fillMaxSize())
                    .then(transitionModifier)
                    .graphicsLayer {
                        scaleX = state.scale
                        scaleY = state.scale
                        translationX = state.offset.x
                        translationY = state.offset.y + state.dismissDrag
                    },
                contentScale = ContentScale.Fit,
                onFailed = { load = ImageLoad.Failed },
                onLoaded = { ratio ->
                    loadedAspectRatio = ratio
                    load = ImageLoad.Loaded
                },
            )
        }
        when (load) {
            ImageLoad.Loading -> Spinner(IconSize.lg, Color.White)
            ImageLoad.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(AppIcons.AlertTriangle, tint = Color.White)
                IconButton(AppIcons.Refresh, "Retry", onClick = {
                    load = ImageLoad.Loading
                    attempt++
                }, tint = Color.White)
            }
            ImageLoad.Loaded -> Unit
        }
    }
}

@Composable
internal fun ViewerTopBar(title: String?, onClose: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(VIEWER_SCRIM, Color.Transparent)))
            .statusBarsPadding()
            .padding(start = Spacing.xs, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(AppIcons.ArrowLeft, "Close", onClick = onClose, tint = Color.White)
        Text(
            title.orEmpty(),
            Modifier.weight(1f).padding(start = Spacing.xs),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
        )
        actions()
    }
}

@Composable
private fun ViewerCaption(text: String) {
    var expanded by remember(text) { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, VIEWER_SCRIM)))
            .navigationBarsPadding()
            .padding(start = Spacing.md, end = Spacing.md, top = Spacing.xl, bottom = Spacing.md),
    ) {
        MaterialText(
            text,
            Modifier
                .fillMaxWidth()
                .heightIn(max = CAPTION_MAX_HEIGHT)
                .verticalScroll(rememberScrollState(), enabled = expanded)
                .animateContentSize()
                .clickable(interactionSource = null, indication = null, onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded },
            color = Color.White,
            maxLines = if (expanded) Int.MAX_VALUE else CAPTION_COLLAPSED_LINES,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

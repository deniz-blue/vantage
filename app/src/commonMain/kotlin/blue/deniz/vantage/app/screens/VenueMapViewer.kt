package blue.deniz.vantage.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.ui.ExpansionFromPreview
import blue.deniz.vantage.app.ui.FEATURE_NAME_CHIP_RADIUS
import blue.deniz.vantage.app.ui.FullscreenVenueMap
import blue.deniz.vantage.core.VenueFeature
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.ui.LocalBackdrop
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.SystemBackHandler
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.ui.backdropSource
import blue.deniz.vantage.ui.floatingSurface
import blue.deniz.vantage.ui.rememberBackdrop
import directory.evnt.Component

@Composable
internal fun VenueMapViewer(
    spot: Component.Coordinates,
    venueMap: VenueMap,
    venueName: String,
    shownLevel: Int,
    onPickLevel: (Int) -> Unit,
    previewBounds: () -> Rect,
    onCoversScreenChanged: (Boolean) -> Unit,
    onClosed: () -> Unit,
) {
    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
    val progress by rememberTransition(visibility).animateFloat(transitionSpec = { spring(stiffness = Spring.StiffnessMediumLow) }) { if (it) 1f else 0f }
    val currentPreviewBounds by rememberUpdatedState(previewBounds)
    val expansion = remember { ExpansionFromPreview({ currentPreviewBounds() }, { progress }) }
    val coversScreen = visibility.isIdle && visibility.currentState
    val currentOnCoversScreenChanged by rememberUpdatedState(onCoversScreenChanged)
    LaunchedEffect(coversScreen) { currentOnCoversScreenChanged(coversScreen) }
    DisposableEffect(Unit) { onDispose { currentOnCoversScreenChanged(false) } }
    if (visibility.isIdle && !visibility.currentState && !visibility.targetState) LaunchedEffect(Unit) { onClosed() }
    val close = { visibility.targetState = false }
    SystemBackHandler(enabled = visibility.targetState, handlesEscape = true, onBack = close)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val backdrop = rememberBackdrop(Color.Black)
    val density = LocalDensity.current
    var topBarHeight by remember { mutableStateOf(0.dp) }
    var chipBounds by remember { mutableStateOf<Rect?>(null) }
    var tappedFeature by remember { mutableStateOf<VenueFeature?>(null) }
    val tappedName = tappedFeature?.takeIf { it in venueMap.featuresShownOnLevel(shownLevel) }?.name
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = progress) }.focusRequester(focus).focusable()) {
        FullscreenVenueMap(
            spot,
            venueMap,
            shownLevel,
            onPickLevel,
            onTap = { position, zoom -> tappedFeature = venueMap.namedFeatureAt(position, shownLevel, zoom) },
            expansion,
            topBarHeight,
            chipBounds,
            Modifier.fillMaxSize().backdropSource(backdrop),
        )
        ViewerTopBar(
            venueName,
            onClose = close,
            Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { topBarHeight = with(density) { it.height.toDp() } }
                .graphicsLayer { alpha = progress },
        )
        CompositionLocalProvider(LocalBackdrop provides backdrop) {
            FeatureNameChip(
                tappedName.takeIf { visibility.targetState },
                onBoundsChanged = { chipBounds = it },
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(Spacing.md),
            )
        }
    }
}

@Composable
private fun FeatureNameChip(name: String?, onBoundsChanged: (Rect?) -> Unit, modifier: Modifier = Modifier) {
    var lastName by remember { mutableStateOf(name) }
    SideEffect { if (name != null) lastName = name }
    AnimatedVisibility(name != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        DisposableEffect(Unit) { onDispose { onBoundsChanged(null) } }
        Text(
            name ?: lastName.orEmpty(),
            Modifier
                .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
                .floatingSurface(RoundedCornerShape(FEATURE_NAME_CHIP_RADIUS))
                .pointerInput(Unit) {}
                .animateContentSize()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

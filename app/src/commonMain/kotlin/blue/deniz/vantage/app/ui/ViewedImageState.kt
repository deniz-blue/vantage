package blue.deniz.vantage.app.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val PINCH_UNDERSHOOT = 0.7f
private const val PINCH_OVERSHOOT = 1.3f
private const val ZOOMED_THRESHOLD = 1.01f
private const val WHEEL_ZOOM_PER_STEP = 1.25f
private const val DISMISS_DISTANCE_FRACTION = 0.15f
private val DISMISS_FLING_VELOCITY = 1000.dp
private val PAN_FLING_VELOCITY = 300.dp
private val settleSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

@Stable
class ViewedImageState(private val scope: CoroutineScope) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var dismissDrag by mutableFloatStateOf(0f)
        private set
    var imageAspectRatio: Float? = null
    private var viewport = Size.Zero
    private var animation: Job? = null

    val isZoomed get() = scale > ZOOMED_THRESHOLD
    val dismissFraction get() = if (viewport.height > 0f) (abs(dismissDrag) / (viewport.height / 2)).coerceIn(0f, 1f) else 0f

    fun reset() {
        stopAnimation()
        scale = 1f
        offset = Offset.Zero
        dismissDrag = 0f
    }

    fun toggleZoom(at: Offset) {
        if (isZoomed) animateTo(1f, Offset.Zero) else animateTo(DOUBLE_TAP_ZOOM, clamped(anchoredOffset(at, DOUBLE_TAP_ZOOM), DOUBLE_TAP_ZOOM))
    }

    internal fun updateViewport(size: Size) {
        viewport = size
        offset = clamped(offset, scale)
    }

    internal fun stopAnimation() {
        animation?.cancel()
        animation = null
    }

    internal fun zoomAround(factor: Float, focus: Offset, minScale: Float, maxScale: Float) {
        val newScale = (scale * factor).coerceIn(minScale, maxScale)
        offset = clamped(anchoredOffset(focus, newScale), newScale)
        scale = newScale
    }

    internal fun panBy(delta: Offset) {
        offset = clamped(offset + delta, scale)
    }

    internal fun canPanHorizontally(dx: Float): Boolean {
        val limit = panLimit(scale).x
        return if (dx > 0) offset.x < limit - 0.5f else offset.x > -limit + 0.5f
    }

    internal fun dragToDismiss(dy: Float) {
        dismissDrag += dy
    }

    internal fun endTransform(focus: Offset, velocity: Offset, minFlingVelocity: Float) {
        val inRange = scale.coerceIn(1f, MAX_ZOOM)
        when {
            inRange != scale -> animateTo(inRange, clamped(anchoredOffset(focus, inRange), inRange))
            isZoomed && velocity.getDistance() > minFlingVelocity -> fling(velocity)
        }
    }

    internal fun endDismissDrag(velocityY: Float, minFlingVelocity: Float): Boolean {
        val dismissed = abs(dismissDrag) > viewport.height * DISMISS_DISTANCE_FRACTION || abs(velocityY) > minFlingVelocity
        if (!dismissed) {
            val start = dismissDrag
            launchAnimation { animate(start, 0f, animationSpec = settleSpring) { value, _ -> dismissDrag = value } }
        }
        return dismissed
    }

    private fun anchoredOffset(focus: Offset, newScale: Float): Offset {
        val fromCenter = focus - viewport.center()
        return fromCenter - (fromCenter - offset) * (newScale / scale)
    }

    private fun fittedImageSize(): Size {
        val ratio = imageAspectRatio ?: return viewport
        if (viewport.height <= 0f) return viewport
        return if (viewport.width / viewport.height > ratio) Size(viewport.height * ratio, viewport.height) else Size(viewport.width, viewport.width / ratio)
    }

    private fun panLimit(atScale: Float): Offset {
        val image = fittedImageSize()
        return Offset(max(0f, (image.width * atScale - viewport.width) / 2), max(0f, (image.height * atScale - viewport.height) / 2))
    }

    private fun clamped(value: Offset, atScale: Float): Offset {
        val limit = panLimit(atScale)
        return Offset(value.x.coerceIn(-limit.x, limit.x), value.y.coerceIn(-limit.y, limit.y))
    }

    private fun animateTo(targetScale: Float, targetOffset: Offset) {
        val startScale = scale
        val startOffset = offset
        launchAnimation {
            animate(0f, 1f, animationSpec = settleSpring) { progress, _ ->
                scale = lerp(startScale, targetScale, progress)
                offset = lerp(startOffset, targetOffset, progress)
            }
        }
    }

    private fun fling(velocity: Offset) {
        launchAnimation {
            AnimationState(Offset.VectorConverter, offset, velocity).animateDecay(exponentialDecay()) {
                val bounded = clamped(value, scale)
                offset = bounded
                if (bounded != value) cancelAnimation()
            }
        }
    }

    private fun launchAnimation(block: suspend CoroutineScope.() -> Unit) {
        stopAnimation()
        animation = scope.launch(block = block)
    }
}

private fun Size.center() = Offset(width / 2, height / 2)

private enum class ImageGesture { Undecided, Transform, Dismiss, Elsewhere }

@Composable
fun Modifier.viewedImageGestures(state: ViewedImageState, onTap: () -> Unit, onDismiss: () -> Unit): Modifier {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return this
        .onSizeChanged { state.updateViewport(it.toSize()) }
        .pointerInput(state) { detectTapGestures(onTap = { currentOnTap() }, onDoubleTap = state::toggleZoom) }
        .pointerInput(state) { detectWheelZoom(state) }
        .pointerInput(state) { detectZoomPanAndDismiss(state) { currentOnDismiss() } }
}

private suspend fun PointerInputScope.detectWheelZoom(state: ViewedImageState) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val change = event.changes.firstOrNull() ?: continue
            if (change.scrollDelta.y == 0f) continue
            state.stopAnimation()
            state.zoomAround(WHEEL_ZOOM_PER_STEP.pow(-change.scrollDelta.y), change.position, minScale = 1f, maxScale = MAX_ZOOM)
            change.consume()
        }
    }
}

private suspend fun PointerInputScope.detectZoomPanAndDismiss(state: ViewedImageState, onDismiss: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        state.stopAnimation()
        val tracker = VelocityTracker()
        var gesture = ImageGesture.Undecided
        var travel = Offset.Zero
        var zoomTravel = 1f
        var dragPosition = Offset.Zero
        var focus = down.position
        tracker.addPosition(down.uptimeMillis, dragPosition)
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (gesture == ImageGesture.Undecided && event.changes.any { it.isConsumed }) gesture = ImageGesture.Elsewhere
            if (gesture == ImageGesture.Elsewhere) continue
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified }?.let { focus = it }
            dragPosition += pan
            tracker.addPosition(pressed.first().uptimeMillis, dragPosition)
            if (gesture == ImageGesture.Undecided) {
                travel += pan
                zoomTravel *= zoom
                val pinching = pressed.size > 1
                val zoomMotion = abs(1 - zoomTravel) * event.calculateCentroidSize(useCurrent = false)
                gesture = when {
                    pinching && zoomMotion > viewConfiguration.touchSlop -> ImageGesture.Transform
                    travel.getDistance() <= viewConfiguration.touchSlop -> ImageGesture.Undecided
                    pinching -> ImageGesture.Transform
                    state.isZoomed -> if (abs(travel.x) > abs(travel.y) && !state.canPanHorizontally(travel.x)) ImageGesture.Elsewhere else ImageGesture.Transform
                    abs(travel.y) > abs(travel.x) -> ImageGesture.Dismiss
                    else -> ImageGesture.Elsewhere
                }
            }
            when (gesture) {
                ImageGesture.Transform -> {
                    state.zoomAround(zoom, focus, minScale = PINCH_UNDERSHOOT, maxScale = MAX_ZOOM * PINCH_OVERSHOOT)
                    state.panBy(pan)
                    event.changes.forEach { it.consume() }
                }
                ImageGesture.Dismiss -> {
                    state.dragToDismiss(pan.y)
                    event.changes.forEach { it.consume() }
                }
                ImageGesture.Undecided, ImageGesture.Elsewhere -> Unit
            }
        }
        val velocity = tracker.calculateVelocity()
        when (gesture) {
            ImageGesture.Transform -> state.endTransform(focus, Offset(velocity.x, velocity.y), PAN_FLING_VELOCITY.toPx())
            ImageGesture.Dismiss -> if (state.endDismissDrag(velocity.y, DISMISS_FLING_VELOCITY.toPx())) onDismiss()
            ImageGesture.Undecided, ImageGesture.Elsewhere -> Unit
        }
    }
}

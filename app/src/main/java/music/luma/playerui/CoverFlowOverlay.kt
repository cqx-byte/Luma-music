package music.luma.playerui

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import music.luma.Art
import music.luma.Label
import music.luma.coverflow.CoverFlowController
import music.luma.coverflow.CoverItem
import music.luma.coverflow.CoverResult
import music.luma.coverflow.CoverSnapshot
import music.luma.themeui.ResolvedColors
import music.luma.themeui.ThemeTags

object CoverFlowTags {
    const val OVERLAY = "coverflow_overlay"
    const val ARTWORK_TOUCH = "player_artwork_touch"
    const val CENTER_TITLE = "coverflow_center_title"
    const val CENTER_ARTIST = "coverflow_center_artist"
    const val CENTER_POSITION = "coverflow_center_position"
    const val PLAYING_BADGE = "coverflow_playing_badge"
    fun card(logicalPage: Int) = "coverflow_card_$logicalPage"
    fun playingBadge(queueIndex: Int) = "coverflow_playing_$queueIndex"
}

enum class CoverFlowPhase { CLOSED, DRAGGING, SETTLING, HOLDING, COLLAPSING }

@Stable
class CoverFlowState(
    private val controller: CoverFlowController,
    private val scope: CoroutineScope,
    private val density: Density,
    val holdDurationMs: Long = 1500L
) {
    var phase by mutableStateOf(CoverFlowPhase.CLOSED)
        internal set

    val expandProgress = Animatable(0f)
    val pagePosition = Animatable(0f)

    var displaySnapshot by mutableStateOf(controller.state.value)
        internal set

    var anchorLogicalPage by mutableIntStateOf(controller.state.value.currentPage.coerceAtLeast(0))
        internal set

    var stepWidthPx by mutableFloatStateOf(with(density) { 172.dp.toPx() })
        internal set

    private var dragSnapshot: CoverSnapshot? = null
    private var gestureEpoch: Long = 0L
    private var pendingCommitEpoch: Long = 0L
    private var selfAcceptedRevision: Long = -1L
    private var settleJob: Job? = null
    private var holdJob: Job? = null
    private var expandJob: Job? = null

    val isActive: Boolean get() = phase != CoverFlowPhase.CLOSED
    val expandFraction: Float get() = expandProgress.value
    val chromeAlpha: Float get() = (1f - expandProgress.value * 1.45f).coerceIn(0f, 1f)

    fun restingArtworkAlpha(coverId: String): Float {
        if (!isActive || expandProgress.value <= 0.01f) return 1f
        return when (coverId) {
            "aurora", "vinyl" -> (1f - expandProgress.value * 2.5f).coerceIn(0f, 1f)
            else -> 0f
        }
    }

    internal fun minLogicalPage(snap: CoverSnapshot): Int =
        if (snap.itemAt(-1) != null) -1 else 0

    internal fun maxLogicalPage(snap: CoverSnapshot): Int =
        if (snap.itemAt(snap.items.size) != null) snap.items.size else snap.items.lastIndex.coerceAtLeast(0)

    val focusedLogicalPage: Int
        get() = pagePosition.value.roundToInt()
            .coerceIn(minLogicalPage(displaySnapshot), maxLogicalPage(displaySnapshot))

    val focusedItem: CoverItem?
        get() = displaySnapshot.itemAt(focusedLogicalPage)

    fun beginDragFromArtwork(latestSnapshot: CoverSnapshot, initialDx: Float) {
        if (!latestSnapshot.canBrowse) return
        settleJob?.cancel()
        holdJob?.cancel()
        expandJob?.cancel()

        gestureEpoch += 1L
        pendingCommitEpoch = gestureEpoch
        dragSnapshot = latestSnapshot
        displaySnapshot = latestSnapshot
        val startPage = latestSnapshot.currentPage.coerceAtLeast(0)
        anchorLogicalPage = startPage

        val minP = minLogicalPage(latestSnapshot).toFloat()
        val maxP = maxLogicalPage(latestSnapshot).toFloat()
        val rawDelta = -initialDx / stepWidthPx.coerceAtLeast(1f)
        val dampedDelta = if (
            (startPage.toFloat() <= minP && rawDelta < 0f) ||
            (startPage.toFloat() >= maxP && rawDelta > 0f)
        ) {
            rawDelta * 0.30f
        } else {
            rawDelta
        }
        val initialPage = (startPage.toFloat() + dampedDelta).coerceIn(minP - 0.45f, maxP + 0.45f)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            pagePosition.snapTo(initialPage)
        }
        phase = CoverFlowPhase.DRAGGING
        expandJob = scope.launch {
            expandProgress.animateTo(1f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
        }
    }

    fun onOverlayTouchDown() {
        holdJob?.cancel()
        settleJob?.cancel()
        if (phase == CoverFlowPhase.COLLAPSING) {
            expandJob?.cancel()
            phase = CoverFlowPhase.HOLDING
            expandJob = scope.launch {
                expandProgress.animateTo(1f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
            }
        }
    }

    fun beginDragFromOverlay(latestSnapshot: CoverSnapshot, initialDx: Float) {
        if (!latestSnapshot.canBrowse) {
            dismissImmediately()
            return
        }
        holdJob?.cancel()
        settleJob?.cancel()

        gestureEpoch += 1L
        pendingCommitEpoch = gestureEpoch
        dragSnapshot = latestSnapshot
        if (displaySnapshot.revision != latestSnapshot.revision) {
            displaySnapshot = latestSnapshot
            val current = latestSnapshot.currentPage.coerceAtLeast(0)
            anchorLogicalPage = current
            val minP = minLogicalPage(latestSnapshot).toFloat()
            val maxP = maxLogicalPage(latestSnapshot).toFloat()
            if (pagePosition.value !in minP..maxP) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    pagePosition.snapTo(current.toFloat())
                }
            }
        }
        phase = CoverFlowPhase.DRAGGING
        if (expandProgress.value < 1f) {
            expandJob?.cancel()
            expandJob = scope.launch {
                expandProgress.animateTo(1f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
            }
        }
        dragBy(initialDx)
    }

    fun dragBy(dx: Float) {
        if (phase != CoverFlowPhase.DRAGGING) return
        val snap = displaySnapshot
        if (!snap.canBrowse) return
        val minP = minLogicalPage(snap).toFloat()
        val maxP = maxLogicalPage(snap).toFloat()
        val cur = pagePosition.value
        val rawDelta = -dx / stepWidthPx.coerceAtLeast(1f)
        val dampedDelta = if (
            (cur < minP && rawDelta < 0f) ||
            (cur > maxP && rawDelta > 0f)
        ) {
            rawDelta * 0.30f
        } else {
            rawDelta
        }
        val next = (cur + dampedDelta).coerceIn(minP - 0.45f, maxP + 0.45f)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            pagePosition.snapTo(next)
        }
    }

    private fun clampedNearestPage(snap: CoverSnapshot, rawTarget: Int): Int {
        val minP = minLogicalPage(snap)
        val maxP = maxLogicalPage(snap)
        // Only allow landing on an extra boundary wrap page (-1 or items.size) when the user intentionally
        // starts at that edge or drags onto it — otherwise clamp fast multi-page flings to 0..lastIndex
        // so flinging hard from song 0 never wraps accidentally back onto song 0.
        val allowWrapEnd = snap.currentPage >= snap.items.lastIndex || pagePosition.value >= snap.items.lastIndex + 0.35f
        val allowWrapStart = snap.currentPage <= 0 || pagePosition.value <= -0.35f
        val effectiveMin = if (allowWrapStart) minP else 0
        val effectiveMax = if (allowWrapEnd) maxP else snap.items.lastIndex.coerceAtLeast(0)
        return rawTarget.coerceIn(effectiveMin, effectiveMax)
    }

    private fun settleAndCommit(
        epoch: Long,
        snap: CoverSnapshot,
        targetPage: Int,
        initialVelocityPages: Float
    ) {
        phase = CoverFlowPhase.SETTLING
        settleJob?.cancel()
        settleJob = scope.launch {
            pagePosition.animateTo(
                targetValue = targetPage.toFloat(),
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 240f),
                initialVelocity = initialVelocityPages
            )
            if (epoch != gestureEpoch || pendingCommitEpoch != epoch) return@launch

            // Clear commit eligibility BEFORE calling controller.select so synchronous callbacks cannot re-submit.
            pendingCommitEpoch = 0L
            val selection = snap.selectionAt(targetPage)
            if (selection == null) {
                val origin = snap.currentPage.coerceAtLeast(0)
                anchorLogicalPage = origin
                pagePosition.animateTo(origin.toFloat(), tween(durationMillis = 200, easing = FastOutSlowInEasing))
                if (epoch == gestureEpoch) startHoldTimer(epoch)
                return@launch
            }

            val result = controller.select(selection)
            val latest = controller.state.value
            when (result) {
                CoverResult.ACCEPTED -> {
                    selfAcceptedRevision = latest.revision
                    displaySnapshot = latest
                    val canonical = latest.currentPage.coerceAtLeast(0)
                    anchorLogicalPage = canonical
                    if (targetPage != canonical) {
                        pagePosition.snapTo(canonical.toFloat())
                    }
                    if (epoch == gestureEpoch) startHoldTimer(epoch)
                }

                CoverResult.UNCHANGED -> {
                    displaySnapshot = latest
                    anchorLogicalPage = latest.currentPage.coerceAtLeast(0)
                    if (epoch == gestureEpoch) startHoldTimer(epoch)
                }

                CoverResult.STALE -> {
                    dragSnapshot = null
                    if (!latest.canBrowse) {
                        displaySnapshot = latest
                        dismissImmediately()
                    } else {
                        displaySnapshot = latest
                        val canonical = latest.currentPage.coerceAtLeast(0)
                        anchorLogicalPage = canonical
                        pagePosition.animateTo(canonical.toFloat(), tween(durationMillis = 220, easing = FastOutSlowInEasing))
                        if (epoch == gestureEpoch) startHoldTimer(epoch)
                    }
                }

                CoverResult.UNAVAILABLE -> {
                    displaySnapshot = latest
                    dismissImmediately()
                }
            }
        }
    }

    fun endDrag(velocityXPxPerSec: Float) {
        if (phase != CoverFlowPhase.DRAGGING) return
        val epoch = gestureEpoch
        val snap = dragSnapshot
        if (snap == null) {
            cancelDrag()
            return
        }

        val step = stepWidthPx.coerceAtLeast(1f)
        val currentPx = pagePosition.value * step
        val projectedPx = splineBasedDecay<Float>(density).calculateTargetValue(currentPx, -velocityXPxPerSec)
        val projectedPages = projectedPx / step
        val basePage = pagePosition.value.roundToInt()
        val flickThresholdPx = with(density) { 260.dp.toPx() }
        val rawTarget = if (abs(velocityXPxPerSec) > flickThresholdPx && projectedPages.roundToInt() == basePage) {
            if (velocityXPxPerSec < 0f) basePage + 1 else basePage - 1
        } else {
            projectedPages.roundToInt()
        }
        val targetPage = clampedNearestPage(snap, rawTarget.coerceIn(basePage - 5, basePage + 5))
        val vPages = (-velocityXPxPerSec / step).coerceIn(-12f, 12f)
        settleAndCommit(epoch, snap, targetPage, vPages)
    }

    fun cancelDrag() {
        pendingCommitEpoch = 0L
        dragSnapshot = null
        settleJob?.cancel()
        holdJob?.cancel()
        if (!isActive) return
        val latest = controller.state.value
        if (!latest.canBrowse) {
            displaySnapshot = latest
            dismissImmediately()
            return
        }
        displaySnapshot = latest
        val canonical = latest.currentPage.coerceAtLeast(0)
        anchorLogicalPage = canonical
        val epoch = ++gestureEpoch
        phase = CoverFlowPhase.SETTLING
        settleJob = scope.launch {
            if (abs(pagePosition.value - canonical.toFloat()) > 0.001f) {
                pagePosition.animateTo(canonical.toFloat(), tween(durationMillis = 200, easing = FastOutSlowInEasing))
            } else {
                pagePosition.snapTo(canonical.toFloat())
            }
            if (epoch == gestureEpoch) startCollapse(epoch)
        }
    }

    fun onOverlayTouchUpWithoutDrag() {
        if (!isActive || phase == CoverFlowPhase.DRAGGING) return
        if (phase == CoverFlowPhase.SETTLING) {
            val snap = dragSnapshot
            if (pendingCommitEpoch == gestureEpoch && snap != null && snap.canBrowse) {
                val targetPage = clampedNearestPage(snap, pagePosition.value.roundToInt())
                settleAndCommit(gestureEpoch, snap, targetPage, initialVelocityPages = 0f)
            } else {
                val latest = controller.state.value
                if (!latest.canBrowse) {
                    displaySnapshot = latest
                    dismissImmediately()
                    return
                }
                displaySnapshot = latest
                val canonical = latest.currentPage.coerceAtLeast(0)
                anchorLogicalPage = canonical
                val alignEpoch = ++gestureEpoch
                settleJob?.cancel()
                settleJob = scope.launch {
                    if (abs(pagePosition.value - canonical.toFloat()) > 0.001f) {
                        pagePosition.animateTo(canonical.toFloat(), tween(durationMillis = 200, easing = FastOutSlowInEasing))
                    } else {
                        pagePosition.snapTo(canonical.toFloat())
                    }
                    if (alignEpoch == gestureEpoch) startHoldTimer(alignEpoch)
                }
            }
            return
        }
        if (holdJob?.isActive != true) {
            startHoldTimer(gestureEpoch)
        }
    }

    private fun startHoldTimer(epoch: Long) {
        holdJob?.cancel()
        phase = CoverFlowPhase.HOLDING
        holdJob = scope.launch {
            awaitMainLooperDelay(holdDurationMs)
            if (epoch == gestureEpoch && phase == CoverFlowPhase.HOLDING) {
                startCollapse(epoch)
            }
        }
    }

    private fun startCollapse(epoch: Long) {
        holdJob?.cancel()
        expandJob?.cancel()
        val latest = controller.state.value
        if (latest.canBrowse) {
            displaySnapshot = latest
            anchorLogicalPage = latest.currentPage.coerceAtLeast(0)
        }
        phase = CoverFlowPhase.COLLAPSING
        expandJob = scope.launch {
            expandProgress.animateTo(0f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
            if (epoch == gestureEpoch) {
                phase = CoverFlowPhase.CLOSED
                dragSnapshot = null
                pendingCommitEpoch = 0L
            }
        }
    }

    fun onExternalSnapshot(latest: CoverSnapshot) {
        if (!isActive) {
            displaySnapshot = latest
            return
        }
        // Same revision (e.g. isPlaying updated after buffering) or our own accepted commit: keep timer & animation intact.
        if (latest.revision == displaySnapshot.revision || latest.revision == selfAcceptedRevision) {
            displaySnapshot = latest
            return
        }
        // Genuine external change: invalidate any pending drag target and align to the new snapshot.
        if (!latest.canBrowse) {
            dismissImmediately()
            displaySnapshot = latest
            return
        }
        pendingCommitEpoch = 0L
        dragSnapshot = null
        settleJob?.cancel()
        holdJob?.cancel()
        displaySnapshot = latest
        val canonical = latest.currentPage.coerceAtLeast(0)
        anchorLogicalPage = canonical
        if (phase == CoverFlowPhase.COLLAPSING) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                pagePosition.snapTo(canonical.toFloat())
            }
        } else {
            val epoch = ++gestureEpoch
            phase = CoverFlowPhase.SETTLING
            settleJob = scope.launch {
                pagePosition.animateTo(canonical.toFloat(), tween(durationMillis = 220, easing = FastOutSlowInEasing))
                if (epoch == gestureEpoch) startHoldTimer(epoch)
            }
        }
    }

    fun dismissImmediately() {
        gestureEpoch += 1L
        pendingCommitEpoch = 0L
        dragSnapshot = null
        settleJob?.cancel()
        holdJob?.cancel()
        expandJob?.cancel()
        val latest = controller.state.value
        displaySnapshot = latest
        val canonical = latest.currentPage.coerceAtLeast(0)
        anchorLogicalPage = canonical
        phase = CoverFlowPhase.CLOSED
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            expandProgress.snapTo(0f)
            pagePosition.snapTo(canonical.toFloat())
        }
    }
}

@Composable
fun rememberCoverFlowState(
    controller: CoverFlowController,
    holdDurationMs: Long = 1500L
): CoverFlowState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    return remember(controller, scope, density, holdDurationMs) {
        CoverFlowState(controller, scope, density, holdDurationMs)
    }
}

private suspend fun awaitMainLooperDelay(delayMs: Long) {
    if (delayMs <= 0L) return
    val handler = Handler(Looper.getMainLooper())
    suspendCancellableCoroutine<Unit> { cont ->
        val runnable = Runnable {
            if (cont.isActive) cont.resume(Unit)
        }
        handler.postDelayed(runnable, delayMs)
        cont.invokeOnCancellation { handler.removeCallbacks(runnable) }
    }
}

/** Seamless horizontal gesture capture on artwork that preserves tap, vertical swipe, and small-screen scroll. */
@Composable
fun Modifier.coverFlowArtworkGesture(
    state: CoverFlowState,
    latestSnapshot: CoverSnapshot
): Modifier {
    val currentSnapshot by rememberUpdatedState(latestSnapshot)
    return this.pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var totalDx = 0f
            var totalDy = 0f
            var horizontalLocked = false
            val touchSlop = viewConfiguration.touchSlop
            var lockChange = down

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                if (change.isConsumed) break
                val delta = change.positionChange()
                totalDx += delta.x
                totalDy += delta.y
                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                    if (abs(totalDx) > abs(totalDy) * 1.15f && currentSnapshot.canBrowse) {
                        horizontalLocked = true
                        lockChange = change
                        change.consume()
                    }
                    break
                }
            }

            if (!horizontalLocked) return@awaitEachGesture

            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            if (lockChange.uptimeMillis != down.uptimeMillis || lockChange.position != down.position) {
                tracker.addPointerInputChange(lockChange)
            }
            state.beginDragFromArtwork(currentSnapshot, totalDx)

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || change.isConsumed) {
                    state.cancelDrag()
                    break
                }
                if (!change.pressed) {
                    if (change.changedToUp() && event.type == PointerEventType.Release) {
                        tracker.addPointerInputChange(change)
                        change.consume()
                        state.endDrag(tracker.calculateVelocity().x)
                    } else {
                        state.cancelDrag()
                    }
                    break
                }
                val dx = change.positionChange().x
                tracker.addPointerInputChange(change)
                change.consume()
                state.dragBy(dx)
            }
        }
    }
}

@Composable
fun CoverFlowOverlay(
    state: CoverFlowState,
    latestSnapshot: CoverSnapshot,
    artworkBounds: Rect?,
    coverId: String,
    colors: ResolvedColors,
    modifier: Modifier = Modifier,
    errorMessage: String = ""
) {
    if (!state.isActive && state.expandFraction <= 0.001f) return

    val snap = state.displaySnapshot
    val density = LocalDensity.current
    val currentSnapshot by rememberUpdatedState(latestSnapshot)
    var overlayCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var stageCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val stageCenterInOverlay: Offset? = remember(overlayCoords, stageCoords) {
        val oc = overlayCoords
        val sc = stageCoords
        if (oc != null && oc.isAttached && sc != null && sc.isAttached) {
            oc.localPositionOf(sc, Offset(sc.size.width / 2f, sc.size.height / 2f))
        } else null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayCoords = it }
            .testTag(CoverFlowTags.OVERLAY)
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (state.phase == CoverFlowPhase.DRAGGING) return@awaitEachGesture
                    down.consume()
                    state.onOverlayTouchDown()

                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var totalDx = 0f
                    var dragging = false
                    val dragSlop = viewConfiguration.touchSlop * 0.5f

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            state.cancelDrag()
                            break
                        }
                        if (!change.pressed) {
                            if (change.changedToUp() && event.type == PointerEventType.Release) {
                                tracker.addPointerInputChange(change)
                                change.consume()
                                if (dragging) {
                                    state.endDrag(tracker.calculateVelocity().x)
                                } else {
                                    state.onOverlayTouchUpWithoutDrag()
                                }
                            } else {
                                state.cancelDrag()
                            }
                            break
                        }
                        val dx = change.positionChange().x
                        tracker.addPointerInputChange(change)
                        change.consume()
                        if (!dragging) {
                            totalDx += dx
                            if (abs(totalDx) > dragSlop) {
                                dragging = true
                                state.beginDragFromOverlay(currentSnapshot, totalDx)
                            }
                        } else {
                            state.dragBy(dx)
                        }
                    }
                }
            }
    ) {
        // Subtle scrim keeps the active theme background & effects visible while separating the 3D carousel.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = state.expandFraction }
                .background(colors.background.copy(alpha = if (colors.isDark) 0.42f else 0.28f))
        )

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            val isLandscape = maxWidth > maxHeight
            val errorReserve = if (errorMessage.isNotBlank()) with(density) { maxOf(44.dp, 34.sp.toDp() + 24.dp) } else 0.dp
            val topMargin = (if (isLandscape) 14.dp else 40.dp) + errorReserve
            val metadataReserve = with(density) {
                if (isLandscape) maxOf(76.dp, 58.sp.toDp() + 22.dp)
                else maxOf(102.dp, 72.sp.toDp() + 34.dp)
            }
            val stageHeight = (maxHeight - topMargin - metadataReserve).coerceAtLeast(108.dp)
            val centerCardSize = if (isLandscape) {
                minOf(maxWidth * 0.25f, stageHeight * 0.84f).coerceIn(108.dp, 216.dp)
            } else {
                minOf(maxWidth * 0.62f, stageHeight * 0.70f).coerceIn(136.dp, 276.dp)
            }
            val cardSizePx = with(density) { centerCardSize.toPx() }.coerceAtLeast(1f)
            val stepFactor = if (isLandscape) 0.80f else 0.74f
            state.stepWidthPx = cardSizePx * stepFactor

            val e = state.expandFraction
            val metadataAlpha = ((e - 0.15f) / 0.85f).coerceIn(0f, 1f)

            if (errorMessage.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 24.dp, vertical = 8.dp)
                        .testTag(ThemeTags.PLAYER_ERROR_NOTICE)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.sheetSurface)
                        .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Label(errorMessage, 12, colors.text, bold = true, lines = 2)
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = topMargin),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // 3D Carousel Stage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageHeight)
                        .onGloballyPositioned { stageCoords = it },
                    contentAlignment = Alignment.Center
                ) {
                    val minP = state.minLogicalPage(snap)
                    val maxP = state.maxLogicalPage(snap)
                    val renderRadius = if (isLandscape) 3 else 2
                    val centerInt = state.pagePosition.value.roundToInt().coerceIn(minP, maxP)
                    val startPage = (centerInt - renderRadius).coerceAtLeast(minP)
                    val endPage = (centerInt + renderRadius).coerceAtMost(maxP)

                    for (logicalPage in startPage..endPage) {
                        val item = snap.itemAt(logicalPage)
                        if (item != null) {
                            key("cf_page_$logicalPage") {
                                val offset = logicalPage - state.pagePosition.value
                                val absOff = abs(offset)
                                val dir = sign(offset)

                                val scale = when {
                                    absOff <= 1f -> lerp(1f, 0.84f, absOff)
                                    absOff <= 2f -> lerp(0.84f, 0.72f, absOff - 1f)
                                    else -> lerp(0.72f, 0.60f, (absOff - 2f).coerceIn(0f, 1f))
                                }
                                val rotMag = when {
                                    absOff <= 1f -> lerp(0f, 36f, absOff)
                                    absOff <= 2f -> lerp(36f, 48f, absOff - 1f)
                                    else -> lerp(48f, 54f, (absOff - 2f).coerceIn(0f, 1f))
                                }
                                // Positive rotationY pulls the left edge forward and pushes the right edge away;
                                // right cards (+dir) rotate +rotMag and left cards (-dir) rotate -rotMag so outer edges recede into depth.
                                val rotY = dir * rotMag

                                val rawTxRatio = if (isLandscape) {
                                    when {
                                        absOff <= 1f -> 0.80f * absOff
                                        absOff <= 2f -> 0.80f + 0.62f * (absOff - 1f)
                                        else -> 0.80f + 0.62f + 0.46f * (absOff - 2f).coerceIn(0f, 1f)
                                    }
                                } else {
                                    when {
                                        absOff <= 1f -> 0.74f * absOff
                                        else -> 0.74f + 0.48f * (absOff - 1f).coerceIn(0f, 1.4f)
                                    }
                                }

                                val baseAlpha = if (isLandscape) {
                                    when {
                                        absOff <= 1f -> lerp(1f, 0.94f, absOff)
                                        absOff <= 2f -> lerp(0.94f, 0.82f, absOff - 1f)
                                        else -> lerp(0.82f, 0f, (absOff - 2f).coerceIn(0f, 1f))
                                    }
                                } else {
                                    when {
                                        absOff <= 1f -> lerp(1f, 0.94f, absOff)
                                        absOff <= 2f -> lerp(0.94f, 0.12f, absOff - 1f)
                                        else -> 0f
                                    }
                                }

                                val isAnchor = logicalPage == state.anchorLogicalPage
                                val bounds = artworkBounds
                                val stageCenter = stageCenterInOverlay
                                val morphActive = isAnchor && bounds != null && stageCenter != null
                                val restRatio = if (morphActive) {
                                    when (coverId) {
                                        "vinyl" -> (bounds.width * 0.414f) / cardSizePx
                                        "aurora" -> (bounds.width * 0.92f) / cardSizePx
                                        else -> bounds.width / cardSizePx
                                    }.coerceAtLeast(0.15f)
                                } else 1f
                                val rawTx = dir * rawTxRatio * cardSizePx
                                val finalTx = when {
                                    morphActive -> lerp(0f, rawTx, e) + (bounds.center.x - stageCenter.x) * (1f - e)
                                    !isAnchor -> rawTx * lerp(0.55f, 1f, e)
                                    else -> rawTx
                                }
                                val finalTy = if (morphActive) {
                                    (bounds.center.y - stageCenter.y) * (1f - e)
                                } else 0f
                                val finalScale = if (morphActive) lerp(restRatio, scale, e) else scale
                                val finalRotY = if (morphActive) lerp(0f, rotY, e) else rotY
                                val cardAlpha = when {
                                    morphActive -> when (coverId) {
                                        "vinyl" -> (e / 0.25f).coerceIn(0f, 1f) * baseAlpha
                                        "aurora" -> (e / 0.15f).coerceIn(0f, 1f) * baseAlpha
                                        else -> if (e <= 0.01f) 0f else baseAlpha
                                    }
                                    !isAnchor -> baseAlpha * ((e - 0.12f) / 0.88f).coerceIn(0f, 1f)
                                    else -> baseAlpha
                                }
                                val cornerRadiusDp = if (isAnchor) {
                                    when (coverId) {
                                        "vinyl" -> lerpDp(centerCardSize / 2f, 16.dp, e)
                                        "aurora" -> lerpDp(24.dp, 20.dp, e)
                                        else -> 18.dp
                                    }
                                } else {
                                    when (coverId) {
                                        "aurora" -> 20.dp
                                        "vinyl" -> 16.dp
                                        else -> 18.dp
                                    }
                                }

                                val cardShape = RoundedCornerShape(cornerRadiusDp)
                                val rimBrush = when (coverId) {
                                    "aurora" -> Brush.linearGradient(
                                        listOf(
                                            Color.White.copy(alpha = 0.50f),
                                            colors.accent.copy(alpha = 0.45f),
                                            Color.White.copy(alpha = 0.16f)
                                        )
                                    )
                                    "vinyl" -> {
                                        val brass = lerp(colors.accent, Color(0xffe7c083), 0.52f)
                                        Brush.linearGradient(
                                            listOf(brass.copy(alpha = 0.65f), brass.copy(alpha = 0.24f))
                                        )
                                    }
                                    else -> Brush.linearGradient(
                                        listOf(Color.White.copy(alpha = 0.68f), colors.accent.copy(alpha = 0.22f))
                                    )
                                }
                                val depthShade = lerp(0f, 0.34f, (absOff / 2f).coerceIn(0f, 1f))
                                val isPlayingThis = item.queueIndex == snap.currentIndex && snap.isPlaying

                                Box(
                                    modifier = Modifier
                                        .size(centerCardSize)
                                        .zIndex(10f - absOff)
                                        .testTag(CoverFlowTags.card(logicalPage))
                                        .graphicsLayer {
                                            translationX = finalTx
                                            translationY = finalTy
                                            scaleX = finalScale
                                            scaleY = finalScale
                                            rotationY = finalRotY
                                            alpha = cardAlpha
                                            cameraDistance = 14f * density.density
                                        }
                                        .shadow(
                                            elevation = if (absOff < 0.5f) 20.dp else 10.dp,
                                            shape = cardShape,
                                            ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.55f else 0.24f),
                                            spotColor = colors.accent.copy(alpha = 0.28f)
                                        )
                                        .clip(cardShape)
                                        .border(1.2.dp, rimBrush, cardShape)
                                ) {
                                    Art(item.song, Modifier.fillMaxSize())
                                    if (depthShade > 0.005f) {
                                        Box(
                                            Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = depthShade))
                                        )
                                    }
                                    if (isPlayingThis) {
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .testTag(CoverFlowTags.PLAYING_BADGE)
                                                .clip(CircleShape)
                                                .background(colors.sheetSurface.copy(alpha = 0.90f))
                                                .border(1.dp, colors.accent.copy(alpha = 0.45f), CircleShape)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.GraphicEq,
                                                contentDescription = "正在播放",
                                                tint = colors.accent,
                                                modifier = Modifier
                                                    .size(13.dp)
                                                    .testTag(CoverFlowTags.playingBadge(item.queueIndex))
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "正在播放",
                                                color = colors.text,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Centered Metadata Block below the 3D carousel
                val focused = state.focusedItem
                val displayPos = if (focused != null && snap.items.isNotEmpty()) {
                    val idx = snap.items.indexOfFirst { it.queueIndex == focused.queueIndex }
                    if (idx >= 0) idx + 1 else (state.focusedLogicalPage + 1).coerceIn(1, snap.items.size)
                } else 0

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(metadataReserve)
                        .padding(horizontal = 24.dp)
                        .graphicsLayer { alpha = metadataAlpha },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = focused?.song?.title.orEmpty(),
                        color = colors.text,
                        fontSize = if (isLandscape) 18.sp else 21.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(CoverFlowTags.CENTER_TITLE)
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = focused?.song?.artist.orEmpty(),
                        color = colors.text.copy(alpha = 0.74f),
                        fontSize = if (isLandscape) 13.sp else 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(CoverFlowTags.CENTER_ARTIST)
                    )
                    if (snap.items.isNotEmpty() && displayPos > 0) {
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(colors.sheetSurface.copy(alpha = 0.72f))
                                .border(1.dp, colors.border, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "$displayPos / ${snap.items.size}",
                                color = colors.dim,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag(CoverFlowTags.CENTER_POSITION)
                            )
                        }
                    }
                }
            }
        }
    }
}

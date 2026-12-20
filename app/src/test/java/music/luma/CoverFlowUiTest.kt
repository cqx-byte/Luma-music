package music.luma

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.core.view.descendants
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.StateFlow
import music.luma.coverflow.CoverFlowController
import music.luma.coverflow.CoverResult
import music.luma.coverflow.CoverSelection
import music.luma.coverflow.CoverSnapshot
import music.luma.coverflow.FakeCoverFlowController
import music.luma.playerui.CoverFlowTags
import music.luma.theme.FakeThemeRepository
import music.luma.theme.Module
import music.luma.theme.ModuleSize
import music.luma.theme.ThemeLoad
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile
import music.luma.theme.ThemeResult
import music.luma.themeui.LocalLumaTheme
import music.luma.themeui.ThemeTags
import music.luma.themeui.rememberAnimatedThemeTokens
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

private class RecordingCoverFlowController(
    private val delegate: CoverFlowController
) : CoverFlowController {
    override val state: StateFlow<CoverSnapshot> get() = delegate.state
    val calls = mutableListOf<Pair<CoverSelection, CoverResult>>()

    override fun select(target: CoverSelection): CoverResult {
        val res = delegate.select(target)
        calls.add(target to res)
        return res
    }
}

private fun allNodes(activity: ComponentActivity): List<SemanticsNode> {
    val root = (activity.window.decorView as ViewGroup).descendants
        .filterIsInstance<ViewRootForTest>().firstOrNull()
        ?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
    fun walk(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::walk)
    return walk(root)
}

private fun findByTag(activity: ComponentActivity, tag: String): SemanticsNode? =
    allNodes(activity).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

private fun textOfTag(activity: ComponentActivity, tag: String): String? =
    findByTag(activity, tag)?.config?.getOrNull(SemanticsProperties.Text)
        ?.joinToString("") { it.text }

private fun advanceMs(totalMs: Long, stepMs: Long = 16L) {
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    var elapsed = 0L
    while (elapsed < totalMs) {
        val dt = minOf(stepMs, totalMs - elapsed)
        looper.idleFor(Duration.ofMillis(dt))
        elapsed += dt
    }
    looper.idleFor(Duration.ofMillis(1))
}

private fun dispatchDrag(
    activity: ComponentActivity,
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    steps: Int = 12,
    durationMs: Long = 240L,
    release: Boolean = true
): Long {
    val view = activity.window.decorView
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    val downTime = SystemClock.uptimeMillis()
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY, 0)
    view.dispatchTouchEvent(down)
    down.recycle()
    looper.idleFor(Duration.ofMillis(16))

    val dt = (durationMs / steps).coerceAtLeast(16L)
    var lastTime = downTime
    for (i in 1..steps) {
        val f = i.toFloat() / steps
        val x = startX + (endX - startX) * f
        val y = startY + (endY - startY) * f
        lastTime += dt
        val move = MotionEvent.obtain(downTime, lastTime, MotionEvent.ACTION_MOVE, x, y, 0)
        view.dispatchTouchEvent(move)
        move.recycle()
        looper.idleFor(Duration.ofMillis(dt))
    }
    if (release) {
        lastTime += 16L
        val up = MotionEvent.obtain(downTime, lastTime, MotionEvent.ACTION_UP, endX, endY, 0)
        view.dispatchTouchEvent(up)
        up.recycle()
        looper.idleFor(Duration.ofMillis(16))
    }
    return downTime
}

private fun releasePointer(activity: ComponentActivity, downTime: Long, x: Float, y: Float) {
    val view = activity.window.decorView
    val t = SystemClock.uptimeMillis()
    val up = MotionEvent.obtain(downTime, t, MotionEvent.ACTION_UP, x, y, 0)
    view.dispatchTouchEvent(up)
    up.recycle()
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
}

private fun dispatchTap(activity: ComponentActivity, x: Float, y: Float) {
    val view = activity.window.decorView
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    val downTime = SystemClock.uptimeMillis()
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    view.dispatchTouchEvent(down)
    down.recycle()
    looper.idleFor(Duration.ofMillis(40))
    val up = MotionEvent.obtain(downTime, downTime + 40L, MotionEvent.ACTION_UP, x, y, 0)
    view.dispatchTouchEvent(up)
    up.recycle()
    looper.idleFor(Duration.ofMillis(40))
}

private fun capturePng(activity: ComponentActivity, name: String, settleMs: Long = 160L): Bitmap {
    advanceMs(settleMs)
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    val view = activity.window.decorView
    repeat(8) {
        looper.idleFor(Duration.ofMillis(32))
        Thread.sleep(15)
    }
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    var result = -1
    PixelCopy.request(activity.window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
    looper.idleFor(Duration.ofMillis(100))
    check(result == PixelCopy.SUCCESS)
    File("build/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bitmap
}

private fun waitUntil(maxMs: Long = 2500L, stepMs: Long = 32L, predicate: () -> Boolean) {
    var elapsed = 0L
    while (elapsed < maxMs) {
        if (predicate()) return
        advanceMs(stepMs)
        elapsed += stepMs
    }
}

private fun hostPlayer(
    activity: ComponentActivity,
    controller: CoverFlowController,
    profile: ThemeProfile = ThemePresets.installed.first { it.id == "sakura" },
    fontScale: Float = 1f,
    holdMs: Long = 1500L,
    onUi: (Ui) -> Unit = {}
) {
    activity.setContent {
        val scope = rememberCoroutineScope()
        val u = remember { Ui(activity, scope).apply { full = true } }
        onUi(u)
        val tokens = rememberAnimatedThemeTokens(profile, null)
        val baseDensity = LocalDensity.current
        MaterialTheme {
            Surface(color = tokens.background, contentColor = tokens.text) {
                CompositionLocalProvider(
                    LocalUi provides u,
                    LocalLumaTheme provides tokens,
                    LocalDensity provides Density(baseDensity.density, fontScale)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        NowPlaying(coverFlowController = controller, coverFlowHoldMs = holdMs)
                    }
                }
            }
        }
    }
    advanceMs(250)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h890dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverFlowUiTest {

    @After
    fun tearDown() {
        Playback.failure = ""
        ShadowChoreographer.setPaused(false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun singleSwipeFromArtworkCommitsOnceAndCollapsesAfterHold() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot

            // Continuous horizontal drag across 1-2 cards WITHOUT lifting finger.
            val dt = dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.25f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.48f,
                endY = art.center.y,
                steps = 10,
                durationMs = 450L,
                release = false
            )
            advanceMs(160)
            assertNotNull("Overlay should open mid-drag", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals("Must NOT commit while finger is still down", 0, spy.calls.size)
            val midTitle = textOfTag(a, CoverFlowTags.CENTER_TITLE)
            assertTrue("Center title should update while dragging, got $midTitle", midTitle != demos[0].title)

            // Release finger and wait for spring settle.
            releasePointer(a, dt, art.center.x - art.width * 0.48f, art.center.y)
            waitUntil { spy.calls.size == 1 }
            assertEquals(1, spy.calls.size)
            assertEquals(CoverResult.ACCEPTED, spy.calls.single().second)
            assertTrue("Selected song should auto-play", fake.state.value.isPlaying)
            advanceMs(100)
            assertNotNull("Playing badge should show on active track", findByTag(a, CoverFlowTags.PLAYING_BADGE))

            // Hold check: 1000ms (< 1500ms) -> STILL open.
            advanceMs(1000)
            assertNotNull("Overlay must remain open at 1.0s during 1.5s hold", findByTag(a, CoverFlowTags.OVERLAY))

            // Wait past 1.5s hold + 240ms collapse.
            waitUntil(maxMs = 1500L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            assertNull("Overlay should collapse after 1.5s hold", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals("Must not double-commit on collapse", 1, spy.calls.size)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun secondDragAtOneSecondCancelsFirstHoldTimer() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot

            // Drag #1 to next song.
            dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.30f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.40f,
                endY = art.center.y,
                steps = 10,
                durationMs = 420L
            )
            waitUntil { spy.calls.size == 1 }
            assertEquals(1, fake.state.value.currentIndex)

            // Wait 1.0s into the first hold timer, then drag #2!
            advanceMs(1000)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))
            val w = a.window.decorView.width.toFloat()
            val h = a.window.decorView.height.toFloat()
            dispatchDrag(
                a,
                startX = w * 0.72f,
                startY = h * 0.45f,
                endX = w * 0.22f,
                endY = h * 0.45f,
                steps = 10,
                durationMs = 420L
            )
            waitUntil { spy.calls.size == 2 }
            assertEquals(CoverResult.ACCEPTED, spy.calls[1].second)

            // 1.0s after drag #2 (well past drag #1's 1.5s mark!) -> MUST still be open.
            advanceMs(1000)
            assertNotNull("Second drag must cancel old 1.5s hold timer", findByTag(a, CoverFlowTags.OVERLAY))

            // Now let the second 1.5s timer + collapse finish.
            waitUntil(maxMs = 1500L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            assertNull(findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(2, spy.calls.size)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun originReturnBoundaryDuplicateAndNonBrowsableQueues() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        // 1) Origin return while paused (repeatAll = false).
        val fake = FakeCoverFlowController(songs = demos, playing = false, repeatAll = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            // Drag right at page 0 (no previousAtStart) -> bounces back to origin -> UNCHANGED, stays paused.
            dispatchDrag(
                a,
                startX = art.center.x - art.width * 0.20f,
                startY = art.center.y,
                endX = art.center.x + art.width * 0.25f,
                endY = art.center.y,
                steps = 8,
                durationMs = 360L
            )
            waitUntil { spy.calls.isNotEmpty() }
            assertEquals(CoverResult.UNCHANGED, spy.calls.last().second)
            assertFalse("Returning to origin must stay paused", fake.state.value.isPlaying)
            waitUntil(maxMs = 2400L) { findByTag(a, CoverFlowTags.OVERLAY) == null }

            // 2) Duplicate songs queue [A, B, A].
            val dupSongs = listOf(demos[0], demos[1], demos[0])
            fake.replaceQueue(dupSongs, currentIndex = 0, playing = false)
            spy.calls.clear()
            advanceMs(120)
            dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.35f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.45f,
                endY = art.center.y,
                steps = 6,
                durationMs = 130L
            )
            waitUntil { spy.calls.isNotEmpty() }
            assertEquals(CoverResult.ACCEPTED, spy.calls.last().second)
            assertTrue("Duplicate queue should select valid non-zero index", fake.state.value.currentIndex in 1..2)
            waitUntil(maxMs = 2400L) { findByTag(a, CoverFlowTags.OVERLAY) == null }

            // 3) Empty and single-song queues disable Cover Flow.
            fake.replaceQueue(emptyList())
            spy.calls.clear()
            advanceMs(120)
            dispatchDrag(a, art.center.x + 120f, art.center.y, art.center.x - 160f, art.center.y)
            advanceMs(250)
            assertNull("Empty queue must not open overlay", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(0, spy.calls.size)

            fake.replaceQueue(listOf(demos[0]), currentIndex = 0, playing = false)
            advanceMs(120)
            dispatchDrag(a, art.center.x + 120f, art.center.y, art.center.x - 160f, art.center.y)
            advanceMs(250)
            assertNull("Single-song queue must not open overlay", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(0, spy.calls.size)
        } finally {
            activity.pause().stop().destroy()
            advanceMs(32)
        }

        // 4) repeatAll = true boundary wrap page -1.
        val repeatFake = FakeCoverFlowController(songs = demos, playing = false, repeatAll = true)
        val repeatSpy = RecordingCoverFlowController(repeatFake)
        val act2 = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = act2.get()
            hostPlayer(a, repeatSpy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            dispatchDrag(
                a,
                startX = art.center.x - art.width * 0.30f,
                startY = art.center.y,
                endX = art.center.x + art.width * 0.42f,
                endY = art.center.y,
                steps = 10,
                durationMs = 420L
            )
            waitUntil { repeatSpy.calls.isNotEmpty() }
            assertEquals(CoverResult.ACCEPTED, repeatSpy.calls.last().second)
            assertEquals("Wrapping left from 0 should select last song", demos.lastIndex, repeatFake.state.value.currentIndex)
        } finally {
            act2.pause().stop().destroy()
        }
    }

    @Test
    fun externalQueueReplacementMidDragInvalidatesOldTarget() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot

            val dt = dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.25f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.45f,
                endY = art.center.y,
                steps = 8,
                durationMs = 360L,
                release = false
            )
            advanceMs(120)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))

            // External queue replacement mid-drag.
            val reversed = demos.reversed()
            fake.replaceQueue(reversed, currentIndex = 0, playing = true)
            advanceMs(120)
            releasePointer(a, dt, art.center.x - art.width * 0.45f, art.center.y)
            advanceMs(400)

            assertEquals("Old drag must NOT overwrite new queue index", 0, fake.state.value.currentIndex)
            assertEquals(reversed[0], fake.state.value.itemAt(fake.state.value.currentPage)?.song)
            assertTrue("No accepted commit from stale drag", spy.calls.none { it.second == CoverResult.ACCEPTED })
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun existingGesturesPreservedAndDiagonalRulesWork() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var uiRef: Ui? = null
        try {
            val a = activity.get()
            hostPlayer(a, spy) { uiRef = it }
            val u = requireNotNull(uiRef)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot

            // 1) Tap opens lyrics.
            dispatchTap(a, art.center.x, art.center.y)
            advanceMs(400)
            assertTrue("Tap on artwork must open lyrics", u.words)
            assertNull(findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(0, spy.calls.size)
            u.words = false
            advanceMs(450)

            // 2) Vertical swipe down closes player.
            dispatchDrag(a, art.center.x, art.center.y - 80f, art.center.x, art.center.y + 320f, steps = 8, durationMs = 200L)
            advanceMs(250)
            assertFalse("Vertical down swipe must close player", u.full)
            assertNull(findByTag(a, CoverFlowTags.OVERLAY))
            u.full = true
            advanceMs(250)

            // 3) Vertical swipe up opens lyrics.
            dispatchDrag(a, art.center.x, art.center.y + 80f, art.center.x, art.center.y - 280f, steps = 8, durationMs = 200L)
            advanceMs(400)
            assertTrue("Vertical up swipe must open lyrics", u.words)
            assertNull(findByTag(a, CoverFlowTags.OVERLAY))
            u.words = false
            advanceMs(450)

            // 4) Steep diagonal (vertical-dominant) does NOT open Cover Flow.
            dispatchDrag(a, art.center.x, art.center.y, art.center.x + 35f, art.center.y + 180f, steps = 8, durationMs = 240L)
            advanceMs(200)
            assertNull("Vertical-leaning diagonal must not open Cover Flow", findByTag(a, CoverFlowTags.OVERLAY))
            u.full = true
            u.words = false
            advanceMs(250)

            // 5) Shallow diagonal (horizontal-dominant) DOES open Cover Flow.
            val artNow = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val dt = dispatchDrag(
                a,
                artNow.center.x + 95f,
                artNow.center.y,
                artNow.center.x - 190f,
                artNow.center.y + 24f,
                steps = 10,
                durationMs = 360L,
                release = false
            )
            advanceMs(180)
            assertNotNull("Horizontal-leaning diagonal must open Cover Flow", findByTag(a, CoverFlowTags.OVERLAY))
            releasePointer(a, dt, artNow.center.x - 190f, artNow.center.y + 24f)
            waitUntil { spy.calls.isNotEmpty() }
            assertEquals(1, spy.calls.size)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp-420dpi")
    fun smallScreenLargeFontKeepsScrollAndCoverFlowReadable() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = true)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, fake, fontScale = 1.3f)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            // Horizontal swipe opens Cover Flow with title & card within viewport.
            val dt = dispatchDrag(
                a,
                art.center.x + art.width * 0.25f,
                art.center.y,
                art.center.x - art.width * 0.45f,
                art.center.y,
                steps = 8,
                durationMs = 360L,
                release = false
            )
            advanceMs(220)
            val vw = a.window.decorView.width.toFloat()
            val vh = a.window.decorView.height.toFloat()
            val titleNode = requireNotNull(findByTag(a, CoverFlowTags.CENTER_TITLE))
            assertTrue("Center title must fit vertically inside small screen", titleNode.boundsInRoot.bottom <= vh + 2f)
            assertTrue("Center title must fit horizontally inside small screen", titleNode.boundsInRoot.right <= vw + 2f)
            releasePointer(a, dt, art.center.x - art.width * 0.45f, art.center.y)
            advanceMs(250)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun realPlaybackControllerIntegrationSequentialAndShuffled() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(MusicService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            service.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val player = Playback.player as ExoPlayer
            Playback.play(demos, demos.first(), auto = false)
            val transitions = mutableListOf<Int>()
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    transitions.add(player.currentMediaItemIndex)
                }
            })

            val a = activity.get()
            hostPlayer(a, Playback.coverFlow)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot

            // Fling left across multiple cards to select a later song in 1 transition.
            dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.38f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.55f,
                endY = art.center.y,
                steps = 5,
                durationMs = 110L
            )
            waitUntil(maxMs = 3000L) { player.currentMediaItemIndex != 0 }
            assertTrue("Expected jump past 0", player.currentMediaItemIndex > 0)
            assertTrue("Real player should auto-play on accept", player.playWhenReady)
            assertEquals("Only ONE real Media3 transition should occur", 1, transitions.size)
            assertEquals(demos[player.currentMediaItemIndex], Playback.current)

            // Wait for collapse, then verify Media3 fixed shuffle order [0, 3, 1, 2, 4].
            waitUntil(maxMs = 2600L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            Playback.play(demos, demos.first(), auto = false)
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 3, 1, 2, 4), 17L))
            player.shuffleModeEnabled = true
            advanceMs(150)

            dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.28f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.42f,
                endY = art.center.y,
                steps = 10,
                durationMs = 450L
            )
            waitUntil(maxMs = 3000L) { player.currentMediaItemIndex != 0 }
            assertEquals("Shuffled swipe 1 page should hit queueIndex 3", 3, player.currentMediaItemIndex)
            assertEquals("Next item in shuffle order should still be 1", 1, player.nextMediaItemIndex)

            // Error banner remains visible even during Cover Flow hold.
            Playback.failure = "网络超时"
            advanceMs(120)
            assertNotNull("Error notice must remain visible during Cover Flow", findByTag(a, ThemeTags.PLAYER_ERROR_NOTICE))
            Playback.failure = ""
        } finally {
            Playback.failure = ""
            activity.pause().stop().destroy()
            service.destroy()
        }
    }

    @Test
    fun portraitThemesAndReorderedLayoutsRenderCleanly() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val sakura = ThemePresets.installed.first { it.id == "sakura" }
        val vinyl = ThemePresets.installed.first { it.id == "vinyl" }
        // 1) Sakura portrait capture
        val fake = FakeCoverFlowController(songs = demos, currentIndex = 2, playing = true)
        val actSakura = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actSakura.get()
            hostPlayer(a, fake, profile = sakura)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val dt = dispatchDrag(a, art.center.x + 40f, art.center.y, art.center.x - 40f, art.center.y, steps = 4, durationMs = 120L, release = false)
            advanceMs(260)
            assertNotNull("Sakura Cover Flow overlay must expand", findByTag(a, CoverFlowTags.OVERLAY))
            capturePng(a, "coverflow_portrait_sakura", settleMs = 120L)
            releasePointer(a, dt, art.center.x - 40f, art.center.y)
        } finally {
            actSakura.pause().stop().destroy()
            advanceMs(32)
        }

        // 2) Vinyl portrait capture + reordered layout (transport -> metadata -> artwork, size S)
        val vinylReordered = vinyl.copy(
            playerLayout = listOf(
                Module("transport"),
                Module("metadata"),
                Module("artwork", size = ModuleSize.S)
            )
        )
        val actVinyl = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actVinyl.get()
            hostPlayer(a, fake, profile = vinylReordered)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val dt = dispatchDrag(a, art.center.x + 40f, art.center.y, art.center.x - 40f, art.center.y, steps = 4, durationMs = 120L, release = false)
            advanceMs(260)
            assertNotNull("Vinyl Cover Flow overlay must expand", findByTag(a, CoverFlowTags.OVERLAY))
            capturePng(a, "coverflow_portrait_vinyl", settleMs = 120L)
            releasePointer(a, dt, art.center.x - 40f, art.center.y)
        } finally {
            actVinyl.pause().stop().destroy()
            advanceMs(32)
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-160dpi")
    fun landscapeShowsFiveCardsAndRendersAuroraCleanly() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, currentIndex = 2, playing = true)
        val act = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = act.get()
            hostPlayer(a, fake, profile = ThemePresets.installed.first { it.id == "aurora" })
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val dt = dispatchDrag(a, art.center.x + 24f, art.center.y, art.center.x - 24f, art.center.y, steps = 4, durationMs = 120L, release = false)
            advanceMs(280)
            assertNotNull("Aurora landscape Cover Flow overlay must expand", findByTag(a, CoverFlowTags.OVERLAY))
            for (p in 0..4) {
                assertNotNull("Landscape should render all 5 cards (missing $p)", findByTag(a, CoverFlowTags.card(p)))
            }
            val titleNode = requireNotNull(findByTag(a, CoverFlowTags.CENTER_TITLE))
            val vh = a.window.decorView.height.toFloat()
            assertTrue("Landscape title must be unclipped vertically", titleNode.boundsInRoot.bottom <= vh + 2f)
            capturePng(a, "coverflow_landscape_aurora", settleMs = 120L)
            releasePointer(a, dt, art.center.x - 24f, art.center.y)
        } finally {
            act.pause().stop().destroy()
            advanceMs(32)
        }
    }

    @Test
    fun mainActivityRecreationPreservesPlayerPageWithoutCommitting() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(MusicService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            service.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val a = controller.get()
            advanceMs(3000) // Let CubeIntro finish
            // Open full player via mini-dock tap at bottom-right.
            val w = a.window.decorView.width.toFloat()
            val h = a.window.decorView.height.toFloat()
            dispatchTap(a, w * 0.86f, h * 0.94f)
            repeat(16) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
                Thread.sleep(20)
            }
            a.window.decorView.requestLayout()
            capturePng(a, "coverflow_before_rotate", settleMs = 120L)
            val rootNode = findByTag(a, ThemeTags.PLAYER_ROOT)
            assertNotNull("Full player should be open before rotation", rootNode)
            val artNode = findByTag(a, CoverFlowTags.ARTWORK_TOUCH)
            val allTexts = allNodes(a).mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { s -> s.text }
            }.take(20)
            assertNotNull(
                "ARTWORK_TOUCH missing! bounds=${rootNode?.boundsInRoot} children=${rootNode?.children?.size} allTexts=$allTexts",
                artNode
            )
            val art = artNode!!.boundsInRoot

            // Start an active Cover Flow drag before rotation (holding finger down).
            dispatchDrag(
                a,
                startX = art.center.x + art.width * 0.25f,
                startY = art.center.y,
                endX = art.center.x - art.width * 0.35f,
                endY = art.center.y,
                steps = 6,
                durationMs = 200L,
                release = false
            )
            advanceMs(220)
            assertNotNull("Cover Flow overlay should be open before rotation", findByTag(a, CoverFlowTags.OVERLAY))

            val beforeSong = Playback.current
            val beforeRev = Playback.coverFlow.state.value.revision
            val savedState = Bundle()
            controller.pause().saveInstanceState(savedState).stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            val recreatedController = Robolectric.buildActivity(MainActivity::class.java)
                .create(savedState)
                .start()
                .restoreInstanceState(savedState)
                .postCreate(savedState)
                .resume()
                .visible()
            try {
                repeat(16) {
                    Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
                    Thread.sleep(15)
                }
                val recreated = recreatedController.get()
                assertNotNull("Full player must survive rotation/recreation", findByTag(recreated, ThemeTags.PLAYER_ROOT))
                assertNull("Cover Flow preview must be dismissed after rotation", findByTag(recreated, CoverFlowTags.OVERLAY))
                assertEquals("Rotation must not change current song", beforeSong, Playback.current)
                assertEquals("Rotation must not trigger select()", beforeRev, Playback.coverFlow.state.value.revision)
            } finally {
                recreatedController.pause().stop().destroy()
            }
        } finally {
            service.destroy()
            advanceMs(32)
        }
    }

    private fun verifyCancelInterruption(overlay: Boolean) {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val x = art.center.x
            val y = art.center.y
            if (overlay) {
                dispatchDrag(a, x - 80f, y, x + 120f, y, steps = 8, durationMs = 400L)
                waitUntil { spy.calls.size == 1 }
                assertEquals(CoverResult.UNCHANGED, spy.calls.single().second)
                spy.calls.clear()
                advanceMs(180)
            }
            val dt = dispatchDrag(a, x + 230f, y, x - 240f, y, steps = 10, durationMs = 240L, release = false)
            assertNotNull("Overlay should be open mid-drag", findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue("Must not commit before release", spy.calls.isEmpty())

            advanceMs(250)
            val cancel = MotionEvent.obtain(dt, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x - 240f, y, 0)
            a.window.decorView.dispatchTouchEvent(cancel)
            cancel.recycle()
            advanceMs(3500)

            assertTrue("ACTION_CANCEL must not submit any selection, got ${spy.calls}", spy.calls.isEmpty())
            assertEquals("Cancelled drag must keep original song index", 0, fake.state.value.currentIndex)
            assertFalse("Cancelled drag must keep paused state", fake.state.value.isPlaying)
            assertNull("Overlay must collapse after ACTION_CANCEL", findByTag(a, CoverFlowTags.OVERLAY))
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun cancelFromArtwork() = verifyCancelInterruption(overlay = false)

    @Test
    fun cancelFromOverlay() = verifyCancelInterruption(overlay = true)

    @Test
    fun tapDuringSettle() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val fake = FakeCoverFlowController(songs = demos, playing = false)
        val spy = RecordingCoverFlowController(fake)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            hostPlayer(a, spy)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val x = art.center.x
            val y = art.center.y

            dispatchDrag(a, x + 230f, y, x - 240f, y, steps = 10, durationMs = 240L, release = true)
            assertNotNull("Overlay should be open during settle", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(0, spy.calls.size)

            advanceMs(55)
            dispatchTap(a, x, y)

            waitUntil { spy.calls.size == 1 }
            assertEquals("Tap during settle must commit at most once", 1, spy.calls.size)
            advanceMs(800)
            assertNotNull("Overlay should stay open during 1.5s hold after settle", findByTag(a, CoverFlowTags.OVERLAY))

            waitUntil(maxMs = 2700L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            assertNull("Overlay must collapse after hold following tap during settle", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals("Must not double-commit on collapse", 1, spy.calls.size)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun longPressAndRedragDuringSettle() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        // Part A: Long press during settle pauses commit until release, then settles & collapses with 1 commit.
        val fakeA = FakeCoverFlowController(songs = demos, playing = false)
        val spyA = RecordingCoverFlowController(fakeA)
        val actA = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actA.get()
            hostPlayer(a, spyA)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val x = art.center.x
            val y = art.center.y

            dispatchDrag(a, x + 230f, y, x - 240f, y, steps = 10, durationMs = 240L, release = true)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(0, spyA.calls.size)

            advanceMs(55)
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
            a.window.decorView.dispatchTouchEvent(down)
            down.recycle()
            advanceMs(900)
            assertNotNull("Overlay must stay open during long press", findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue("Long press during settle must not commit while held", spyA.calls.isEmpty())

            releasePointer(a, downTime, x, y)
            waitUntil { spyA.calls.size == 1 }
            assertEquals(1, spyA.calls.size)
            waitUntil(maxMs = 2600L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            assertNull("Overlay must collapse after long press release", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals(1, spyA.calls.size)
        } finally {
            actA.pause().stop().destroy()
            advanceMs(32)
        }

        // Part B: Press during settle then continue dragging to another card -> single commit for final landing.
        val fakeB = FakeCoverFlowController(songs = demos, playing = false)
        val spyB = RecordingCoverFlowController(fakeB)
        val actB = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actB.get()
            hostPlayer(a, spyB)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            val x = art.center.x
            val y = art.center.y

            dispatchDrag(a, x + 230f, y, x - 240f, y, steps = 10, durationMs = 240L, release = true)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))
            advanceMs(55)
            assertEquals(0, spyB.calls.size)

            val w = a.window.decorView.width.toFloat()
            dispatchDrag(a, w * 0.70f, y, w * 0.20f, y, steps = 10, durationMs = 380L, release = true)
            waitUntil { spyB.calls.size == 1 }
            waitUntil(maxMs = 2600L) { findByTag(a, CoverFlowTags.OVERLAY) == null }
            assertNull("Overlay must collapse after redrag during settle", findByTag(a, CoverFlowTags.OVERLAY))
            assertEquals("Redrag during settle must commit only once for final landing", 1, spyB.calls.size)
        } finally {
            actB.pause().stop().destroy()
            advanceMs(32)
        }
    }

    @Test
    fun backgroundPauseDismissesUncommittedPreviewAndPreservesPlayback() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))

        // Part A: Paused mid-drag -> pause/stop -> resume: zero commits, stays paused at index 0.
        val fakeA = FakeCoverFlowController(songs = demos, playing = false)
        val spyA = RecordingCoverFlowController(fakeA)
        val actA = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actA.get()
            hostPlayer(a, spyA)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            dispatchDrag(a, art.center.x + 230f, art.center.y, art.center.x - 240f, art.center.y, steps = 10, durationMs = 240L, release = false)
            advanceMs(160)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue(spyA.calls.isEmpty())

            actA.pause().stop()
            advanceMs(120)
            assertNull("Overlay must dismiss on background pause/stop", findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue(spyA.calls.isEmpty())
            assertEquals(0, fakeA.state.value.currentIndex)
            assertFalse(fakeA.state.value.isPlaying)

            actA.start().resume()
            advanceMs(2500)
            assertTrue("Resuming must not submit stale uncommitted preview", spyA.calls.isEmpty())
            assertEquals(0, fakeA.state.value.currentIndex)
            assertFalse(fakeA.state.value.isPlaying)
        } finally {
            actA.pause().stop().destroy()
            advanceMs(32)
        }

        // Part B: Playing mid-settle -> pause/stop -> resume: zero commits, keeps playing index 0.
        val fakeB = FakeCoverFlowController(songs = demos, playing = true)
        val spyB = RecordingCoverFlowController(fakeB)
        val actB = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actB.get()
            hostPlayer(a, spyB)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            dispatchDrag(a, art.center.x + 230f, art.center.y, art.center.x - 240f, art.center.y, steps = 10, durationMs = 240L, release = true)
            advanceMs(55)
            assertNotNull(findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue(spyB.calls.isEmpty())

            actB.pause().stop()
            advanceMs(120)
            assertNull("Overlay must dismiss on background pause/stop during settle", findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue(spyB.calls.isEmpty())
            assertEquals(0, fakeB.state.value.currentIndex)
            assertTrue("Existing playback must stay active on backgrounding", fakeB.state.value.isPlaying)

            actB.start().resume()
            advanceMs(2500)
            assertTrue("Resuming must not commit cancelled settle preview", spyB.calls.isEmpty())
            assertEquals(0, fakeB.state.value.currentIndex)
            assertTrue(fakeB.state.value.isPlaying)
        } finally {
            actB.pause().stop().destroy()
            advanceMs(32)
        }

        // Part C: Already committed in HOLDING -> pause/stop: overlay closes, playback stays active.
        val fakeC = FakeCoverFlowController(songs = demos, playing = false)
        val spyC = RecordingCoverFlowController(fakeC)
        val actC = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = actC.get()
            hostPlayer(a, spyC)
            val art = requireNotNull(findByTag(a, CoverFlowTags.ARTWORK_TOUCH)).boundsInRoot
            dispatchDrag(a, art.center.x + art.width * 0.25f, art.center.y, art.center.x - art.width * 0.45f, art.center.y, steps = 10, durationMs = 420L)
            waitUntil { spyC.calls.size == 1 }
            assertTrue("Committed song should be playing", fakeC.state.value.isPlaying)

            actC.pause().stop()
            advanceMs(120)
            assertNull("Overlay should close on backgrounding during hold", findByTag(a, CoverFlowTags.OVERLAY))
            assertTrue("Already committed playback must remain playing in background", fakeC.state.value.isPlaying)
            assertEquals(1, spyC.calls.size)
        } finally {
            actC.pause().stop().destroy()
            advanceMs(32)
        }
    }
}

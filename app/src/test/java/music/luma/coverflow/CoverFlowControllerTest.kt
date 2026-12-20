package music.luma.coverflow

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import music.luma.MusicService
import music.luma.Playback
import music.luma.demos
import music.luma.song
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoverFlowControllerTest {
    private val flow get() = Playback.coverFlow
    private val snapshot get() = flow.state.value

    private fun withPlayer(block: (ExoPlayer) -> Unit) {
        val service = Robolectric.buildService(MusicService::class.java).create()
        try {
            val player = Playback.player as ExoPlayer
            Playback.play(demos, demos.first(), auto = false)
            block(player)
        } finally {
            service.destroy()
        }
    }

    @Test fun onlyTheSettledPageSeeksAndPlaysOnce() = withPlayer { player ->
        val transitions = mutableListOf<Int>()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                transitions.add(player.currentMediaItemIndex)
            }
        })
        val drag = snapshot
        assertTrue(drag.canBrowse)
        assertEquals(0, drag.currentPage)
        for (page in 1..3) assertEquals(demos[page], drag.itemAt(page)?.song)
        assertEquals(demos.first(), Playback.current)
        assertFalse(player.playWhenReady)
        assertTrue(transitions.isEmpty())

        val target = drag.selectionAt(3)!!
        assertEquals(CoverResult.ACCEPTED, flow.select(target))
        assertTrue(player.playWhenReady)
        assertNotEquals(Player.STATE_IDLE, player.playbackState)
        assertEquals(demos[3], Playback.current)
        assertEquals(3, snapshot.currentPage)
        assertEquals(CoverResult.STALE, flow.select(target))
        assertEquals(listOf(3), transitions)
    }

    @Test fun returnToOriginDoesNotRestartOrResume() = withPlayer { player ->
        val drag = snapshot
        player.seekTo(12_345L)
        assertEquals(CoverResult.UNCHANGED, flow.select(drag.selectionAt(0)!!))
        assertEquals(12_345L, player.currentPosition)
        assertFalse(player.playWhenReady)
        assertEquals(drag.revision, snapshot.revision)
        assertEquals(CoverResult.STALE, flow.select(drag.selectionAt(1)!!.copy(songId = "wrong")))
        assertEquals(CoverResult.STALE, flow.select(drag.selectionAt(1)!!.copy(queueIndex = -1)))
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test fun media3ShuffledPositionsMatchNextButtonAndRetainOrder() = withPlayer { player ->
        val order = listOf(0, 3, 1, 2, 4)
        val old = snapshot.selectionAt(1)!!
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), 17L))
        player.shuffleModeEnabled = true
        assertEquals(CoverResult.STALE, flow.select(old))
        assertEquals(order, snapshot.items.map { it.queueIndex })
        val next = snapshot.selectionAt(1)!!
        assertEquals(player.nextMediaItemIndex, next.queueIndex)
        assertEquals(3, next.queueIndex)
        assertEquals(CoverResult.ACCEPTED, flow.select(next))
        assertEquals(3, player.currentMediaItemIndex)
        assertEquals(1, snapshot.currentPage)
        assertEquals(order, snapshot.items.map { it.queueIndex })
        assertEquals(1, player.nextMediaItemIndex)
    }

    @Test fun aNewGestureDuringBufferingWinsOverLateSubmissions() = withPlayer { player ->
        val first = snapshot.selectionAt(3)!!
        assertEquals(CoverResult.ACCEPTED, flow.select(first))
        val second = snapshot.selectionAt(1)!!
        assertEquals(CoverResult.ACCEPTED, flow.select(second))
        assertEquals(CoverResult.STALE, flow.select(first))
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(demos[1], Playback.current)
        assertTrue(player.playWhenReady)
    }

    @Test fun reshufflingWhileBrowsingRejectsThePriorPage() = withPlayer { player ->
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 3, 1, 2, 4), 1L))
        player.shuffleModeEnabled = true
        val oldNext = snapshot.selectionAt(1)!!
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(0, 2, 4, 3, 1), 2L))
        assertEquals(CoverResult.STALE, flow.select(oldNext))
        assertEquals(0, player.currentMediaItemIndex)
        val newNext = snapshot.selectionAt(1)!!
        assertEquals(2, newNext.queueIndex)
        assertEquals(CoverResult.ACCEPTED, flow.select(newNext))
        assertEquals(4, player.nextMediaItemIndex)
    }

    @Test fun repeatedSongIdsUseTheSelectedOccurrence() = withPlayer { player ->
        val a = demos.first()
        val alternate = song("Alternate", a.artist, a.uri, a.art, a.duration, a.platform)
        val queue = listOf(a, demos[1], alternate)
        Playback.play(queue, a, auto = false)
        assertEquals(a.id, alternate.id)
        assertEquals(CoverResult.ACCEPTED, flow.select(snapshot.selectionAt(2)!!))
        assertEquals(2, player.currentMediaItemIndex)
        assertEquals(2, snapshot.currentIndex)
        assertEquals(alternate, Playback.current)
    }

    @Test fun externalSeekModeAndQueueChangesInvalidatePreview() = withPlayer { player ->
        var target = snapshot.selectionAt(2)!!
        player.seekToNextMediaItem()
        player.seekToPreviousMediaItem()
        assertEquals(CoverResult.STALE, flow.select(target))
        target = snapshot.selectionAt(2)!!
        player.repeatMode = Player.REPEAT_MODE_ONE
        assertEquals(CoverResult.STALE, flow.select(target))
        assertEquals(1, snapshot.selectionAt(1)?.queueIndex)
        target = snapshot.selectionAt(2)!!
        Playback.play(demos, demos.first(), auto = false)
        assertEquals(CoverResult.STALE, flow.select(target))
        assertFalse(player.playWhenReady)
        val beforeClear = snapshot.selectionAt(1)!!
        player.clearMediaItems()
        assertFalse(snapshot.canBrowse)
        assertEquals(CoverResult.UNAVAILABLE, flow.select(beforeClear))
    }

    @Test fun boundariesRespectRepeatAllAndTransportFallback() = withPlayer { player ->
        val size = demos.size
        assertNull(snapshot.itemAt(-1))
        assertEquals(0, snapshot.itemAt(size)?.queueIndex)
        assertNull(snapshot.itemAt(size + 1))
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(intArrayOf(3, 1, 2, 4, 0), 42L))
        player.shuffleModeEnabled = true
        assertNull(snapshot.nextAtEnd)
        player.repeatMode = Player.REPEAT_MODE_ALL
        assertEquals(3, snapshot.itemAt(size)?.queueIndex)
        assertEquals(0, snapshot.itemAt(-1)?.queueIndex)
        assertEquals(player.nextMediaItemIndex, snapshot.nextAtEnd)
        Playback.play(listOf(demos.first()), demos.first(), auto = false)
        assertFalse(snapshot.canBrowse)
        assertNull(snapshot.itemAt(1))
        assertNull(snapshot.itemAt(-1))
    }

    @Test fun releaseAndRecreationInvalidateOldSelections() {
        lateinit var old: CoverSelection
        withPlayer { old = snapshot.selectionAt(1)!! }
        assertTrue(snapshot.items.isEmpty())
        assertEquals(CoverResult.UNAVAILABLE, flow.select(old))
        withPlayer { assertEquals(CoverResult.STALE, flow.select(old)) }
    }

    @Test fun fakeSupportsPreviewAndQueueReplacement() {
        val fake = FakeCoverFlowController(order = listOf(0, 3, 1, 2, 4), playing = false)
        val drag = fake.state.value
        assertFalse(drag.isPlaying)
        assertEquals(CoverResult.UNCHANGED, fake.select(drag.selectionAt(0)!!))
        assertFalse(fake.state.value.isPlaying)
        assertEquals(CoverResult.ACCEPTED, fake.select(drag.selectionAt(1)!!))
        assertTrue(fake.state.value.isPlaying)
        assertEquals(3, fake.state.value.currentIndex)
        val target = fake.state.value.selectionAt(2)!!
        fake.replaceQueue(demos)
        assertEquals(CoverResult.STALE, fake.select(target))
        fake.replaceQueue(emptyList())
        assertFalse(fake.state.value.canBrowse)
        assertEquals(CoverResult.UNAVAILABLE, fake.select(target))
    }
}

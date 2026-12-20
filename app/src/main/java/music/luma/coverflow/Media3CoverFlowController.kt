package music.luma.coverflow

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import music.luma.Song

/** Owned by Playback for its whole lifetime, including service restarts. */
internal class Media3CoverFlowController(
    private val queue: () -> List<Song>
) : CoverFlowController, Player.Listener {
    private val mutable = MutableStateFlow(emptyCoverSnapshot(0))
    override val state = mutable.asStateFlow()
    private var player: Player? = null
    private var lastTimeline: Timeline? = null
    private var lastQueue: List<Song>? = null
    private var shuffle = false
    private var repeat = Player.REPEAT_MODE_OFF

    fun attach(source: Player) {
        check(Looper.myLooper() == source.applicationLooper)
        player?.removeListener(this)
        player = source
        source.addListener(this)
        refresh(force = true)
    }

    fun detach(source: Player) {
        if (source !== player) return
        source.removeListener(this)
        player = null
        lastTimeline = null
        lastQueue = null
        mutable.value = emptyCoverSnapshot(state.value.revision + 1)
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        // Replacing the playlist with identical IDs must also invalidate a drag.
        refresh(force = reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refresh()
    override fun onRepeatModeChanged(repeatMode: Int) = refresh()
    override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()

    private fun refresh(force: Boolean = false) {
        val p = player ?: return
        val old = state.value
        val timeline = p.currentTimeline
        val songs = queue()
        val index = p.currentMediaItemIndex
        val modeChanged = shuffle != p.shuffleModeEnabled || repeat != p.repeatMode
        val recheck = force || modeChanged || timeline !== lastTimeline || songs !== lastQueue
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        lastTimeline = timeline
        lastQueue = songs

        val items = if (recheck) orderedItems(timeline, songs, shuffle) else old.items
        if (index !in items.indices) {
            if (force || old.items.isNotEmpty()) mutable.value = emptyCoverSnapshot(old.revision + 1)
            return
        }
        // Buffering and duration updates must not cancel the user's drag.
        if (force || modeChanged || index != old.currentIndex || items != old.items) {
            mutable.value = coverSnapshot(
                old.revision + 1, items, index, repeat == Player.REPEAT_MODE_ALL, p.isPlaying
            )
        } else if (old.isPlaying != p.isPlaying) {
            mutable.value = old.copy(isPlaying = p.isPlaying)
        }
    }

    override fun select(target: CoverSelection): CoverResult {
        val p = player ?: return CoverResult.UNAVAILABLE
        check(Looper.myLooper() == p.applicationLooper)
        refresh()
        val result = state.value.validate(target)
        if (result != CoverResult.ACCEPTED) return result
        if (p.getMediaItemAt(target.queueIndex).mediaId != target.songId) return CoverResult.STALE

        p.seekToDefaultPosition(target.queueIndex)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.play()
        refresh()
        return CoverResult.ACCEPTED
    }
}

/** Resolve a single pass through the existing Media3 order without changing playback mode. */
private fun orderedItems(timeline: Timeline, songs: List<Song>, shuffle: Boolean): List<CoverItem> {
    if (songs.isEmpty() || timeline.windowCount != songs.size) return emptyList()
    val window = Timeline.Window()
    val result = ArrayList<CoverItem>(songs.size)
    var i = timeline.getFirstWindowIndex(shuffle)
    repeat(songs.size) {
        if (i !in songs.indices) return emptyList()
        val song = songs[i]
        if (timeline.getWindow(i, window).mediaItem.mediaId != song.id) return emptyList()
        result.add(CoverItem(i, song))
        i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle)
    }
    return result
}

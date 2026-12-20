package music.luma.coverflow

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import music.luma.Song
import music.luma.demos

/** Preview and gesture-test data. This controller never touches Playback or emits audio. */
class FakeCoverFlowController(
    songs: List<Song> = demos,
    order: List<Int> = songs.indices.toList(),
    currentIndex: Int = order.firstOrNull() ?: 0,
    playing: Boolean = true,
    private val repeatAll: Boolean = false
) : CoverFlowController {
    private val mutable = MutableStateFlow(emptyCoverSnapshot(0))
    override val state = mutable.asStateFlow()

    init {
        replaceQueue(songs, order, currentIndex, playing)
    }

    fun replaceQueue(
        songs: List<Song>,
        order: List<Int> = songs.indices.toList(),
        currentIndex: Int = order.firstOrNull() ?: 0,
        playing: Boolean = true
    ) {
        require(order.sorted() == songs.indices.toList())
        require(songs.isEmpty() || currentIndex in songs.indices)
        val version = state.value.revision + 1
        mutable.value = if (songs.isEmpty()) emptyCoverSnapshot(version) else coverSnapshot(
            version, order.map { CoverItem(it, songs[it]) }, currentIndex, repeatAll, playing
        )
    }

    override fun select(target: CoverSelection): CoverResult {
        val snapshot = state.value
        val result = snapshot.validate(target)
        if (result == CoverResult.ACCEPTED) {
            mutable.value = snapshot.copy(
                revision = snapshot.revision + 1, currentIndex = target.queueIndex, isPlaying = true
            )
        }
        return result
    }
}

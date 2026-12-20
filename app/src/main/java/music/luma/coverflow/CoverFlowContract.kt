package music.luma.coverflow

import androidx.annotation.MainThread
import kotlinx.coroutines.flow.StateFlow
import music.luma.Song

/** All indices are original Media3 queue positions. Only page numbers follow display order. */
data class CoverItem(val queueIndex: Int, val song: Song)

data class CoverSnapshot(
    val revision: Long,
    val items: List<CoverItem>,
    val currentIndex: Int?,
    val nextAtEnd: Int?,
    val previousAtStart: Int?,
    val isPlaying: Boolean = false
) {
    val currentPage: Int = items.indexOfFirst { it.queueIndex == currentIndex }
    val canBrowse: Boolean get() = currentPage >= 0 && items.size > 1

    /** Optional single extra page at either boundary. Null means snap back. */
    fun itemAt(page: Int): CoverItem? = when (page) {
        -1 -> previousAtStart?.let { index -> items.firstOrNull { it.queueIndex == index } }
        items.size -> nextAtEnd?.let { index -> items.firstOrNull { it.queueIndex == index } }
        else -> items.getOrNull(page)
    }

    /** Use the snapshot captured at drag start, never a newer revision. */
    fun selectionAt(page: Int): CoverSelection? = itemAt(page)?.let {
        CoverSelection(revision, it.queueIndex, it.song.id)
    }

    internal fun validate(target: CoverSelection): CoverResult {
        if (currentPage < 0) return CoverResult.UNAVAILABLE
        if (target.revision != revision ||
            items.none { it.queueIndex == target.queueIndex && it.song.id == target.songId }
        ) return CoverResult.STALE
        return if (target.queueIndex == currentIndex) CoverResult.UNCHANGED else CoverResult.ACCEPTED
    }
}

data class CoverSelection(val revision: Long, val queueIndex: Int, val songId: String)

enum class CoverResult { ACCEPTED, UNCHANGED, STALE, UNAVAILABLE }

interface CoverFlowController {
    val state: StateFlow<CoverSnapshot>

    /** Call once after a user drag settles. ACCEPTED means requested, not necessarily audible. */
    @MainThread
    fun select(target: CoverSelection): CoverResult
}

internal fun emptyCoverSnapshot(revision: Long) = CoverSnapshot(revision, emptyList(), null, null, null)

internal fun coverSnapshot(
    revision: Long,
    items: List<CoverItem>,
    current: Int,
    repeatAll: Boolean,
    isPlaying: Boolean
): CoverSnapshot {
    // Transport falls back to original queue index 0, even in shuffle mode.
    val first = items.first().queueIndex
    val last = items.last().queueIndex
    val next = if (repeatAll) first else 0
    return CoverSnapshot(
        revision, items, current,
        nextAtEnd = next.takeUnless { it == last },
        previousAtStart = last.takeIf { repeatAll && it != first },
        isPlaying = isPlaying
    )
}

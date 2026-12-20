package music.luma

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.Player
import org.json.JSONArray
import java.io.File
import java.util.UUID

internal data class ResumePoint(val songs: List<Song>, val index: Int, val position: Long)

/** Keep the large queue out of the file rewritten by periodic progress updates.
 * Each replacement queue includes its own initial cursor. A newer/older cursor
 * from an interrupted write can never be applied to another generation. */
internal class PlaybackStore(context: Context) {
    private val queue = context.getSharedPreferences("playback_queue", Context.MODE_PRIVATE)
    private val cursor = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val legacy = File(context.filesDir, "queue.json")
    private var generation: String? = null
    private var previous: List<Song>? = null
    private var unreadable = false

    fun restore(): ResumePoint {
        return try {
            val stored = queue.getString("songs", null)
            if (stored == null && !legacy.exists()) return ResumePoint(demos, 0, 0)
            val array = JSONArray(stored ?: legacy.readText())
            val songs = List(array.length()) { Song(array.getString(it)) }
            require(songs.isNotEmpty())
            val token = queue.getString("generation", null)
            val state = if (token == cursor.getString("generation", null)) cursor else queue
            val id = state.getString("id", null)
            val index = state.getInt("index", -1).takeIf { songs.getOrNull(it)?.id == id }
                ?: songs.indexOfFirst { it.id == id }
            if (stored != null && token != null) {
                generation = token
                previous = songs
            }
            ResumePoint(songs, index.coerceAtLeast(0),
                if (index < 0) 0 else state.getLong("ms", 0).coerceAtLeast(0))
        } catch (error: Exception) {
            // A fallback playlist must not replace the user's only copy.
            unreadable = true
            throw error
        }
    }

    fun save(songs: List<Song>, index: Int, position: Long, playlistChanged: Boolean = false) {
        val song = songs.getOrNull(index) ?: return
        // Seeking or stopping the fallback queue must leave the original record intact.
        if (unreadable && !playlistChanged) return
        fun SharedPreferences.Editor.point(token: String) =
            putString("generation", token).putInt("index", index)
                .putString("id", song.id).putLong("ms", position.coerceAtLeast(0))
        if (unreadable || songs !== previous) {
            val token = UUID.randomUUID().toString()
            val edit = queue.edit().point(token)
            if (unreadable) {
                // Preserve one damaged payload alongside its replacement. Legacy queue.json stays untouched.
                queue.all["songs"]?.let { edit.putString("unreadableSongs", it.toString()) }
            }
            edit.putString("songs", JSONArray(songs.map { it.json }).toString()).apply()
            unreadable = false
            previous = songs
            generation = token
        }
        cursor.edit().point(checkNotNull(generation)).apply()
    }

    fun restoreControls(player: Player) {
        player.repeatMode = cursor.getInt("repeat", Player.REPEAT_MODE_OFF)
            .takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL } ?: Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = cursor.getBoolean("shuffle", false)
        player.volume = cursor.getFloat("volume", 1f).coerceIn(0f, 1f)
    }

    fun saveControls(player: Player) {
        cursor.edit().putInt("repeat", player.repeatMode).putBoolean("shuffle", player.shuffleModeEnabled)
            .putFloat("volume", player.volume).apply()
    }
}

/** The same track can have different quality options on different sources. */
class TrackQuality(private val source: () -> String) {
    private var prefs: SharedPreferences? = null
    internal fun attach(context: Context) {
        prefs = context.getSharedPreferences("track_quality", Context.MODE_PRIVATE)
    }
    private fun key(id: String) = JSONArray(listOf(source(), id)).toString()
    operator fun get(id: String): String? = prefs?.getString(key(id), null)
    operator fun set(id: String, quality: String) {
        prefs?.edit()?.putString(key(id), quality)?.apply()
    }
}

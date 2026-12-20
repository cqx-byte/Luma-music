package music.luma

import androidx.media3.common.Player
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpgradeTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun legacyQueueMigratesWithoutDiscardingItsOriginalFile() {
        val old = File(app.filesDir, "queue.json")
        val json = JSONArray(demos.map { it.json }).toString()
        old.writeText(json)
        app.getSharedPreferences("playback", 0).edit()
            .putString("id", demos[2].id).putLong("ms", 9000).apply()
        val store = PlaybackStore(app)
        assertEquals(ResumePoint(demos, 2, 9000), store.restore())
        store.save(demos, 3, 11000)
        assertEquals(ResumePoint(demos, 3, 11000), PlaybackStore(app).restore())
        assertEquals(json, old.readText())
    }

    @Test fun interruptedQueueChangeDoesNotMixPositions() {
        val store = PlaybackStore(app)
        store.save(demos, 2, 1000)
        val cursor = app.getSharedPreferences("playback", 0)
        val oldGeneration = cursor.getString("generation", null)
        store.save(demos.reversed(), 1, 7000)
        cursor.edit().putString("generation", oldGeneration)
            .putString("id", demos[2].id).putLong("ms", 1000).apply()
        assertEquals(ResumePoint(demos.reversed(), 1, 7000), PlaybackStore(app).restore())
    }

    @Test fun unreadableQueueSurvivesFallbackAndShutdown() {
        val prefs = app.getSharedPreferences("playback_queue", 0)
        prefs.edit().putString("songs", "broken").apply()
        val service = Robolectric.buildService(MusicService::class.java).create()
        try {
            Playback.player!!.seekTo(1, 5_000L)
        } finally { service.destroy() }
        assertEquals("broken", prefs.getString("songs", null))
    }

    @Test fun replacingAnUnreadableQueueResumesSavingWithoutLosingTheOriginal() {
        val prefs = app.getSharedPreferences("playback_queue", 0)
        prefs.edit().putString("songs", "broken").apply()
        val tracks = listOf(demos[3], demos[1], demos[3])
        val first = Robolectric.buildService(MusicService::class.java).create()
        try {
            Playback.play(tracks, tracks[2], 10_000L, auto = false, index = 2)
            assertEquals(ResumePoint(tracks, 2, 10_000L), PlaybackStore(app).restore())
            Playback.player!!.seekTo(12_000L)
        } finally { first.destroy() }

        val next = Robolectric.buildService(MusicService::class.java).create()
        try {
            assertEquals(tracks, Playback.queue)
            assertEquals(2, Playback.player!!.currentMediaItemIndex)
            assertEquals(12_000L, Playback.player!!.currentPosition)
            assertEquals("broken", prefs.getString("unreadableSongs", null))
        } finally { next.destroy() }
    }

    @Test fun explicitDemoPlaylistReplacesFallbackButKeepsBrokenLegacyFile() {
        val legacy = File(app.filesDir, "queue.json").apply { writeText("broken") }
        val service = Robolectric.buildService(MusicService::class.java).create()
        try {
            Playback.play(demos, demos[1], 7_000L, auto = false)
        } finally { service.destroy() }
        assertEquals(ResumePoint(demos, 1, 7_000L), PlaybackStore(app).restore())
        assertEquals("broken", legacy.readText())
    }

    @Test fun pausedSeekDuplicateTracksAndControlsSurviveServiceRestart() {
        val first = Robolectric.buildService(MusicService::class.java).create()
        val tracks = listOf(demos[0], demos[1], demos[0])
        try {
            Playback.play(tracks, demos[0], auto = false)
            val p = Playback.player!!
            p.seekTo(2, 0)
            assertEquals(2, PlaybackStore(app).restore().index)
            p.seekTo(12345)
            p.shuffleModeEnabled = true
            p.repeatMode = Player.REPEAT_MODE_ALL
            p.volume = 0.36f
            assertEquals(ResumePoint(tracks, 2, 12345), PlaybackStore(app).restore())
        } finally { first.destroy() }
        val next = Robolectric.buildService(MusicService::class.java).create()
        try {
            val p = Playback.player!!
            assertEquals(tracks, Playback.queue)
            assertEquals(2, p.currentMediaItemIndex)
            assertEquals(12345L, p.currentPosition)
            assertFalse(p.playWhenReady)
            assertTrue(p.shuffleModeEnabled)
            assertEquals(Player.REPEAT_MODE_ALL, p.repeatMode)
            assertEquals(0.36f, p.volume, 0.001f)
        } finally { next.destroy() }
    }

    @Test fun sourceSpecificPreferencesAndSearchSurviveRecreation() = runBlocking {
        var source = "first"
        fun quality() = TrackQuality { source }.apply { attach(app) }
        quality()["wy:123"] = "320k"
        source = "second"
        assertNull(quality()["wy:123"])
        quality()["wy:123"] = "auto"
        source = "first"
        assertEquals("320k", quality()["wy:123"])
        Ui(app, this).platform = "tx"
        assertEquals("tx", Ui(app, this).platform)
    }

    @Test fun v1LibraryReopensWithExistingContent() = runBlocking {
        val entries = listOf(LIKED, HISTORY, "歌单/回归", "搜索", "源", LOCAL, "歌词").mapIndexed { i, shelf ->
            Entry(shelf, "id-$i", demos[0].json, i.toLong())
        }
        val path = "upgrade-test.db"
        val old = app.openOrCreateDatabase(path, 0, null)
        old.use {
            it.execSQL("CREATE TABLE Entry (shelf TEXT NOT NULL, id TEXT NOT NULL, json TEXT NOT NULL, added INTEGER NOT NULL, PRIMARY KEY(shelf, id))")
            entries.forEach { e -> it.execSQL("INSERT INTO Entry VALUES (?, ?, ?, ?)", arrayOf<Any>(e.shelf, e.id, e.json, e.added)) }
            it.version = 1
        }
        val db = Room.databaseBuilder(app, MusicDatabase::class.java, path).build()
        try { assertEquals(entries.reversed(), db.library().entries().first()) }
        finally { db.close() }
    }
}

package music.luma

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Exists only in the isolated test APK. A writes fixtures and B only verifies. */
class UpgradeProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) = start()

    override fun onStart() {
        val result = runCatching { runBlocking { checkStorage() } }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("upgrade", result.exceptionOrNull()?.toString() ?: "PASS-${BuildConfig.VERSION_CODE}")
        })
    }

    private suspend fun checkStorage() {
        val app = targetContext
        check(app.packageName == "music.luma.upgradecheck")
        val library = app.database.library()
        val entries = listOf(LIKED, HISTORY, "歌单/升级", "搜索", "源", LOCAL, "歌词").mapIndexed { i, name ->
            Entry(name, "probe-$i", demos[1].json, 1000L + i)
        }
        val source = app.scriptFile("upgrade-fixture")
        val offset = stringPreferencesKey("offset")
        val quality = TrackQuality { "probe" }.apply { attach(app) }
        val songs = listOf(demos[2], demos[1], demos[2])
        if (BuildConfig.VERSION_CODE == 1) {
            entries.forEach { library.save(it) }
            app.prefs.edit { it[offset] = "200" }
            source.writeText("// Luma upgrade fixture")
            quality["wy:123"] = "320k"
            PlaybackStore(app).save(songs, 2, 12345L)
            // Flush asynchronous preferences before terminating the test process.
            for (name in listOf("track_quality", "playback_queue", "playback")) {
                check(app.getSharedPreferences(name, 0).edit().putBoolean("probe", true).commit())
            }
        }
        check(library.entries().first().containsAll(entries)) { "library" }
        check(app.prefs.data.first()[offset] == "200") { "preferences" }
        check(source.readText() == "// Luma upgrade fixture") { "source file" }
        check(quality["wy:123"] == "320k") { "quality" }
        check(PlaybackStore(app).restore() == ResumePoint(songs, 2, 12345L)) { "queue and position" }
    }
}

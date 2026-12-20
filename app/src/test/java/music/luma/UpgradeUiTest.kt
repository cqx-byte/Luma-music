package music.luma

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.descendants
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.common.Player
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import music.luma.theme.ThemePresets
import music.luma.themeui.LocalLumaTheme
import music.luma.themeui.rememberAnimatedThemeTokens
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.junit.Before

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h890dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpgradeUiTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun pauseChoreographer() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After
    fun resetPlayback() {
        Playback.queue = demos
        Playback.current = demos.first()
        Playback.active = ""
        Playback.capabilities = "{}"
        Playback.preference = "auto"
        Playback.failure = ""
        Playback.format = ""
        Playback.sleepUntil = 0L
        Playback.artwork.clear()
        ShadowChoreographer.setPaused(false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idle(ms: Long = 300L) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        var remaining = ms
        while (remaining > 0) {
            val step = minOf(16L, remaining)
            looper.idleFor(Duration.ofMillis(step))
            remaining -= step
        }
        looper.idleFor(Duration.ofMillis(1))
    }

    private fun allNodes(activity: ComponentActivity): List<SemanticsNode> {
        val root = (activity.window.decorView as ViewGroup).descendants
            .filterIsInstance<ViewRootForTest>().firstOrNull()
            ?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return walk(root)
    }

    private fun allText(activity: ComponentActivity): List<String> =
        allNodes(activity).flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }

    private fun findByText(activity: ComponentActivity, text: String): SemanticsNode? =
        allNodes(activity).firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        }

    private fun findByDesc(activity: ComponentActivity, desc: String): SemanticsNode? =
        allNodes(activity).firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(desc) == true
        }

    private fun clickNodeOrParent(node: SemanticsNode): Boolean {
        var cur: SemanticsNode? = node
        while (cur != null) {
            val onClick = cur.config.getOrNull(SemanticsActions.OnClick)
            if (onClick != null) return onClick.action?.invoke() == true
            cur = cur.parent
        }
        return false
    }

    private fun startMusicService() = Robolectric.buildService(MusicService::class.java).create().also { svc ->
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            svc.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )
    }

    private fun mountSheet(activity: ComponentActivity, name: String): Ui {
        lateinit var ui: Ui
        activity.setContent {
            val scope = rememberCoroutineScope()
            val u = remember { Ui(activity, scope).apply { sheet = name } }
            ui = u
            val bg = rememberLayerBackdrop()
            val tokens = rememberAnimatedThemeTokens(ThemePresets.defaults.active, null)
            MaterialTheme {
                Surface {
                    CompositionLocalProvider(LocalUi provides u, LocalLumaTheme provides tokens) {
                        Box(Modifier.fillMaxSize()) {
                            if (u.sheet.isNotBlank()) Sheets(bg)
                        }
                    }
                }
            }
        }
        idle(200)
        return ui
    }

    @Test
    fun lateNicknamePreferencesOnlyFillAnUntouchedField() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val u = mountSheet(activity.get(), "昵称")
            val name = stringPreferencesKey("name")
            fun field() = allNodes(activity.get()).single { it.config.getOrNull(SemanticsActions.SetText) != null }
            fun text() = field().config[SemanticsProperties.EditableText].text
            fun edit(value: String) {
                val setText = checkNotNull(field().config[SemanticsActions.SetText].action)
                assertTrue(setText(AnnotatedString(value)))
                idle()
                assertEquals(value, text())
            }

            edit("输入中的昵称")
            u.prefs = preferencesOf(name to "原昵称")
            idle()
            assertEquals("输入中的昵称", text())
            edit("")
            u.prefs = preferencesOf(name to "已保存昵称")
            idle()
            assertEquals("", text())

            u.sheet = ""
            idle()
            u.sheet = "昵称"
            idle()
            assertEquals("已保存昵称", text())
            u.prefs = preferencesOf(name to "更新后的昵称")
            idle()
            assertEquals("更新后的昵称", text())
        } finally { activity.pause().stop().destroy() }
    }

    @Test
    fun transportAndProgressRestoreWithoutOverwriting() {
        val tracks = listOf(demos[2], demos[1], demos[2])
        PlaybackStore(app).save(tracks, 2, 12_345L)
        app.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putBoolean("shuffle", false)
            .putInt("repeat", Player.REPEAT_MODE_ALL)
            .putFloat("volume", 0.36f)
            .commit()

        val service = startMusicService()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var uiRef: Ui? = null
        try {
            val p = checkNotNull(Playback.player)
            assertEquals(2, p.currentMediaItemIndex)
            assertEquals(12_345L, p.currentPosition)
            assertFalse(p.shuffleModeEnabled)
            assertEquals(Player.REPEAT_MODE_ALL, p.repeatMode)
            assertEquals(0.36f, p.volume, 0.001f)

            activity.get().setContent {
                val scope = rememberCoroutineScope()
                val u = remember { Ui(activity.get(), scope).apply { full = true } }
                uiRef = u
                val tokens = rememberAnimatedThemeTokens(ThemePresets.defaults.active, null)
                MaterialTheme {
                    Surface {
                        CompositionLocalProvider(
                            LocalUi provides u,
                            LocalLumaTheme provides tokens
                        ) {
                            NowPlaying()
                        }
                    }
                }
            }
            idle(400)

            // Verify restored position is rendered and nothing in PlaybackStore was overwritten on init.
            assertTrue("Expected 0:12 in ${allText(activity.get())}", allText(activity.get()).contains("0:12"))
            val afterInit = PlaybackStore(app).restore()
            assertEquals(ResumePoint(tracks, 2, 12_345L), afterInit)
            val cursor = app.getSharedPreferences("playback", Context.MODE_PRIVATE)
            assertEquals(false, cursor.getBoolean("shuffle", true))
            assertEquals(Player.REPEAT_MODE_ALL, cursor.getInt("repeat", -1))
            assertEquals(0.36f, cursor.getFloat("volume", -1f), 0.001f)

            // External player updates must sync into Transport without overwriting.
            p.shuffleModeEnabled = true
            p.repeatMode = Player.REPEAT_MODE_OFF
            idle(200)
            assertEquals(true, cursor.getBoolean("shuffle", false))
            assertEquals(Player.REPEAT_MODE_OFF, cursor.getInt("repeat", -1))

            // User tap cycles shuffle -> repeat one and persists it.
            val modeIcon = checkNotNull(findByDesc(activity.get(), "播放顺序"))
            assertTrue(clickNodeOrParent(modeIcon))
            idle(200)
            assertFalse(p.shuffleModeEnabled)
            assertEquals(Player.REPEAT_MODE_ONE, p.repeatMode)
            assertEquals(Player.REPEAT_MODE_ONE, cursor.getInt("repeat", -1))

            fun dragToHalf() {
                val slider = allNodes(activity.get()).single {
                    it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null
                }
                val setProgress = checkNotNull(slider.config[SemanticsActions.SetProgress].action)
                assertTrue("Slider did not handle the seek", setProgress(0.5f))
                idle(150)
            }
            dragToHalf()
            assertEquals(21_000L, p.currentPosition)
            assertEquals(ResumePoint(tracks, 2, 21_000L), PlaybackStore(app).restore())

            // Unknown-duration track must display restored position (1:20) and not seek to 0 on slider interaction.
            val unknownDur = song("UnknownDur", "Artist", "android.resource://${app.packageName}/raw/demo0", "", 0L, "demo")
            Playback.play(listOf(unknownDur), unknownDur, 80_000L, auto = false, index = 0)
            val u = checkNotNull(uiRef)
            u.position = 80_000L
            u.duration = 0L
            idle(300)
            assertTrue("Expected 1:20 in ${allText(activity.get())}", allText(activity.get()).contains("1:20"))
            dragToHalf()
            assertEquals(80_000L, p.currentPosition)
            assertEquals(80_000L, PlaybackStore(app).restore().position)
        } finally {
            activity.pause().stop().destroy()
            service.destroy()
        }
    }

    @Test
    fun sheetsRestoreVolumeQualityAndDuplicateQueue() {
        val remoteA = Song(
            JSONObject()
                .put("source", "wy")
                .put("songmid", "998877")
                .put("name", "Remote Track")
                .put("singer", "Singer")
                .put("duration", 180_000L)
                .put("_types", JSONObject().put("128k", JSONObject()).put("320k", JSONObject()).put("flac", JSONObject()))
                .toString()
        )
        val tracks = listOf(remoteA, demos[1], remoteA)
        PlaybackStore(app).save(tracks, 2, 15_000L)
        app.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
            .putFloat("volume", 0.36f)
            .commit()

        val capsJson = """{"wy":{"actions":["musicUrl"],"qualitys":["128k","320k","flac"]}}"""
        runBlocking {
            app.prefs.edit {
                it[stringPreferencesKey("active")] = "src-a"
                it[stringPreferencesKey("caps")] = capsJson
                it[stringPreferencesKey("quality")] = "auto"
            }
        }
        Playback.active = "src-a"
        Playback.capabilities = capsJson
        Playback.overrides.attach(app)
        Playback.overrides[remoteA.id] = "320k"

        // Mount volume sheet BEFORE MusicService attaches Playback.player.
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var service: org.robolectric.android.controller.ServiceController<MusicService>? = null
        try {
            val u = mountSheet(activity.get(), "音量")

            // Now attach restored player and verify volume slider reads 0.36f without overwriting.
            service = startMusicService()
            val p = checkNotNull(Playback.player)
            idle(300)
            assertEquals(0.36f, p.volume, 0.001f)
            val sliderNode = allNodes(activity.get()).firstOrNull {
                it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null
            }
            checkNotNull(sliderNode)
            assertEquals(0.36f, sliderNode.config[SemanticsProperties.ProgressBarRangeInfo].current, 0.01f)

            // External volume change syncs into slider.
            p.volume = 0.62f
            idle(200)
            val sliderUpdated = allNodes(activity.get()).first {
                it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null
            }
            assertEquals(0.62f, sliderUpdated.config[SemanticsProperties.ProgressBarRangeInfo].current, 0.01f)

            // User drag updates player volume.
            assertTrue(sliderUpdated.config[SemanticsActions.SetProgress].action?.invoke(0.45f) == true)
            idle(200)
            assertEquals(0.45f, p.volume, 0.01f)

            // Quality sheet respects per-source override and keeps duplicate-track index & position.
            assertEquals("320k", Playback.overrides[remoteA.id])
            Playback.active = "src-b"
            assertNull(Playback.overrides[remoteA.id])
            Playback.active = "src-a"
            assertEquals("320k", Playback.overrides[remoteA.id])

            u.selected = remoteA
            u.sheet = "音质"
            idle(300)
            val lossless = checkNotNull(findByText(activity.get(), "无损"))
            assertTrue(clickNodeOrParent(lossless))
            idle(300)
            assertEquals("flac", Playback.overrides[remoteA.id])
            assertEquals(2, p.currentMediaItemIndex)
            assertEquals(15_000L, p.currentPosition)

            // Queue sheet tracks exact current index (2) even with duplicate tracks.
            u.sheet = "播放队列"
            idle(300)
            assertEquals(2, Playback.coverFlow.state.value.currentIndex)
            val queueText = allText(activity.get())
            assertEquals(2, queueText.count { it == remoteA.title })
            fun selectedRows() = allNodes(activity.get()).mapNotNull {
                it.config.getOrNull(SemanticsProperties.Selected)
            }
            assertEquals(listOf(false, false, true), selectedRows())
            p.seekTo(0, 15_000L)
            idle(300)
            assertEquals(listOf(true, false, false), selectedRows())
        } finally {
            activity.pause().stop().destroy()
            service?.destroy()
        }
    }

    @Test
    fun searchSettingsAndLibraryRestoreWithoutOverwriting() {
        app.getSharedPreferences("search", Context.MODE_PRIVATE).edit()
            .putString("platform", "tx")
            .commit()
        runBlocking {
            app.prefs.edit {
                it[stringPreferencesKey("font")] = "36"
                it[stringPreferencesKey("offset")] = "300"
                it[stringPreferencesKey("translate")] = "off"
                it[stringPreferencesKey("name")] = "TestUser"
                it[stringPreferencesKey("quality")] = "320k"
            }
            val lib = app.database.library()
            lib.save(Entry(LIKED, demos[0].id, demos[0].json, 100L))
            lib.save(Entry(HISTORY, demos[1].id, demos[1].json, 200L))
            lib.save(Entry("歌单/测试", "", "", 300L))
            lib.save(Entry("歌单/测试", demos[2].id, demos[2].json, 301L))
            lib.save(Entry("搜索", "晴天", "晴天", 400L))
            lib.save(Entry("源", "src-1", """{"name":"测试源","author":"Luma"}""", 500L))
        }

        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        var uiRef: Ui? = null
        try {
            activity.get().setContent {
                val scope = rememberCoroutineScope()
                val u = remember { Ui(activity.get(), scope) }
                uiRef = u
                LaunchedEffect(Unit) { u.library.entries().collect { u.rows = it } }
                LaunchedEffect(Unit) { activity.get().prefs.data.collect { u.prefs = it } }
                val tokens = rememberAnimatedThemeTokens(ThemePresets.defaults.active, null)
                MaterialTheme {
                    Surface {
                        CompositionLocalProvider(
                            LocalUi provides u,
                            LocalLumaTheme provides tokens
                        ) {
                            when (u.tab) {
                                0 -> SettingsPage()
                                1 -> SearchPage()
                                else -> Mine()
                            }
                        }
                    }
                }
            }
            idle(500)

            val u = checkNotNull(uiRef)
            assertEquals("tx", u.platform)

            // Verify SettingsPage renders restored DataStore values cleanly.
            val settingsText = allText(activity.get())
            assertTrue("Expected TestUser in $settingsText", settingsText.contains("TestUser"))
            assertTrue("Expected 36 sp in $settingsText", settingsText.any { it.contains("36 sp") })
            assertTrue("Expected 300 ms in $settingsText", settingsText.any { it.contains("300 ms") })
            assertTrue("Expected 高品质 in $settingsText", settingsText.contains("高品质"))

            // Verify SearchPage renders search history without resetting platform.
            u.tab = 1
            idle(300)
            assertEquals("tx", app.getSharedPreferences("search", Context.MODE_PRIVATE).getString("platform", null))
            assertTrue("Expected 晴天 in ${allText(activity.get())}", allText(activity.get()).contains("晴天"))

            // Verify Mine renders nickname, liked count, playlist name & count.
            u.tab = 2
            idle(300)
            val mineText = allText(activity.get())
            assertTrue("Expected TestUser in $mineText", mineText.contains("TestUser"))
            assertTrue("Expected 1 首歌曲 in $mineText", mineText.contains("1 首歌曲"))
            assertTrue("Expected 测试 in $mineText", mineText.contains("测试"))

            // Confirm no saved preference was overwritten on init.
            val prefs = runBlocking { app.prefs.data.first() }
            assertEquals("36", prefs[stringPreferencesKey("font")])
            assertEquals("300", prefs[stringPreferencesKey("offset")])
            assertEquals("off", prefs[stringPreferencesKey("translate")])
            assertEquals("TestUser", prefs[stringPreferencesKey("name")])
            assertEquals("320k", prefs[stringPreferencesKey("quality")])
        } finally {
            activity.pause().stop().destroy()
        }
    }
}

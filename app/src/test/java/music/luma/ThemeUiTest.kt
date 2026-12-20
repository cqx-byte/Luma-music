package music.luma

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.core.view.descendants
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import music.luma.theme.ColorMode
import music.luma.theme.FakeThemeRepository
import music.luma.theme.Module
import music.luma.theme.ModuleSize
import music.luma.theme.ThemeError
import music.luma.theme.ThemeLoad
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile
import music.luma.theme.ThemeRepository
import music.luma.theme.ThemeResult
import music.luma.theme.ThemeSamples
import music.luma.theme.ThemeState
import music.luma.themeui.ThemeController
import music.luma.themeui.ThemeTags
import music.luma.themeui.PlayerLayoutEditor
import music.luma.themeui.ResolveGlobalPaletteEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private class ErrorThemeRepository(private val error: ThemeError) : ThemeRepository {
    private val flow = MutableStateFlow<ThemeLoad>(ThemeLoad.Loaded(ThemeResult.Error(error)))
    override fun observe(): Flow<ThemeLoad> = flow
    override suspend fun select(id: String) = ThemeResult.Error(error)
    override suspend fun saveHome(layout: List<Module>, revision: Long) = ThemeResult.Error(error)
    override suspend fun saveTheme(profile: ThemeProfile, revision: Long) = ThemeResult.Error(error)
    override suspend fun saveAs(profile: ThemeProfile, name: String, revision: Long) = ThemeResult.Error(error)
    override suspend fun resetTheme(id: String, revision: Long) = ThemeResult.Error(error)
    override suspend fun deleteCustom(id: String, revision: Long) = ThemeResult.Error(error)
}

private fun captureNamed(activity: ComponentActivity, fileName: String, frames: Int = 20): Bitmap {
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    val view = activity.window.decorView
    repeat(frames) {
        looper.idleFor(Duration.ofMillis(50))
        Thread.sleep(20)
    }
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    var result = -1
    PixelCopy.request(activity.window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
    looper.idleFor(Duration.ofMillis(100))
    check(result == PixelCopy.SUCCESS)
    File("build/$fileName.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bitmap
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeEditorTest {
    @Test
    @Config(qualifiers = "w800dp-h360dp-land-160dpi")
    fun landscapeEditorKeepsModulesAndSaveVisible() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val a = activity.get()
            a.setContent {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val controller = androidx.compose.runtime.remember {
                    ThemeController(a, scope, FakeThemeRepository()).apply {
                        accept(ThemeLoad.Loaded(ThemeResult.Ready(ThemePresets.defaults)))
                        startPlayerEdit()
                    }
                }
                androidx.compose.material3.MaterialTheme {
                    androidx.compose.material3.Surface {
                        PlayerLayoutEditor(controller, demos.first(), false) {}
                    }
                }
            }
            captureNamed(a, "ui_landscape_player_editor")
            val root = (a.window.decorView as ViewGroup).descendants
                .filterIsInstance<ViewRootForTest>().first().semanticsOwner.unmergedRootSemanticsNode
            fun nodes(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::nodes)
            val all = nodes(root)
            fun bounds(tag: String) = all.single {
                it.config.getOrNull(SemanticsProperties.TestTag) == tag
            }.boundsInRoot
            val artwork = bounds(ThemeTags.playerModule("artwork"))
            val save = bounds(ThemeTags.SAVE_PLAYER_BTN)
            assertTrue(artwork.width > 0 && artwork.height >= 48)
            assertTrue(save.height > 0 && save.top >= artwork.bottom)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    fun failedCopyCannotOfferAnInPlaceRetry() = runBlocking {
        val repo = FakeThemeRepository()
        val controller = ThemeController(RuntimeEnvironment.getApplication(), this, repo)
        controller.accept(ThemeLoad.Loaded(ThemeResult.Ready(ThemePresets.defaults)))
        val original = controller.activeProfile
        val draft = original.copy(colorMode = ColorMode.GLOBAL)
        controller.startPlayerEdit()
        controller.updatePlayerDraft(draft)
        controller.openSaveAs()
        repo.failNextWrite = true
        controller.confirmSaveAs("试用副本")
        kotlinx.coroutines.yield()
        assertTrue(controller.saveAsOpen && controller.saveAsError.isNotEmpty())
        controller.closeSaveAs()
        assertEquals(null, controller.actionError)
        assertEquals(draft, controller.playerDraft)
        assertEquals(original, controller.activeProfile)

        controller.openSaveAs()
        repo.failNextWrite = true
        controller.confirmSaveAs("试用副本")
        kotlinx.coroutines.yield()
        controller.confirmSaveAs("试用副本")
        kotlinx.coroutines.yield()
        assertEquals("试用副本", controller.activeProfile.name)
        assertEquals(draft.colorMode, controller.activeProfile.colorMode)
        assertEquals(original, controller.themes.single { it.id == original.id })
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h890dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeUiTest {

    @Test
    fun renderAllThemesMixAndEditors() {
        runBlocking {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(MusicService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            service.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )

        val repo = FakeThemeRepository(ThemeSamples.playlistsFirst)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            App(themeRepoOverride = repo)
        }

        // Wait cleanly for composition
        captureNamed(activity.get(), "ui_app_vinyl_home", 24)
        val initialQueue = Playback.queue
        val initialSong = Playback.current

        // Verify Sample A loaded: vinyl, playlists-first home, cover L, FIXED
        val stateA = (repo.observe().first { it is ThemeLoad.Loaded } as ThemeLoad.Loaded).result as ThemeResult.Ready
        assertEquals("vinyl", stateA.state.activeThemeId)
        assertEquals("playlists", stateA.state.homeLayout.first().id)
        assertEquals(ModuleSize.L, stateA.state.active.playerLayout.first { it.id == "artwork" }.size)
        assertEquals(ColorMode.FIXED, stateA.state.active.colorMode)

        activity.pause().stop().destroy()
        service.destroy()

        assertEquals(initialQueue, Playback.queue)
        assertEquals(initialSong, Playback.current)
        assertTrue(stateA.state.themes.size == 3)
        }
    }

    @Test
    fun renderVisualShowcaseAndErrorStates() {
        runBlocking {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(MusicService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            service.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )

        var controllerRef: music.luma.themeui.ThemeController? = null
        var uiRef: Ui? = null
        val repo = FakeThemeRepository(ThemeSamples.playlistsFirst)
        var triggerMode by mutableStateOf(0)

        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            val c = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val ctl = androidx.compose.runtime.remember { music.luma.themeui.ThemeController(c, scope, repo) }
            val u = androidx.compose.runtime.remember { Ui(c, scope) }.also { it.themeController = ctl }
            controllerRef = ctl
            uiRef = u

            music.luma.themeui.ObserveThemeRepository(ctl, repo)
            music.luma.themeui.ResolveGlobalPaletteEffect(ctl, c, Playback.current, ctl.activeProfile)
            val tokens = music.luma.themeui.rememberAnimatedThemeTokens(ctl.activeProfile, ctl.resolvedPalette)

            androidx.compose.material3.MaterialTheme(
                colorScheme = if (tokens.isDark) androidx.compose.material3.darkColorScheme(
                    primary = tokens.accent, onPrimary = tokens.onAccent,
                    background = tokens.background, surface = tokens.surface,
                    onBackground = tokens.text, onSurface = tokens.text,
                    onSurfaceVariant = tokens.dim, surfaceContainerHigh = tokens.sheetSurface
                ) else androidx.compose.material3.lightColorScheme(
                    primary = tokens.accent, onPrimary = tokens.onAccent,
                    background = tokens.background, surface = tokens.surface,
                    onBackground = tokens.text, onSurface = tokens.text,
                    onSurfaceVariant = tokens.dim, surfaceContainerHigh = tokens.sheetSurface
                )
            ) {
                androidx.compose.material3.Surface(color = tokens.background, contentColor = tokens.text) {
                    CompositionLocalProvider(
                        LocalUi provides u,
                        music.luma.themeui.LocalLumaTheme provides tokens
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            val bg = rememberLayerBackdrop()
                            // Backdrop wraps ONLY background layer to avoid drawBackdrop self-recursion.
                            ThemeBackgroundLayer(bg, tokens)
                            when (triggerMode) {
                                0 -> Discover(ctl)
                                1 -> NowPlaying()
                                2 -> LyricsPage(bg)
                                3 -> SettingsPage()
                                4 -> music.luma.themeui.AppearancePage(ctl, {}, {})
                                5 -> music.luma.themeui.HomeLayoutEditor(ctl, {})
                                6 -> music.luma.themeui.PlayerLayoutEditor(ctl, Playback.current, true, {})
                            }
                            if (triggerMode == 0) {
                                music.luma.themeui.ThemeDock(
                                    bg, 0, false, Playback.current, {}, {},
                                    Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1. Vinyl Home (Sample A: playlists first) + Player (playing: tonearm engaged) + Lyrics
        captureNamed(activity.get(), "ui_vinyl_home", 20)
        uiRef?.playing = true
        triggerMode = 1
        captureNamed(activity.get(), "ui_vinyl_player", 24)
        uiRef?.lines = demoLines(Playback.current)
        triggerMode = 2
        captureNamed(activity.get(), "ui_vinyl_lyrics", 20)
        uiRef?.playing = false

        // 2. Switch to Aurora (Sample B: metadata before artwork, shared playlists-first home)
        val auroraRes = repo.select("aurora") as ThemeResult.Ready
        assertEquals("playlists", auroraRes.state.homeLayout.first().id)
        assertEquals("metadata", auroraRes.state.active.playerLayout.first().id)
        triggerMode = 0
        captureNamed(activity.get(), "ui_aurora_home", 28)
        triggerMode = 1
        captureNamed(activity.get(), "ui_aurora_player", 28)
        uiRef?.lines = demoLines(Playback.current)
        triggerMode = 2
        captureNamed(activity.get(), "ui_aurora_lyrics", 20)
        triggerMode = 3
        captureNamed(activity.get(), "ui_aurora_settings", 20)
        triggerMode = 4
        captureNamed(activity.get(), "ui_aurora_appearance", 20)

        // 3. Mix-and-match: Night Vinyl (aurora bg + vinyl cover + sakura controls + vinyl effect)
        val baseVinyl = auroraRes.state.themes.first { it.id == "vinyl" }
        val mixProfile = baseVinyl.copy(
            style = baseVinyl.style.copy(
                backgroundId = "aurora",
                coverId = "vinyl",
                controlId = "sakura",
                effectId = "vinyl",
                effectIntensity = 0.85f,
                motionSpeed = 1f
            ),
            playerLayout = listOf(Module("artwork", size = ModuleSize.L), Module("metadata"), Module("transport"))
        )
        val savedMix = repo.saveAs(mixProfile, "夜间黑胶", auroraRes.state.revision) as ThemeResult.Ready
        assertEquals("夜间黑胶", savedMix.state.active.name)
        triggerMode = 1
        captureNamed(activity.get(), "ui_mix_night_vinyl", 28)

        // 4. Home DIY editor + failNextWrite keeps draft & displays error banner
        controllerRef?.startHomeEdit()
        triggerMode = 5
        captureNamed(activity.get(), "ui_home_editor", 20)

        repo.failNextWrite = true
        var closed = false
        controllerRef?.saveHomeDraft { closed = true }
        captureNamed(activity.get(), "ui_save_failed", 16)
        assertEquals(false, closed)
        assertEquals(ThemeError.STORAGE, controllerRef?.actionError)

        // 5. Player DIY editor live preview
        controllerRef?.startPlayerEdit(savedMix.state.active)
        triggerMode = 6
        captureNamed(activity.get(), "ui_player_editor", 24)

        // 6. Delete active custom theme -> safely falls back to basePresetId ("vinyl")
        val revBeforeDelete = (repo.observe().first { it is ThemeLoad.Loaded } as ThemeLoad.Loaded).result.let {
            (it as ThemeResult.Ready).state.revision
        }
        val afterDelete = repo.deleteCustom(savedMix.state.activeThemeId, revBeforeDelete) as ThemeResult.Ready
        assertEquals("vinyl", afterDelete.state.activeThemeId)

        activity.pause().stop().destroy()
        service.destroy()
        }
    }

    @Test
    fun fixedThemePreviewTracksOnlyTheLatestCover() {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        fun advanceUntil(condition: () -> Boolean) {
            repeat(120) {
                looper.idleFor(Duration.ofMillis(30))
                if (condition()) return
                Thread.sleep(15)
            }
            error("Artwork state did not settle")
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val repo = FakeThemeRepository()
        var reference: ThemeController? = null
        var current by mutableStateOf(demos.first())
        activity.get().setContent {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val controller = androidx.compose.runtime.remember {
                ThemeController(activity.get(), scope, repo).apply {
                    accept(ThemeLoad.Loaded(ThemeResult.Ready(ThemePresets.defaults)))
                }
            }
            reference = controller
            ResolveGlobalPaletteEffect(controller, activity.get(), current, controller.activeProfile)
        }
        try {
            advanceUntil { reference?.resolvedPalette != null }
            val controller = requireNotNull(reference)
            assertEquals(null, controller.latestArtworkPixels)
            controller.startPlayerEdit()
            controller.updatePlayerDraft(controller.activeProfile.copy(colorMode = ColorMode.GLOBAL))
            advanceUntil { controller.latestArtworkPixels != null }
            assertEquals(256, controller.latestArtworkPixels?.size)
            assertEquals(controller.activeProfile.basePalette, controller.resolvedPalette?.global)
            current = demos[1]
            looper.idleFor(Duration.ofMillis(35))
            current = song("无图", "本地", "file:///noart", "", 1000)
            advanceUntil { controller.resolvedPalette?.artworkKey == "${current.id}|" }
            assertEquals(null, controller.latestArtworkPixels)
            controller.discardPlayerEdit()
            current = demos.last()
            advanceUntil { controller.latestArtworkKey.startsWith(current.id) }
            assertEquals(null, controller.latestArtworkPixels)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [26, 31, 35], qualifiers = "w360dp-h560dp-420dpi")
    fun corruptReadOnlyAndSmallScreenLargeFont() {
        runBlocking {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(MusicService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, MusicService::class.java),
            service.get().onBind(Intent("androidx.media3.session.MediaSessionService"))
        )

        val corruptRepo = ErrorThemeRepository(ThemeError.CORRUPT)
        var mode by mutableStateOf(0)
        var canWriteResult = true
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            val c = androidx.compose.ui.platform.LocalContext.current
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val ctl = androidx.compose.runtime.remember { music.luma.themeui.ThemeController(c, scope, corruptRepo) }
            val u = androidx.compose.runtime.remember { Ui(c, scope) }.also { it.themeController = ctl }
            music.luma.themeui.ObserveThemeRepository(ctl, corruptRepo)
            canWriteResult = ctl.canWrite
            val tokens = music.luma.themeui.rememberAnimatedThemeTokens(ctl.activeProfile, null)
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalUi provides u,
                music.luma.themeui.LocalLumaTheme provides tokens,
                LocalDensity provides Density(baseDensity.density, 1.3f)
            ) {
                androidx.compose.material3.Surface(color = tokens.background, contentColor = tokens.text) {
                    if (mode == 0) music.luma.themeui.AppearancePage(ctl, {}, {})
                    else NowPlaying()
                }
            }
        }
        val suffix = if (android.os.Build.VERSION.SDK_INT == 35) "" else "_api${android.os.Build.VERSION.SDK_INT}"
        captureNamed(activity.get(), "ui_corrupt_readonly$suffix", 18)
        assertEquals(false, canWriteResult)

        mode = 1
        Playback.failure = "网络暂时不可用，请稍后重试"
        captureNamed(activity.get(), "ui_small_largefont_player$suffix", 18)
        Playback.failure = ""

        activity.pause().stop().destroy()
        service.destroy()
        }
    }
}

@androidx.compose.runtime.Composable
private fun ThemeBackgroundLayer(
    bg: com.kyant.backdrop.backdrops.LayerBackdrop,
    tokens: music.luma.themeui.LumaThemeTokens
) {
    music.luma.themeui.ThemeBackground(
        backgroundId = tokens.style.backgroundId,
        colors = tokens.global,
        moving = false,
        speed = tokens.style.motionSpeed,
        intensity = tokens.style.effectIntensity,
        modifier = Modifier.fillMaxSize().layerBackdrop(bg)
    )
}

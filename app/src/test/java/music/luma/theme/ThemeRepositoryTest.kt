package music.luma.theme

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

internal fun ThemeResult.ready() = (this as ThemeResult.Ready).state
internal suspend fun ThemeRepository.load() =
    (observe().first { it is ThemeLoad.Loaded } as ThemeLoad.Loaded).result

internal suspend fun exerciseRepository(repo: ThemeRepository): ThemeState {
    val start = repo.load().ready()
    assertEquals(ThemePresets.defaults, start)
    val home = start.homeLayout.reversed()
    val sorted = repo.saveHome(home, start.revision).ready()
    assertEquals(ThemeResult.Error(ThemeError.CONFLICT), repo.saveHome(start.homeLayout, start.revision))
    val vinyl = repo.select("vinyl").ready()
    assertTrue(vinyl.revision > sorted.revision)
    val large = vinyl.active.copy(playerLayout = vinyl.active.playerLayout.map {
        if (it.id == "artwork") it.copy(size = ModuleSize.L) else it
    }, colorMode = ColorMode.FIXED)
    repo.saveTheme(large, vinyl.revision).ready()
    val aurora = repo.select("aurora").ready()
    assertEquals(home, aurora.homeLayout)
    assertEquals(ModuleSize.M, aurora.active.playerLayout.first().size)
    val restored = repo.select("vinyl").ready()
    assertEquals(large, restored.active)
    val mix = large.copy(style = large.style.copy(backgroundId = "aurora", motionSpeed = 0.75f))
    val custom = repo.saveAs(mix, " 夜间黑胶 ", restored.revision).ready()
    assertEquals("夜间黑胶", custom.active.name)
    assertEquals(large, custom.themes.single { it.id == "vinyl" })
    assertEquals(custom, repo.load().ready())
    return custom
}

class ThemeRepositoryTest {
    @Test fun previewAndCancellationKeepSavedState() = runBlocking {
        val repo = FakeThemeRepository(ThemeSamples.playlistsFirst)
        val first = repo.load().ready()
        val draft = first.active.copy(playerLayout = first.active.playerLayout.reversed())
        assertNotEquals(first.active, draft)
        assertEquals(first, repo.load().ready())
        val next = repo.select("aurora").ready()
        assertEquals("metadata", next.active.playerLayout.first().id)
        assertEquals(ColorMode.PLAYER, next.active.colorMode)
        assertEquals(first.homeLayout, next.homeLayout)
        assertEquals(first.active, repo.select("vinyl").ready().active)
    }

    @Test fun sharedHomeIndependentPlayer() = runBlocking {
        val repo = FakeThemeRepository()
        val custom = exerciseRepository(repo)
        val removed = repo.deleteCustom(custom.activeThemeId, custom.revision).ready()
        assertEquals("vinyl", removed.activeThemeId)
        val reset = repo.resetTheme("vinyl", removed.revision).ready()
        assertEquals(ThemePresets.installed, reset.themes)
        assertEquals(custom.homeLayout, reset.homeLayout)
    }

    @Test fun invalidEditsLeaveStateUntouched() = runBlocking {
        val repo = FakeThemeRepository()
        val s = repo.load().ready()
        val invalid = ThemeResult.Error(ThemeError.INVALID)
        assertEquals(invalid, repo.deleteCustom("sakura", 0))
        assertEquals(invalid, repo.select("cube"))
        assertEquals(invalid, repo.saveHome(s.homeLayout.map { it.copy(visible = false) }, 0))
        assertEquals(invalid, repo.saveHome(List(3) { s.homeLayout.first() }, 0))
        assertEquals(invalid, repo.saveAs(s.active, "复古黑胶", 0))
        val p = s.active
        for (bad in listOf(
            p.copy(style = p.style.copy(motionSpeed = Float.NaN)),
            p.copy(style = p.style.copy(effectIntensity = 2f)),
            p.copy(style = p.style.copy(coverId = "future")),
            p.copy(playerLayout = p.playerLayout.dropLast(1)),
            p.copy(playerLayout = p.playerLayout.map { it.copy(visible = false) })
        )) assertEquals(invalid, repo.saveTheme(bad, 0))
        repo.failNextWrite = true
        assertEquals(ThemeResult.Error(ThemeError.STORAGE), repo.select("vinyl"))
        assertEquals(s, repo.load().ready())
    }

    @Test fun onlyOneConcurrentEditWins() = runBlocking {
        val repo = FakeThemeRepository()
        val edits = List(2) { async { repo.saveAs(ThemePresets.defaults.active, "副本$it", 0) } }
        val results = edits.map { it.await() }
        assertEquals(1, results.count { it is ThemeResult.Ready })
        assertEquals(1, results.count { it == ThemeResult.Error(ThemeError.CONFLICT) })
    }

    @Test fun paletteScopeFallbackAndContrast() {
        val p = ThemePresets.defaults.active
        val blue = intArrayOf(0xff0000ff.toInt(), 0xff0000ff.toInt(), 0xffff0000.toInt())
        for (mode in ColorMode.entries) {
            val profile = p.copy(colorMode = mode)
            val result = PaletteResolver.resolvePalette(profile, "song", blue)
            assertEquals("song", result.artworkKey)
            assertEquals(mode == ColorMode.FIXED, result.player == p.basePalette)
            assertEquals(mode != ColorMode.GLOBAL, result.global == p.basePalette)
            for (empty in listOf(null, intArrayOf(), intArrayOf(0))) {
                assertEquals(p.basePalette, PaletteResolver.resolvePalette(profile, "", empty).player)
            }
        }
        val extreme = p.copy(colorMode = ColorMode.GLOBAL, basePalette = Palette(-1, 0xff000000.toInt(), -1, -1))
        for (i in 0..255) {
            val colors = PaletteResolver.resolvePalette(extreme, "", intArrayOf(0xff000000.toInt() + i * 65793)).player
            assertTrue(PaletteResolver.contrast(colors.background, colors.text) >= 4.5)
            assertTrue(PaletteResolver.contrast(colors.surface, colors.text) >= 4.5)
            assertTrue(PaletteResolver.contrast(colors.background, colors.accent) >= 4.5)
            assertTrue(PaletteResolver.contrast(colors.surface, colors.accent) >= 4.5)
        }
        val aurora = ThemePresets.installed.single { it.id == "aurora" }
        val darkMatteWithNeon = IntArray(10) { if (it < 7) 0xff080a12.toInt() else 0xff5577ff.toInt() }
        val resolved = PaletteResolver.resolvePalette(aurora, "velvet", darkMatteWithNeon).global
        assertTrue(PaletteResolver.contrast(resolved.background, resolved.accent) >= 4.5)
        assertTrue(PaletteResolver.contrast(resolved.surface, resolved.accent) >= 4.5)
    }
}

package music.luma.theme

enum class ColorMode { FIXED, PLAYER, GLOBAL }
enum class ModuleSize { S, M, L }
data class Module(val id: String, val visible: Boolean = true, val size: ModuleSize = ModuleSize.M)
data class Palette(val background: Int, val surface: Int, val text: Int, val accent: Int)
data class ThemeStyle(
    val backgroundId: String,
    val coverId: String,
    val controlId: String,
    val effectId: String,
    val effectIntensity: Float = 0.6f,
    val motionSpeed: Float = 1f
)
data class ThemeProfile(
    val id: String,
    val name: String,
    val basePresetId: String,
    val colorMode: ColorMode,
    val basePalette: Palette,
    val style: ThemeStyle,
    val playerLayout: List<Module>
)
data class ThemeState(
    val activeThemeId: String,
    val homeLayout: List<Module>,
    val themes: List<ThemeProfile>,
    val revision: Long = 0,
    val schemaVersion: Int = 1
) {
    val active: ThemeProfile get() = themes.first { it.id == activeThemeId }
}

enum class ThemeError { INVALID, CONFLICT, STORAGE, UNSUPPORTED_VERSION, CORRUPT }
sealed interface ThemeResult {
    data class Ready(val state: ThemeState) : ThemeResult
    data class Error(val reason: ThemeError) : ThemeResult
}
sealed interface ThemeLoad {
    data object Loading : ThemeLoad
    data class Loaded(val result: ThemeResult) : ThemeLoad
}

object ThemePresets {
    val reservedIds = setOf("cube", "neon", "galaxy", "cassette", "glass")
    val home = listOf(Module("recommendations"), Module("playlists"), Module("similar"))
    val player = listOf(Module("artwork"), Module("metadata"), Module("transport"))
    private fun preset(id: String, name: String, mode: ColorMode, palette: Palette) =
        ThemeProfile(id, name, id, mode, palette, ThemeStyle(id, id, id, id), player)

    val installed = listOf(
        preset("sakura", "樱花玻璃", ColorMode.FIXED,
            Palette(0xfffff8fa.toInt(), 0xffffebf2.toInt(), 0xff281923.toInt(), 0xffac2056.toInt())),
        preset("aurora", "流体极光", ColorMode.GLOBAL,
            Palette(0xff101827.toInt(), 0xff203449.toInt(), 0xfff3ffff.toInt(), 0xff75ebda.toInt())),
        preset("vinyl", "复古黑胶", ColorMode.PLAYER,
            Palette(0xff201a18.toInt(), 0xff342824.toInt(), 0xfffff5e3.toInt(), 0xffffbd81.toInt()))
    )
    val defaults = ThemeState("sakura", home, installed)
    fun isBuiltIn(id: String) = installed.any { it.id == id }
}

/** Sample A/B share one home layout. Switch via select("aurora") or select("vinyl"). */
object ThemeSamples {
    val playlistsFirst = ThemeState(
        activeThemeId = "vinyl",
        homeLayout = listOf(Module("playlists"), Module("recommendations"), Module("similar")),
        themes = ThemePresets.installed.map { p ->
            when (p.id) {
                "vinyl" -> p.copy(colorMode = ColorMode.FIXED, playerLayout = listOf(
                    Module("artwork", size = ModuleSize.L), Module("metadata"), Module("transport")
                ))
                "aurora" -> p.copy(colorMode = ColorMode.PLAYER, playerLayout = listOf(
                    Module("metadata"), Module("artwork"), Module("transport")
                ))
                else -> p
            }
        }
    )
}

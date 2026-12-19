package music.luma.themeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import music.luma.theme.ColorMode
import music.luma.theme.ModuleSize
import music.luma.theme.Palette
import music.luma.theme.ThemeError
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile
import music.luma.theme.ThemeStyle

fun Int.toComposeColor(): Color = Color(this)

fun Color.contrastAgainst(other: Color): Double {
    val a = luminance().toDouble()
    val b = other.luminance().toDouble()
    val hi = maxOf(a, b)
    val lo = minOf(a, b)
    return (hi + 0.05) / (lo + 0.05)
}

fun bestOnColor(bg: Color): Color {
    val white = Color.White
    val dark = Color(0xff141114)
    return if (bg.contrastAgainst(white) >= bg.contrastAgainst(dark)) white else dark
}

@Immutable
data class ResolvedColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val accent: Color
) {
    val isDark: Boolean = background.luminance() < 0.42f
    val onAccent: Color = bestOnColor(accent)
    val dim: Color = lerp(text, background, if (isDark) 0.30f else 0.32f)
    val subtleText: Color = lerp(text, background, if (isDark) 0.42f else 0.44f)
    val card: Color = if (isDark) {
        lerp(surface, background, 0.24f).copy(alpha = 0.72f)
    } else {
        lerp(surface, Color.White, 0.22f).copy(alpha = 0.76f)
    }
    val cardStrong: Color = if (isDark) {
        lerp(surface, Color.White, 0.05f).copy(alpha = 0.88f)
    } else {
        lerp(surface, Color.White, 0.68f).copy(alpha = 0.90f)
    }
    val border: Color = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        text.copy(alpha = 0.10f)
    }
    val divider: Color = if (isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        lerp(surface, text, 0.08f).copy(alpha = 0.65f)
    }
    val sheetSurface: Color = if (isDark) {
        lerp(surface, background, 0.32f).copy(alpha = 0.96f)
    } else {
        lerp(surface, Color.White, 0.76f).copy(alpha = 0.97f)
    }
    val glassTint: Color = if (isDark) {
        lerp(surface, background, 0.25f).copy(alpha = 0.62f)
    } else {
        Color.White.copy(alpha = 0.78f)
    }
    val dockTint: Color = if (isDark) {
        lerp(surface, background, 0.36f).copy(alpha = 0.78f)
    } else {
        Color.White.copy(alpha = 0.82f)
    }
    val dockPillTint: Color = if (isDark) {
        accent.copy(alpha = 0.26f)
    } else {
        lerp(Color.White, accent, 0.15f).copy(alpha = 0.94f)
    }
    val scrim: Color = if (isDark) {
        background.copy(alpha = 0.42f)
    } else {
        background.copy(alpha = 0.18f)
    }

    companion object {
        fun from(palette: Palette) = ResolvedColors(
            background = palette.background.toComposeColor(),
            surface = palette.surface.toComposeColor(),
            text = palette.text.toComposeColor(),
            accent = palette.accent.toComposeColor()
        )
    }
}

@Immutable
data class LumaThemeTokens(
    val profile: ThemeProfile = ThemePresets.defaults.active,
    val global: ResolvedColors = ResolvedColors.from(ThemePresets.defaults.active.basePalette),
    val player: ResolvedColors = ResolvedColors.from(ThemePresets.defaults.active.basePalette)
) {
    val style: ThemeStyle get() = profile.style
    val isDark: Boolean get() = global.isDark
    val isPlayerDark: Boolean get() = player.isDark

    // Convenience aliases targeting the global scope for pages, lists, sheets, and settings.
    val background: Color get() = global.background
    val surface: Color get() = global.surface
    val text: Color get() = global.text
    val dim: Color get() = global.dim
    val accent: Color get() = global.accent
    val onAccent: Color get() = global.onAccent
    val card: Color get() = global.card
    val cardStrong: Color get() = global.cardStrong
    val border: Color get() = global.border
    val divider: Color get() = global.divider
    val sheetSurface: Color get() = global.sheetSurface
    val glassTint: Color get() = global.glassTint
}

val LocalLumaTheme = staticCompositionLocalOf { LumaThemeTokens() }
val luma: LumaThemeTokens @Composable get() = LocalLumaTheme.current

object ThemeLabels {
    val installedIds = listOf("sakura", "aurora", "vinyl")

    fun presetName(id: String): String = when (id) {
        "sakura" -> "樱花玻璃"
        "aurora" -> "流体极光"
        "vinyl" -> "复古黑胶"
        else -> ThemePresets.installed.find { it.id == id }?.name ?: id
    }

    fun presetTagline(id: String): String = when (id) {
        "sakura" -> "粉白流光 · 液态玻璃 · 飘落樱瓣"
        "aurora" -> "深空极光 · 流彩光晕 · 呼吸霓虹"
        "vinyl" -> "胡桃木纹 · 旋转黑胶 · 暖黄铜质"
        else -> "自定义主题方案"
    }

    fun presetBadge(id: String): String = when (id) {
        "sakura" -> "浅色"
        "aurora" -> "深色"
        "vinyl" -> "复古"
        else -> "自定义"
    }

    fun colorModeName(mode: ColorMode): String = when (mode) {
        ColorMode.FIXED -> "固定配色"
        ColorMode.PLAYER -> "仅播放页"
        ColorMode.GLOBAL -> "全局跟随"
    }

    fun colorModeDesc(mode: ColorMode): String = when (mode) {
        ColorMode.FIXED -> "始终使用主题预设色，跳过封面取色"
        ColorMode.PLAYER -> "播放页随封面动态晕染，其他页面保持主题色"
        ColorMode.GLOBAL -> "封面主色调同步到全局界面（仅传播配色）"
    }

    fun moduleName(id: String, home: Boolean): String = if (home) {
        when (id) {
            "recommendations" -> "推荐卡片"
            "playlists" -> "歌单补给站"
            "similar" -> "相似歌曲"
            else -> id
        }
    } else {
        when (id) {
            "artwork" -> "专辑封面"
            "metadata" -> "歌曲信息"
            "transport" -> "播放控制"
            else -> id
        }
    }

    fun moduleDesc(id: String, home: Boolean): String = if (home) {
        when (id) {
            "recommendations" -> "问候语、猜你喜欢与每日精选"
            "playlists" -> "横向歌单卡片与换一批"
            "similar" -> "与当前歌曲相似的曲目列表"
            else -> ""
        }
    } else {
        when (id) {
            "artwork" -> "可调整 S / M / L 缩放尺寸"
            "metadata" -> "标题、歌手、收藏与更多按钮"
            "transport" -> "进度条、音质与播放控制始终可达"
            else -> ""
        }
    }

    fun sizeLabel(size: ModuleSize): String = when (size) {
        ModuleSize.S -> "S 小"
        ModuleSize.M -> "M 中"
        ModuleSize.L -> "L 大"
    }

    fun errorMessage(error: ThemeError, isRead: Boolean = false): String = when (error) {
        ThemeError.INVALID -> "配置不符合要求，请检查名称（1–48 字、不可重名）及模块设置"
        ThemeError.CONFLICT -> "配置已被其他操作更新，草稿已保留，请重新载入后再保存"
        ThemeError.STORAGE -> if (isRead) "读取主题配置失败，当前使用临时默认外观" else "保存失败，草稿已保留，请重试"
        ThemeError.UNSUPPORTED_VERSION -> "检测到更高版本的主题配置，已保留原数据并暂停写入"
        ThemeError.CORRUPT -> "主题配置数据异常，已保留原数据并暂停写入，避免覆盖"
    }

    fun canWrite(loadError: ThemeError?): Boolean =
        loadError != ThemeError.CORRUPT && loadError != ThemeError.UNSUPPORTED_VERSION && loadError != ThemeError.STORAGE
}

object ThemeTags {
    const val SETTINGS_APPEARANCE = "settings_appearance_entry"
    const val APPEARANCE_PAGE = "appearance_page"
    const val EDIT_HOME_BTN = "edit_home_layout_btn"
    const val EDIT_PLAYER_BTN = "edit_player_layout_btn"
    const val SAVE_AS_BTN = "save_as_theme_btn"
    const val RESET_THEME_BTN = "reset_theme_btn"
    const val DELETE_THEME_BTN = "delete_theme_btn"
    const val HOME_EDITOR = "home_layout_editor"
    const val PLAYER_EDITOR = "player_layout_editor"
    const val SAVE_HOME_BTN = "save_home_btn"
    const val SAVE_PLAYER_BTN = "save_player_btn"
    const val CANCEL_EDITOR_BTN = "cancel_editor_btn"
    const val ERROR_BANNER = "theme_error_banner"
    const val RETRY_LOAD_BTN = "retry_load_theme_btn"
    const val RELOAD_CONFLICT_BTN = "reload_conflict_btn"
    const val PLAYER_ERROR_NOTICE = "player_error_notice"
    const val PLAYER_ROOT = "player_root"
    const val PLAYER_BACK_BTN = "player_back_btn"
    fun themeCard(id: String) = "theme_card_$id"
    fun homeModule(id: String) = "home_module_$id"
    fun playerModule(id: String) = "player_module_$id"
    fun styleChip(slot: String, id: String) = "style_${slot}_$id"
    fun colorModeChip(mode: ColorMode) = "color_mode_${mode.name.lowercase()}"
}

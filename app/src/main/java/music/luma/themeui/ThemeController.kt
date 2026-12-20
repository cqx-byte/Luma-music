package music.luma.themeui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import music.luma.Playback
import music.luma.R
import music.luma.Song
import music.luma.demos
import music.luma.notice
import music.luma.theme.ColorMode
import music.luma.theme.Module
import music.luma.theme.PaletteResolver
import music.luma.theme.ResolvedPalette
import music.luma.theme.ThemeError
import music.luma.theme.ThemeLoad
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile
import music.luma.theme.ThemeRepository
import music.luma.theme.ThemeResult
import music.luma.theme.ThemeState

@Stable
class ThemeController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repo: ThemeRepository
) {
    var load by mutableStateOf<ThemeLoad>(ThemeLoad.Loading)
        private set

    // A transaction may return before the DataStore collector delivers its snapshot.
    internal fun accept(update: ThemeLoad) {
        val ready = (update as? ThemeLoad.Loaded)?.result as? ThemeResult.Ready
        if (ready != null && ready.state.revision < (savedState?.revision ?: 0L)) return
        load = update
    }

    var subscribeRetry by mutableIntStateOf(0)
        private set

    var saving by mutableStateOf(false)
        private set

    var actionError by mutableStateOf<ThemeError?>(null)
        private set

    var actionMessage by mutableStateOf("")
        private set

    var homeDraft by mutableStateOf<List<Module>?>(null)
        private set

    var homeEditRevision by mutableStateOf<Long?>(null)
        private set

    var playerDraft by mutableStateOf<ThemeProfile?>(null)
        private set

    var playerEditRevision by mutableStateOf<Long?>(null)
        private set

    var saveAsOpen by mutableStateOf(false)
        private set

    var saveAsSource by mutableStateOf<ThemeProfile?>(null)
        private set

    var saveAsRevision by mutableStateOf<Long?>(null)
        private set

    var saveAsError by mutableStateOf("")
        private set

    var latestArtworkKey by mutableStateOf("")
        internal set

    var resolvedPalette by mutableStateOf<ResolvedPalette?>(null)
        internal set

    var latestArtworkPixels by mutableStateOf<IntArray?>(null)
        internal set

    val isLoading: Boolean get() = load is ThemeLoad.Loading

    val loadError: ThemeError?
        get() = ((load as? ThemeLoad.Loaded)?.result as? ThemeResult.Error)?.reason

    val savedState: ThemeState?
        get() = ((load as? ThemeLoad.Loaded)?.result as? ThemeResult.Ready)?.state

    val canWrite: Boolean
        get() = !isLoading && ThemeLabels.canWrite(loadError) && !saving

    val activeProfile: ThemeProfile
        get() = savedState?.active ?: ThemePresets.defaults.active

    val homeLayout: List<Module>
        get() = savedState?.homeLayout ?: ThemePresets.defaults.homeLayout

    val themes: List<ThemeProfile>
        get() = savedState?.themes ?: ThemePresets.installed

    fun clearActionError() {
        actionError = null
        actionMessage = ""
    }

    fun retryLoad() {
        clearActionError()
        subscribeRetry++
    }

    fun selectTheme(id: String, onSelected: () -> Unit = {}) {
        if (!canWrite) return
        if (savedState?.activeThemeId == id) {
            onSelected()
            return
        }
        saving = true
        clearActionError()
        scope.launch {
            try {
                if (handleResult(repo.select(id)) && activeProfile.id == id) onSelected()
            } finally {
                saving = false
            }
        }
    }

    fun startHomeEdit() {
        val state = savedState ?: return
        clearActionError()
        homeDraft = state.homeLayout.map { it.copy() }
        homeEditRevision = state.revision
    }

    fun updateHomeDraft(next: List<Module>) {
        if (saving) return
        homeDraft = next.map { it.copy() }
        if (actionError == ThemeError.INVALID) clearActionError()
    }

    fun reloadHomeDraftFromSaved() {
        val state = savedState ?: return
        homeDraft = state.homeLayout.map { it.copy() }
        homeEditRevision = state.revision
        clearActionError()
    }

    fun discardHomeEdit() {
        homeDraft = null
        homeEditRevision = null
        clearActionError()
    }

    fun saveHomeDraft(onSaved: () -> Unit) {
        val draft = homeDraft ?: return
        val rev = homeEditRevision ?: savedState?.revision ?: return
        if (!canWrite) return
        if (draft.none { it.visible }) {
            actionError = ThemeError.INVALID
            actionMessage = "首页至少需要保留一个显示模块"
            return
        }
        saving = true
        clearActionError()
        scope.launch {
            try {
                val res = repo.saveHome(draft.toList(), rev)
                if (handleResult(res)) {
                    homeDraft = null
                    homeEditRevision = null
                    context.notice("首页布局已保存")
                    onSaved()
                }
            } finally {
                saving = false
            }
        }
    }

    fun startPlayerEdit(target: ThemeProfile = activeProfile) {
        val state = savedState ?: return
        clearActionError()
        playerDraft = target.copy(playerLayout = target.playerLayout.map { it.copy() })
        playerEditRevision = state.revision
    }

    fun updatePlayerDraft(next: ThemeProfile) {
        if (saving) return
        playerDraft = next
        if (actionError == ThemeError.INVALID) clearActionError()
    }

    fun reloadPlayerDraftFromSaved() {
        val state = savedState ?: return
        val targetId = playerDraft?.id ?: state.activeThemeId
        val fresh = state.themes.find { it.id == targetId } ?: state.active
        playerDraft = fresh.copy(playerLayout = fresh.playerLayout.map { it.copy() })
        playerEditRevision = state.revision
        clearActionError()
    }

    fun discardPlayerEdit() {
        playerDraft = null
        playerEditRevision = null
        clearActionError()
    }

    fun savePlayerDraft(onSaved: () -> Unit) {
        val draft = playerDraft ?: return
        val rev = playerEditRevision ?: savedState?.revision ?: return
        if (!canWrite) return
        val trimmed = draft.name.trim()
        if (trimmed.isEmpty() || trimmed.length > 48 || trimmed.any { it.isISOControl() }) {
            actionError = ThemeError.INVALID
            actionMessage = "主题名称需为 1–48 个有效字符"
            return
        }
        saving = true
        clearActionError()
        scope.launch {
            try {
                val res = repo.saveTheme(draft.copy(name = trimmed, playerLayout = draft.playerLayout.toList()), rev)
                if (handleResult(res)) {
                    playerDraft = null
                    playerEditRevision = null
                    context.notice("主题已保存")
                    onSaved()
                }
            } finally {
                saving = false
            }
        }
    }

    fun openSaveAs(profile: ThemeProfile = playerDraft ?: activeProfile, revision: Long? = playerEditRevision ?: savedState?.revision) {
        if (!canWrite) return
        if (actionError == ThemeError.STORAGE) clearActionError()
        saveAsSource = profile.copy(playerLayout = profile.playerLayout.map { it.copy() })
        saveAsRevision = revision
        saveAsError = ""
        saveAsOpen = true
    }

    fun closeSaveAs() {
        if (saving) return
        saveAsOpen = false
        saveAsSource = null
        saveAsRevision = null
        saveAsError = ""
    }

    fun confirmSaveAs(rawName: String, onSaved: () -> Unit = {}) {
        val source = saveAsSource ?: return
        val rev = saveAsRevision ?: savedState?.revision ?: return
        if (!canWrite) return
        val name = rawName.trim()
        when {
            name.isEmpty() -> {
                saveAsError = "请输入主题名称"
                return
            }
            name.length > 48 || name.any { it.isISOControl() } -> {
                saveAsError = "名称需为 1–48 个有效字符"
                return
            }
            themes.any { it.name.equals(name, ignoreCase = true) } -> {
                saveAsError = "已存在同名主题，请换一个名称"
                return
            }
        }
        saving = true
        saveAsError = ""
        scope.launch {
            try {
                when (val res = repo.saveAs(source.copy(playerLayout = source.playerLayout.toList()), name, rev)) {
                    is ThemeResult.Ready -> {
                        accept(ThemeLoad.Loaded(res))
                        saveAsOpen = false
                        saveAsSource = null
                        saveAsRevision = null
                        playerDraft = null
                        playerEditRevision = null
                        clearActionError()
                        context.notice("已另存为「$name」")
                        onSaved()
                    }
                    is ThemeResult.Error -> {
                        saveAsError = ThemeLabels.errorMessage(res.reason)
                        // A storage retry belongs to this dialog. The editor retries an in-place save.
                        if (res.reason == ThemeError.CONFLICT) {
                            actionError = res.reason
                            actionMessage = saveAsError
                        }
                    }
                }
            } finally {
                saving = false
            }
        }
    }

    fun resetTheme(id: String) {
        val rev = savedState?.revision ?: return
        if (!canWrite) return
        saving = true
        clearActionError()
        scope.launch {
            try {
                if (handleResult(repo.resetTheme(id, rev))) {
                    context.notice("已恢复默认设置")
                    if (playerDraft?.id == id) reloadPlayerDraftFromSaved()
                }
            } finally {
                saving = false
            }
        }
    }

    fun deleteCustom(id: String, onDeleted: () -> Unit = {}) {
        val rev = savedState?.revision ?: return
        if (!canWrite) return
        saving = true
        clearActionError()
        scope.launch {
            try {
                if (handleResult(repo.deleteCustom(id, rev))) {
                    context.notice("已删除自定义主题")
                    if (playerDraft?.id == id) discardPlayerEdit()
                    onDeleted()
                }
            } finally {
                saving = false
            }
        }
    }

    private fun handleResult(res: ThemeResult): Boolean = when (res) {
        is ThemeResult.Ready -> {
            accept(ThemeLoad.Loaded(res))
            clearActionError()
            true
        }
        is ThemeResult.Error -> {
            actionError = res.reason
            actionMessage = ThemeLabels.errorMessage(res.reason)
            false
        }
    }
}

private fun resolveArtModel(song: Song): Any? = when {
    song.platform == "demo" -> {
        val res = listOf(R.drawable.art0, R.drawable.art1, R.drawable.art2, R.drawable.art3, R.drawable.art4)
        res.getOrNull(demos.indexOf(song).coerceAtLeast(0))
    }
    else -> {
        val url = Playback.artwork[song.id] ?: song.art
        url.takeIf { it.isNotBlank() }
    }
}

private fun buildArtworkKey(song: Song, model: Any?): String =
    "${song.id}|${model?.toString().orEmpty()}"

@Composable
fun ObserveThemeRepository(controller: ThemeController, repo: ThemeRepository) {
    LaunchedEffect(controller, repo, controller.subscribeRetry) {
        repo.observe().collect(controller::accept)
    }
}

@Composable
fun ResolveGlobalPaletteEffect(
    controller: ThemeController,
    context: Context,
    song: Song,
    profile: ThemeProfile
) {
    val artModel = resolveArtModel(song)
    val artworkKey = buildArtworkKey(song, artModel)
    val needsPixels = artModel != null && (profile.colorMode != ColorMode.FIXED ||
        (controller.playerDraft?.colorMode ?: ColorMode.FIXED) != ColorMode.FIXED)
    LaunchedEffect(controller, artworkKey, needsPixels) {
        controller.latestArtworkKey = artworkKey
        controller.latestArtworkPixels = null
        if (!needsPixels) return@LaunchedEffect
        val pixels = try {
            val result = context.imageLoader.execute(
                ImageRequest.Builder(context)
                    .data(artModel)
                    .size(64)
                    .allowHardware(false)
                    .build()
            )
            ensureActive()
            val drawable = result.drawable
            if (drawable == null) {
                null
            } else {
                withContext(Dispatchers.Default) {
                    val bmp = drawable.toBitmap(16, 16)
                    IntArray(256).also { buf ->
                        bmp.getPixels(buf, 0, 16, 0, 0, 16, 16)
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        ensureActive()
        if (controller.latestArtworkKey == artworkKey) controller.latestArtworkPixels = pixels
    }
    // Only the image depends on the song. Reuse its pixels when changing theme or scope.
    val currentPixels = controller.latestArtworkPixels.takeIf { controller.latestArtworkKey == artworkKey }
    LaunchedEffect(controller, artworkKey, profile.id, profile.colorMode, profile.basePalette, currentPixels) {
        controller.resolvedPalette = PaletteResolver.resolvePalette(profile, artworkKey, currentPixels)
    }
}

@Composable
fun rememberAnimatedThemeTokens(
    profile: ThemeProfile,
    resolved: ResolvedPalette?
): LumaThemeTokens {
    val fallback = remember(profile.id, profile.basePalette, profile.colorMode) {
        PaletteResolver.resolvePalette(profile, "", null)
    }
    val effective = if (resolved != null && profile.colorMode != ColorMode.FIXED) resolved else fallback
    val gBg by animateColorAsState(effective.global.background.toComposeColor(), tween(650), label = "gBg")
    val gSurface by animateColorAsState(effective.global.surface.toComposeColor(), tween(650), label = "gSurface")
    val gText by animateColorAsState(effective.global.text.toComposeColor(), tween(520), label = "gText")
    val gAccent by animateColorAsState(effective.global.accent.toComposeColor(), tween(650), label = "gAccent")

    val pBg by animateColorAsState(effective.player.background.toComposeColor(), tween(650), label = "pBg")
    val pSurface by animateColorAsState(effective.player.surface.toComposeColor(), tween(650), label = "pSurface")
    val pText by animateColorAsState(effective.player.text.toComposeColor(), tween(520), label = "pText")
    val pAccent by animateColorAsState(effective.player.accent.toComposeColor(), tween(650), label = "pAccent")

    return LumaThemeTokens(
        profile = profile,
        global = ResolvedColors(gBg, gSurface, gText, gAccent),
        player = ResolvedColors(pBg, pSurface, pText, pAccent)
    )
}

package music.luma

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import music.luma.Playback as P
import music.luma.theme.ThemeRepository
import music.luma.theme.ThemeStore
import music.luma.themeui.AppearancePage
import music.luma.themeui.HomeLayoutEditor
import music.luma.themeui.LocalLumaTheme
import music.luma.themeui.ObserveThemeRepository
import music.luma.themeui.PlayerLayoutEditor
import music.luma.themeui.ResolveGlobalPaletteEffect
import music.luma.themeui.SaveAsThemeDialog
import music.luma.themeui.ThemeBackground
import music.luma.themeui.ThemeController
import music.luma.themeui.ThemeDock
import music.luma.themeui.luma
import music.luma.themeui.rememberAnimatedThemeTokens

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.light(0, 0), SystemBarStyle.light(0, 0))
        val connection = MediaController.Builder(
            this,
            SessionToken(this, ComponentName(this, MusicService::class.java))
        ).buildAsync()
        setContent {
            DisposableEffect(Unit) { onDispose { MediaController.releaseFuture(connection) } }
            App()
            if (savedInstanceState == null) CubeIntro()
        }
    }
}

val HeartRed = Color(0xffed163c)
val icons = Icons.Rounded
val LocalUi = staticCompositionLocalOf<Ui> { error("Missing Ui") }
val ui: Ui @Composable get() = LocalUi.current

class Ui(
    val context: Context,
    val scope: CoroutineScope,
    fullState: MutableState<Boolean> = mutableStateOf(false),
    wordsState: MutableState<Boolean> = mutableStateOf(false)
) {
    val library = context.database.library()
    var tab by mutableIntStateOf(0)
    var page by mutableStateOf("")
    var editorReturnPage by mutableStateOf("外观与主题")
    var full by fullState
    var words by wordsState
    var sheet by mutableStateOf("")
    var selected by mutableStateOf(demos.first())
    var rows by mutableStateOf<List<Entry>>(emptyList())
    var prefs by mutableStateOf<Preferences>(emptyPreferences())
    private fun livePlayer() = P.player?.takeIf { android.os.Looper.myLooper() == it.applicationLooper }
    var playing by mutableStateOf(livePlayer()?.isPlaying == true)
    var position by mutableLongStateOf(livePlayer()?.currentPosition?.coerceAtLeast(0L) ?: 0L)
    var duration by mutableLongStateOf(livePlayer()?.duration?.takeIf { it > 0 } ?: P.current.duration)
    var lyricStatus by mutableStateOf("")
    var lyricRetry by mutableIntStateOf(0)
    var lines by mutableStateOf<List<Line>>(emptyList())
    var chart by mutableStateOf<List<Song>>(emptyList())
    var chartError by mutableStateOf(false)
    var results by mutableStateOf<List<Song>>(emptyList())
    var query by mutableStateOf("")
    private val searchPrefs = context.getSharedPreferences("search", Context.MODE_PRIVATE)
    private var selectedPlatform by mutableStateOf(searchPrefs.getString("platform", null)
        ?.takeIf { it in listOf("wy", "tx", "local") } ?: "wy")
    var platform: String
        get() = selectedPlatform
        set(value) {
            selectedPlatform = value
            searchPrefs.edit().putString("platform", value).apply()
        }
    var sourceBusy by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    var collection by mutableStateOf<List<Song>>(emptyList())
    var heading by mutableStateOf("")
    var themeController: ThemeController? = null

    fun pref(k: String, default: String = "") = prefs[stringPreferencesKey(k)] ?: default
    fun save(k: String, value: String) {
        scope.launch { context.prefs.edit { it[stringPreferencesKey(k)] = value } }
    }
    fun songs(shelf: String) = rows.filter { it.shelf == shelf && it.id.isNotEmpty() }.map { Song(it.json) }
    private val pendingLikes = mutableStateMapOf<String, Boolean>()
    private val likeWrites = Mutex()
    private fun savedLike(id: String) = rows.any { it.shelf == LIKED && it.id == id }
    fun liked(s: Song) = pendingLikes[s.id] ?: savedLike(s.id)
    fun like(s: Song) {
        val target = !liked(s)
        pendingLikes[s.id] = target
        scope.launch {
            likeWrites.withLock {
                if (pendingLikes[s.id] != target) return@withLock
                try {
                    if (target) library.save(Entry(LIKED, s.id, s.json)) else library.remove(LIKED, s.id)
                    // Keep the immediate tap feedback until Room delivers the updated list.
                    withTimeoutOrNull(2500) { snapshotFlow { savedLike(s.id) }.first { it == target } }
                } catch (e: Exception) {
                    ensureActive()
                    context.notice("收藏更新失败，请重试")
                } finally {
                    if (pendingLikes[s.id] == target) pendingLikes.remove(s.id)
                }
            }
        }
    }
    fun more(s: Song) { selected = s; sheet = "更多" }
    fun open(title: String, list: List<Song>) { collection = list; heading = title; page = "曲目" }
    fun openHomeEditor(returnTo: String = page.ifEmpty { "" }) {
        editorReturnPage = returnTo
        themeController?.startHomeEdit()
        full = false
        page = "编辑首页"
    }
    fun openPlayerEditor(returnTo: String = "外观与主题") {
        editorReturnPage = returnTo
        themeController?.startPlayerEdit()
        full = false
        page = "编辑播放页"
    }
    fun play(songs: List<Song>, s: Song) {
        if (s.remote && !P.supports(s, "musicUrl")) {
            context.notice("请先启用支持该平台的洛雪音源")
            page = "音源管理"; full = false; sheet = ""; return
        }
        if (P.player == null) { context.notice("播放器连接中"); return }
        P.play(songs, s)
        sheet = ""; full = true; words = false
    }
    fun back() {
        if (themeController?.saving == true && page in listOf("编辑首页", "编辑播放页", "外观与主题")) return
        when {
            sheet != "" -> sheet = ""
            themeController?.saveAsOpen == true -> themeController?.closeSaveAs()
            full && words -> words = false
            full -> full = false
            page == "编辑首页" -> {
                themeController?.discardHomeEdit()
                page = editorReturnPage
            }
            page == "编辑播放页" -> {
                themeController?.discardPlayerEdit()
                page = editorReturnPage
            }
            page == "外观与主题" -> page = "设置"
            page == "音源管理" && tab == 2 -> page = "设置"
            else -> page = ""
        }
    }
    fun find() {
        val key = query.trim()
        if (key.isBlank() || busy) return
        val src = platform
        busy = true; message = ""; results = emptyList()
        scope.launch {
            library.save(Entry("搜索", key, key))
            try {
                results = withContext(Dispatchers.IO) {
                    if (src == "local") (songs(LOCAL) + demos).filter { (it.title + it.artist + it.album).contains(key, true) }
                    else search(key, src)
                }
                if (results.isEmpty()) message = "没有找到相关歌曲"
            } catch (e: Exception) {
                message = "搜索暂不可用，试试其他平台或本地搜索"
            } finally {
                busy = false
            }
        }
    }
}

private suspend fun <T> withTimeoutOrNull(ms: Long, block: suspend () -> T): T? =
    kotlinx.coroutines.withTimeoutOrNull(ms) { block() }

@Composable
fun App(themeRepoOverride: ThemeRepository? = null) {
    val c = LocalContext.current
    val app = c.applicationContext
    val scope = rememberCoroutineScope()
    val repo: ThemeRepository = remember(app, themeRepoOverride) {
        themeRepoOverride ?: ThemeStore(app.prefs)
    }
    val controller = remember(repo, c, scope) { ThemeController(c, scope, repo) }
    val fullState = rememberSaveable { mutableStateOf(false) }
    val wordsState = rememberSaveable { mutableStateOf(false) }
    val u = remember(c, scope) { Ui(c, scope, fullState, wordsState) }.also { it.themeController = controller }

    ObserveThemeRepository(controller, repo)
    val activeProfile = controller.activeProfile
    ResolveGlobalPaletteEffect(controller, c, P.current, activeProfile)
    val tokens = rememberAnimatedThemeTokens(activeProfile, controller.resolvedPalette)

    // Keep system status & navigation bar icon contrast matched to active light/dark theme.
    val view = LocalView.current
    val darkBars = if (u.full) tokens.isPlayerDark else tokens.isDark
    LaunchedEffect(view, darkBars) {
        val window = (c as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, view).apply {
            isAppearanceLightStatusBars = !darkBars
            isAppearanceLightNavigationBars = !darkBars
        }
    }

    val colorScheme = if (tokens.isDark) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            background = tokens.background,
            surface = tokens.surface,
            surfaceVariant = tokens.card,
            surfaceContainerHigh = tokens.sheetSurface,
            onBackground = tokens.text,
            onSurface = tokens.text,
            onSurfaceVariant = tokens.dim,
            outline = tokens.border,
            surfaceTint = tokens.accent
        )
    } else {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            background = tokens.background,
            surface = tokens.surface,
            surfaceVariant = tokens.card,
            surfaceContainerHigh = tokens.sheetSurface,
            onBackground = tokens.text,
            onSurface = tokens.text,
            onSurfaceVariant = tokens.dim,
            outline = tokens.border,
            surfaceTint = tokens.accent
        )
    }

    LaunchedEffect(Unit) {
        try { u.chart = withContext(Dispatchers.IO) { chart() } }
        catch (e: Exception) { u.chartError = true }
    }
    LaunchedEffect(Unit) { u.library.entries().collect { u.rows = it } }
    LaunchedEffect(controller.subscribeRetry) {
        c.prefs.data.catch { error ->
            if (error !is java.io.IOException) throw error
            c.notice("设置读取失败，请重试")
        }.collect {
            u.prefs = it
        }
    }
    LaunchedEffect(P.player, u.full, P.current) {
        val p = P.player
        if (p == null) {
            u.playing = false
            return@LaunchedEffect
        }
        while (isActive) {
            u.playing = p.isPlaying
            u.position = p.currentPosition.coerceAtLeast(0)
            u.duration = p.duration.takeIf { it > 0 } ?: P.current.duration
            delay(if (u.full) 100 else 500)
        }
    }
    LaunchedEffect(P.current, P.active, P.capabilities, u.lyricRetry, u.rows.firstOrNull { it.shelf == "歌词" && it.id == P.current.id }) {
        val s = P.current
        u.lines = emptyList()
        u.lyricStatus = ""
        val imported = u.rows.find { it.shelf == "歌词" && it.id == s.id }
        when {
            imported != null -> u.lines = runCatching { lyrics(imported.json) }.getOrDefault(emptyList())
            s.platform == "demo" -> u.lines = demoLines(s)
            s.remote -> {
                if (s.art.isEmpty() && P.supports(s, "pic")) launch {
                    runCatching { c.execute(P.active, s, "pic") as String }.getOrNull()
                        ?.takeIf { it.startsWith("https://") }?.let { P.artwork[s.id] = it }
                }
                val source = P.active
                val script: (suspend () -> Any)? = if (source.isNotBlank() && P.supports(s, "lyric")) {
                    { c.execute(source, s, "lyric") }
                } else null
                u.lyricStatus = "正在加载歌词…"
                try {
                    val result = loadTimedLyrics(script) { platformLyrics(s) }
                    ensureActive()
                    u.lines = result
                    u.lyricStatus = if (result.isEmpty()) "平台暂无同步歌词" else ""
                } catch (e: Exception) {
                    ensureActive()
                    u.lyricStatus = "歌词加载失败"
                }
            }
        }
    }
    BackHandler(u.full || u.page != "" || u.sheet != "" || controller.saveAsOpen) { u.back() }

    MaterialTheme(colorScheme = colorScheme) {
        Surface(color = tokens.background, contentColor = tokens.text) {
            CompositionLocalProvider(
                LocalUi provides u,
                LocalLumaTheme provides tokens
            ) {
                Box(Modifier.fillMaxSize()) {
                    val bg = rememberLayerBackdrop()
                    val overlay = rememberLayerBackdrop()
                    Box(Modifier.fillMaxSize().layerBackdrop(overlay)) {
                        Box(Modifier.fillMaxSize().layerBackdrop(bg)) {
                            // Lists and browsing pages stay calm without heavy animated loops.
                            ThemeBackground(
                                backgroundId = tokens.style.backgroundId,
                                colors = tokens.global,
                                moving = false,
                                speed = tokens.style.motionSpeed,
                                intensity = tokens.style.effectIntensity,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                when (u.page) {
                                    "设置" -> SettingsPage()
                                    "外观与主题" -> AppearancePage(
                                        controller = controller,
                                        onOpenHomeEditor = { u.openHomeEditor("外观与主题") },
                                        onOpenPlayerEditor = { u.openPlayerEditor("外观与主题") }
                                    )
                                    "编辑首页" -> HomeLayoutEditor(
                                        controller = controller,
                                        onClose = { u.page = u.editorReturnPage }
                                    )
                                    "编辑播放页" -> PlayerLayoutEditor(
                                        controller = controller,
                                        currentSong = P.current,
                                        playing = u.playing,
                                        onClose = { u.page = u.editorReturnPage }
                                    )
                                    "音源管理" -> Sources()
                                    "曲目" -> CollectionPage()
                                    else -> when (u.tab) {
                                        0 -> Discover(controller)
                                        1 -> SearchPage()
                                        else -> Mine()
                                    }
                                }
                            }
                        }
                        if (u.page.isEmpty()) {
                            ThemeDock(
                                bg = bg,
                                tab = u.tab,
                                playing = u.playing && !u.full,
                                song = P.current,
                                onSelectTab = { u.tab = it },
                                onOpenPlayer = { u.words = false; u.full = true },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                        AnimatedVisibility(
                            u.full,
                            enter = slideInVertically(tween(350)) { it },
                            exit = slideOutVertically(tween(300)) { it }
                        ) { NowPlaying() }
                    }
                    if (u.sheet.isNotBlank()) Sheets(overlay)
                    SaveAsThemeDialog(controller) {
                        if (u.page == "编辑播放页") u.page = "外观与主题"
                    }
                }
            }
        }
    }
}

@Composable
fun Label(
    text: String,
    size: Int = 15,
    color: Color = Color.Unspecified,
    bold: Boolean = false,
    mod: Modifier = Modifier,
    lines: Int = 1
) {
    val resolved = if (color == Color.Unspecified) luma.text else color
    Text(
        text,
        mod,
        resolved,
        fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        lineHeight = (size * 1.28).sp,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun Glyph(
    icon: ImageVector,
    name: String,
    size: Int = 24,
    color: Color = Color.Unspecified,
    click: () -> Unit
) {
    val resolved = if (color == Color.Unspecified) luma.text else color
    IconButton(onClick = click) { Icon(icon, name, Modifier.size(size.dp), tint = resolved) }
}

@Composable
fun Art(s: Song, m: Modifier) {
    if (s.platform == "demo") {
        val res = listOf(R.drawable.art0, R.drawable.art1, R.drawable.art2, R.drawable.art3, R.drawable.art4)
        Image(painterResource(res[demos.indexOf(s).coerceAtLeast(0)]), s.title, m, contentScale = ContentScale.Crop)
        return
    }
    AsyncImage(
        P.artwork[s.id] ?: s.art.ifBlank { R.drawable.logo },
        s.title,
        m.background(luma.card),
        contentScale = ContentScale.Crop,
        error = painterResource(R.drawable.logo)
    )
}

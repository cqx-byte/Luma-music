package music.luma

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs
import kotlinx.coroutines.launch
import music.luma.Playback as P
import music.luma.coverflow.CoverFlowController
import music.luma.playerui.CoverFlowOverlay
import music.luma.playerui.CoverFlowTags
import music.luma.playerui.coverFlowArtworkGesture
import music.luma.playerui.rememberCoverFlowState
import music.luma.theme.ModuleSize
import music.luma.themeui.ResolvedColors
import music.luma.themeui.ThemeArtwork
import music.luma.themeui.ThemeBackground
import music.luma.themeui.ThemeEffectOverlay
import music.luma.themeui.ThemePlayButton
import music.luma.themeui.ThemeProgressBar
import music.luma.themeui.ThemeTags
import music.luma.themeui.luma
import music.luma.themeui.themeGlass

// Retained for CubeIntro launch animation; read animation clock only during draw.
@Composable
fun PinkFlow(modifier: Modifier, moving: Boolean = true, cover: Color = Color(0xffffc4d8)) {
    val phase = if (moving) {
        rememberInfiniteTransition(label = "粉白流光").animateFloat(
            0f, 6.2831855f, infiniteRepeatable(tween(22000, easing = LinearEasing)), label = "光晕位置"
        )
    } else null
    val blush = lerp(Color(0xffffbad3), cover, .13f)
    Canvas(modifier) {
        val t = phase?.value ?: 0f
        val x = kotlin.math.sin(t)
        val y = kotlin.math.cos(t)
        val w = size.width
        val h = size.height
        val radius = maxOf(w, h * .58f)
        fun glow(color: Color, cx: Float, cy: Float, r: Float) {
            drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(w * cx, h * cy), radius * r))
        }
        drawRect(Color(0xfffff8fa))
        glow(blush.copy(.89f), .5f + .49f * x, .09f + .12f * y, .86f)
        glow(Color(0xffffc0df), .54f - .55f * x, .59f - .16f * y, .87f)
        glow(Color(0xffffd2c9), .52f + .5f * y, .96f + .08f * x, .79f)
        glow(Color.White, .46f - .44f * y, .31f + .19f * x, .62f)
        glow(Color.White, .5f + .46f * x, .78f - .08f * y, .72f)
    }
}

@Composable
fun GlassIcon(
    bg: Backdrop,
    icon: ImageVector,
    name: String,
    color: Color = Color.Unspecified,
    click: () -> Unit
) {
    val tokens = luma
    val colors = tokens.player
    val tint = if (color == Color.Unspecified) colors.text else color
    Box(
        Modifier.size(40.dp).themeGlass(bg, tokens.style.controlId, colors, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Glyph(icon, name, 21, tint, click)
    }
}

@Composable
fun SongHeader(bg: Backdrop, compact: Boolean) {
    val u = ui
    val s = P.current
    val tokens = luma
    val colors = tokens.player
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (compact) {
            Art(s, Modifier.size(59.dp).clip(RoundedCornerShape(11.dp)).clickable { u.words = false })
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f).clickable { u.words = !compact }) {
            Label(s.title, if (compact) 19 else 25, colors.text, bold = true)
            Label(s.artist, if (compact) 15 else 18, colors.text.copy(alpha = 0.72f))
        }
        val liked = u.liked(s)
        val pulse = remember(s.id) { Animatable(1f) }
        val scope = rememberCoroutineScope()
        IconToggleButton(
            checked = liked,
            onCheckedChange = { checked ->
                u.like(s)
                scope.launch {
                    pulse.snapTo(if (checked) 1.32f else .85f)
                    pulse.animateTo(1f, spring(dampingRatio = .54f, stiffness = 470f))
                }
            },
            modifier = Modifier.size(48.dp)
        ) {
            Box(
                Modifier.size(40.dp).themeGlass(bg, tokens.style.controlId, colors, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (liked) icons.Favorite else icons.FavoriteBorder,
                    if (liked) "取消喜欢" else "喜欢",
                    Modifier.size(24.dp).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
                    tint = if (liked) HeartRed else colors.text
                )
            }
        }
        Spacer(Modifier.width(5.dp))
        GlassIcon(bg, icons.MoreHoriz, "更多", colors.text) { u.more(s) }
    }
}

@Composable
fun NowPlaying(
    coverFlowController: CoverFlowController = P.coverFlow,
    coverFlowHoldMs: Long = 1500L
) {
    val u = ui
    val tokens = luma
    val colors = tokens.player
    val style = tokens.style
    val bg = rememberLayerBackdrop()
    val layout = tokens.profile.playerLayout
    val isDefaultOrder = layout.map { it.id } == listOf("artwork", "metadata", "transport")
    val animateAmbient = u.playing && !u.words

    val coverSnapshot by coverFlowController.state.collectAsState()
    val coverFlowState = rememberCoverFlowState(coverFlowController, coverFlowHoldMs)
    LaunchedEffect(coverSnapshot) { coverFlowState.onExternalSnapshot(coverSnapshot) }
    val orientation = LocalConfiguration.current.orientation
    var lastOrientation by remember { mutableIntStateOf(orientation) }
    LaunchedEffect(orientation) {
        if (orientation != lastOrientation) {
            lastOrientation = orientation
            coverFlowState.dismissImmediately()
        }
    }
    LaunchedEffect(u.words, u.sheet) {
        if (u.words || u.sheet.isNotEmpty()) coverFlowState.dismissImmediately()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, coverFlowState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                coverFlowState.dismissImmediately()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            coverFlowState.dismissImmediately()
        }
    }
    val windowInfo = LocalWindowInfo.current
    var wasWindowFocused by remember { mutableStateOf(windowInfo.isWindowFocused) }
    LaunchedEffect(windowInfo.isWindowFocused) {
        val focused = windowInfo.isWindowFocused
        if (wasWindowFocused && !focused) {
            coverFlowState.dismissImmediately()
        }
        wasWindowFocused = focused
    }
    BackHandler(enabled = coverFlowState.isActive) { coverFlowState.dismissImmediately() }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag(ThemeTags.PLAYER_ROOT)
    ) {
        // Capture background + decorative effect overlay so glass controls refract them cleanly.
        Box(Modifier.fillMaxSize().layerBackdrop(bg)) {
            ThemeBackground(
                backgroundId = style.backgroundId,
                colors = colors,
                moving = animateAmbient,
                speed = style.motionSpeed,
                intensity = style.effectIntensity,
                modifier = Modifier.fillMaxSize()
            )
            if (!u.words && style.effectIntensity > 0.01f) {
                ThemeEffectOverlay(
                    effectId = style.effectId,
                    colors = colors,
                    intensity = style.effectIntensity,
                    speed = style.motionSpeed,
                    playing = animateAmbient,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Crossfade(u.words, animationSpec = tween(320), label = "playerWords") { words ->
            if (words) {
                LyricsPage(bg)
            } else {
                var overlayRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                var artworkBounds by remember { mutableStateOf<Rect?>(null) }
                Box(Modifier.fillMaxSize().onGloballyPositioned { overlayRootCoords = it }) {
                BoxWithConstraints(
                    Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(horizontal = 27.dp)
                ) {
                    val density = LocalDensity.current
                    val isSmallScreen = maxHeight < 580.dp || density.fontScale > 1.2f && maxHeight < 650.dp
                    val artworkMod = layout.find { it.id == "artwork" }
                    val gapAfter = if (maxHeight > 620.dp) 25.dp else 10.dp
                    val gaps = if (isDefaultOrder) gapAfter else if (maxHeight > 620.dp) 54.dp else 34.dp
                    // Reserve the complete control block even when artwork is first and text is scaled up.
                    val reserved = with(density) {
                        val banner = when {
                            P.failure.isNotBlank() -> maxOf(46.dp, 36.sp.toDp() + 32.dp)
                            isSmallScreen -> 46.dp
                            else -> 0.dp
                        }
                        banner + gaps + maxOf(48.dp, 58.sp.toDp()) + 190.dp + 17.sp.toDp()
                    }
                    val scroll = maxHeight - reserved < 100.dp
                    val available = minOf(maxWidth, (maxHeight - reserved).coerceAtLeast(100.dp))
                    val effectiveArtSize = when (artworkMod?.size ?: ModuleSize.M) {
                        ModuleSize.S -> available * 0.64f
                        ModuleSize.M -> available * 0.90f
                        ModuleSize.L -> available
                    }
                    val chromeFade = Modifier.graphicsLayer { alpha = coverFlowState.chromeAlpha }

                    Column(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(scroll, coverFlowState) {
                                if (scroll) return@pointerInput
                                var drag = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { drag = 0f },
                                    onDragEnd = {
                                        if (coverFlowState.isActive) return@detectVerticalDragGestures
                                        if (drag > 85.dp.toPx()) u.full = false
                                        else if (drag < -65.dp.toPx()) u.words = true
                                    }
                                ) { _, dy ->
                                    if (!coverFlowState.isActive) drag += dy
                                }
                            }
                            .then(if (scroll) Modifier.verticalScroll(rememberScrollState(), enabled = !coverFlowState.isActive) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Small-screen safeguard: always keep a reachable collapse/return button at top-left.
                        if (isSmallScreen) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 2.dp)
                                    .then(chromeFade),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.testTag(ThemeTags.PLAYER_BACK_BTN)) {
                                    GlassIcon(bg, icons.KeyboardArrowDown, "收起播放器", colors.text) { u.full = false }
                                }
                                if (P.failure.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .testTag(ThemeTags.PLAYER_ERROR_NOTICE)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(colors.sheetSurface)
                                            .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Label(P.failure, 12, colors.text, bold = true, lines = 2)
                                    }
                                }
                            }
                        } else if (P.failure.isNotBlank()) {
                            // Independent playback error banner above all reorderable modules.
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 4.dp)
                                    .then(chromeFade)
                                    .testTag(ThemeTags.PLAYER_ERROR_NOTICE)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.sheetSurface)
                                    .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Label(P.failure, 13, colors.text, bold = true, lines = 2)
                            }
                        }

                        Spacer(Modifier.weight(if (isSmallScreen) 0.5f else 1.1f))
                        layout.forEachIndexed { idx, mod ->
                            when (mod.id) {
                                "artwork" -> ThemeArtwork(
                                    coverId = style.coverId,
                                    song = P.current,
                                    colors = colors,
                                    size = effectiveArtSize,
                                    playing = animateAmbient && !coverFlowState.isActive && style.effectIntensity > 0.01f,
                                    speed = style.motionSpeed,
                                    modifier = Modifier
                                        .testTag(CoverFlowTags.ARTWORK_TOUCH)
                                        .onGloballyPositioned { coords ->
                                            val root = overlayRootCoords
                                            if (root != null && root.isAttached && coords.isAttached) {
                                                artworkBounds = root.localBoundingBoxOf(coords, clipBounds = false)
                                            }
                                        }
                                        .coverFlowArtworkGesture(coverFlowState, coverSnapshot)
                                        .graphicsLayer { alpha = coverFlowState.restingArtworkAlpha(style.coverId) },
                                    onClick = { u.words = true }
                                )
                                "metadata" -> Box(chromeFade) { SongHeader(bg, false) }
                                "transport" -> Box(chromeFade) { Transport(bg) }
                            }
                            // Keep balanced default vertical rhythm when default order is active.
                            if (isDefaultOrder) {
                                if (idx == 0) Spacer(Modifier.height(gapAfter))
                                if (idx == 1) Spacer(Modifier.weight(if (isSmallScreen) 0.45f else 1f))
                            } else if (idx < layout.lastIndex) {
                                Spacer(Modifier.height(if (this@BoxWithConstraints.maxHeight > 620.dp) 22.dp else 12.dp))
                                if (idx == 1) Spacer(Modifier.weight(0.6f))
                            }
                        }
                        if (!isDefaultOrder) Spacer(Modifier.height(10.dp))
                    }
                }
                CoverFlowOverlay(
                    state = coverFlowState,
                    latestSnapshot = coverSnapshot,
                    artworkBounds = artworkBounds,
                    coverId = style.coverId,
                    colors = colors,
                    errorMessage = P.failure,
                    modifier = Modifier.fillMaxSize()
                )
                }
            }
        }
    }
}

@Composable
fun Transport(bg: Backdrop) {
    val u = ui
    val p = P.player
    val tokens = luma
    val colors = tokens.player
    var shuffle by remember(p) { mutableStateOf(p?.shuffleModeEnabled == true) }
    var loop by remember(p) {
        mutableIntStateOf(
            (p?.repeatMode ?: Player.REPEAT_MODE_OFF)
                .takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL }
                ?: Player.REPEAT_MODE_OFF
        )
    }
    DisposableEffect(p) {
        if (p == null) return@DisposableEffect onDispose {}
        shuffle = p.shuffleModeEnabled
        loop = p.repeatMode.takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL } ?: Player.REPEAT_MODE_OFF
        val listener = object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                shuffle = shuffleModeEnabled
            }
            override fun onRepeatModeChanged(repeatMode: Int) {
                loop = repeatMode.takeIf { it in Player.REPEAT_MODE_OFF..Player.REPEAT_MODE_ALL } ?: Player.REPEAT_MODE_OFF
            }
        }
        p.addListener(listener)
        onDispose { p.removeListener(listener) }
    }
    val dimControl = colors.text.copy(alpha = 0.62f)

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PlaybackProgress(bg)
        Row(
            Modifier.fillMaxWidth().height(84.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Glyph(
                if (shuffle) icons.Shuffle else if (loop == 1) icons.RepeatOne else if (loop == 2) icons.Repeat else icons.TrendingFlat,
                "播放顺序",
                22,
                if (shuffle || loop != 0) colors.accent else colors.text
            ) {
                val player = p ?: run { u.context.notice("播放器连接中"); return@Glyph }
                var nextShuffle = shuffle
                var nextLoop = loop
                when {
                    nextShuffle -> { nextShuffle = false; nextLoop = Player.REPEAT_MODE_ONE }
                    nextLoop == Player.REPEAT_MODE_ONE -> nextLoop = Player.REPEAT_MODE_ALL
                    nextLoop == Player.REPEAT_MODE_ALL -> nextLoop = Player.REPEAT_MODE_OFF
                    else -> { nextShuffle = true; nextLoop = Player.REPEAT_MODE_OFF }
                }
                shuffle = nextShuffle
                loop = nextLoop
                player.shuffleModeEnabled = nextShuffle
                player.repeatMode = nextLoop
                u.context.notice(if (nextShuffle) "随机播放" else listOf("顺序播放", "单曲循环", "列表循环")[nextLoop])
            }
            Glyph(icons.FastRewind, "上一首", 39, colors.text) {
                if (p?.hasPreviousMediaItem() == true) p.seekToPreviousMediaItem() else p?.seekTo(0)
            }
            ThemePlayButton(
                playing = u.playing,
                controlId = tokens.style.controlId,
                colors = colors,
                onClick = { P.toggle() }
            )
            Glyph(icons.FastForward, "下一首", 39, colors.text) {
                if (p?.hasNextMediaItem() == true) p.seekToNextMediaItem() else p?.seekTo(0, 0)
            }
            Glyph(icons.VolumeUp, "音量", 23, colors.text) { u.sheet = "音量" }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Glyph(icons.Subtitles, "歌词", 22, dimControl) { u.words = true }
            Glyph(icons.QueueMusic, "队列", 24, dimControl) { u.sheet = "播放队列" }
            Glyph(icons.Alarm, "定时关闭", 22, if (P.sleepUntil > 0) colors.accent else dimControl) { u.sheet = "定时关闭" }
        }
    }
}

@Composable
private fun PlaybackProgress(bg: Backdrop) {
    val u = ui
    val tokens = luma
    val colors = tokens.player
    var seek by remember(P.current) { mutableFloatStateOf(-1f) }
    val knownDur = u.duration
    val pos = when {
        seek >= 0 && knownDur > 0 -> (seek * knownDur).toLong()
        knownDur > 0 -> u.position.coerceIn(0L, knownDur)
        else -> u.position.coerceAtLeast(0L)
    }
    val progress = if (knownDur > 0) (pos.toFloat() / knownDur).coerceIn(0f, 1f) else 0f
    ThemeProgressBar(
        value = progress,
        controlId = tokens.style.controlId,
        colors = colors,
        onValueChange = { if (knownDur > 0) seek = it },
        onValueChangeFinished = {
            if (seek >= 0 && knownDur > 0) {
                val target = (knownDur * seek).toLong()
                P.player?.let { player ->
                    player.seekTo(target)
                    u.position = target
                }
            }
            seek = -1f
        }
    )
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Label(clock(pos), 13, colors.text.copy(alpha = 0.76f))
        Row(
            Modifier
                .themeGlass(bg, tokens.style.controlId, colors, CircleShape)
                .clickable { u.sheet = "音质" }
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icons.GraphicEq, null, Modifier.size(16.dp), tint = colors.accent)
            Spacer(Modifier.width(5.dp))
            Label(P.format.substringBefore(" · ").ifBlank { "音质" }, 12, colors.text, bold = true)
        }
        Label("-" + clock((knownDur - pos).coerceAtLeast(0L)), 13, colors.text.copy(alpha = 0.76f))
    }
}

@Composable
fun LyricsPage(bg: Backdrop) {
    val u = ui
    val colors = luma.player
    val lines = u.lines
    val offsetMs = u.pref("offset", "0").toLongOrNull() ?: 0L
    val index by remember(lines, offsetMs) {
        derivedStateOf { lines.indexOfLast { it.ms <= u.position + offsetMs }.coerceAtLeast(0) }
    }
    val size = u.pref("font", "31").toIntOrNull() ?: 31
    val state = rememberLazyListState()

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = if (colors.isDark) 0.34f else 0.14f))
            .systemBarsPadding()
            .padding(horizontal = 23.dp)
            .padding(top = 22.dp)
    ) {
        SongHeader(bg, true)
        if (lines.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Label(u.lyricStatus.ifBlank { "暂无歌词" }, 17, colors.dim)
                if (P.current.remote && u.lyricStatus != "正在加载歌词…") {
                    TextButton(onClick = { u.lyricRetry++ }) { Text("重新加载", color = colors.accent) }
                }
                TextButton(onClick = { u.words = false }) { Text("返回播放器", color = colors.accent) }
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val inset = maxHeight * .31f
                LaunchedEffect(index, lines) { state.animateScrollToItem(index) }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state,
                    contentPadding = PaddingValues(top = inset, bottom = maxHeight * .62f)
                ) {
                    itemsIndexed(lines) { i, line ->
                        val d = abs(i - index)
                        val alpha by animateFloatAsState(if (d == 0) 1f else if (d == 1) .52f else .28f, tween(310), label = "lyricAlpha")
                        val blur by animateDpAsState(if (d == 0) 0.dp else if (d == 1) 1.dp else 2.7.dp, label = "lyricBlur")
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .blur(blur)
                                .alpha(alpha)
                                .clickable { P.player?.seekTo((line.ms - offsetMs).coerceAtLeast(0)) }
                                .padding(vertical = 17.dp)
                        ) {
                            val text = buildAnnotatedString {
                                if (d == 0 && line.words.isNotEmpty()) line.words.forEach { (ms, word) ->
                                    withStyle(SpanStyle(color = if (u.position + offsetMs >= ms) colors.text else colors.dim)) {
                                        append(word)
                                    }
                                } else append(line.text)
                            }
                            Text(
                                text,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = size.sp,
                                lineHeight = (size * 1.13).sp,
                                color = colors.text
                            )
                            if (u.pref("translate") != "off" && line.translation.isNotEmpty()) {
                                Label(line.translation, 17, colors.text.copy(alpha = 0.78f), true, Modifier.padding(top = 5.dp), 4)
                            }
                        }
                    }
                }
            }
        }
    }
}

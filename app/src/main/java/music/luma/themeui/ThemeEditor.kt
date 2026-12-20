package music.luma.themeui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import music.luma.Glyph
import music.luma.HeartRed
import music.luma.Label
import music.luma.Song
import music.luma.icons
import music.luma.theme.ColorMode
import music.luma.theme.Module
import music.luma.theme.ModuleSize
import music.luma.theme.PaletteResolver
import music.luma.theme.ThemeError
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile

private fun <T> List<T>.swapped(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this.toList()
    return toMutableList().apply {
        val item = removeAt(from)
        add(to, item)
    }.toList()
}

// Keep the pointer coroutine attached to the moving module, including across multiple swaps.
// Player rows have different heights, especially when fonts are scaled.
@Composable
private fun ReorderableModules(
    modules: List<Module>,
    gap: Dp,
    onMove: (List<Module>) -> Unit,
    content: @Composable (Int, Module, Boolean, Modifier, Modifier) -> Unit
) {
    val heights = remember { mutableMapOf<String, Int>() }
    val move by rememberUpdatedState(onMove)
    val latest by rememberUpdatedState(modules)
    var draggingId by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    fun finish() {
        draggingId = null
        offset = 0f
    }
    modules.forEachIndexed { index, mod ->
        key(mod.id) {
            val dragging = draggingId == mod.id
            val row = Modifier
                .onSizeChanged { heights[mod.id] = it.height }
                .zIndex(if (dragging) 2f else 0f)
                .offset { IntOffset(0, if (dragging) offset.roundToInt() else 0) }
            val handle = Modifier.pointerInput(mod.id, gap) {
                detectVerticalDragGestures(
                    onDragStart = { draggingId = mod.id; offset = 0f },
                    onDragCancel = ::finish,
                    onDragEnd = ::finish
                ) { _, dy ->
                    offset += dy
                    val list = latest
                    val from = list.indexOfFirst { it.id == mod.id }
                    val direction = if (offset > 0f) 1 else -1
                    val to = from + direction
                    if (from in list.indices && to in list.indices) {
                        val neighbor = heights[list[to].id] ?: return@detectVerticalDragGestures
                        val distance = neighbor + gap.toPx()
                        if (offset * direction > distance * 0.56f) {
                            move(list.swapped(from, to))
                            offset -= direction * distance
                        }
                    }
                }
            }
            content(index, mod, dragging, row, handle)
        }
    }
}

@Composable
fun HomeLayoutEditor(
    controller: ThemeController,
    onClose: () -> Unit
) {
    val tokens = luma
    val colors = tokens.global
    val draft = controller.homeDraft ?: controller.homeLayout
    var hint by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag(ThemeTags.HOME_EDITOR)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(icons.ArrowBackIosNew, "返回", 20, colors.text) {
                    if (!controller.saving) {
                        controller.discardHomeEdit()
                        onClose()
                    }
                }
                Column(Modifier.weight(1f)) {
                    Label("首页 · 所有主题共用", 19, colors.text, bold = true)
                    Label("调整推荐页模块顺序、显示与卡片尺寸", 12, colors.dim)
                }
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live miniature home wireframe reflecting exact draft order & S/M/L heights.
            HomeWireframePreview(draft, colors)

            Label("拖动右侧手柄或使用上下箭头排序", 12, colors.dim, mod = Modifier.padding(horizontal = 4.dp))

            ReorderableModules(draft, 12.dp, controller::updateHomeDraft) { index, mod, isDragging, row, handle ->
                val scale by animateFloatAsState(if (isDragging) 1.03f else 1f, tween(140), label = "homeDragScale")
                val elevation by animateDpAsState(if (isDragging) 10.dp else 0.dp, tween(140), label = "homeDragElev")
                val visibleCount = draft.count { it.visible }
                val shape = RoundedCornerShape(20.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(row)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .shadow(elevation, shape)
                        .testTag(ThemeTags.homeModule(mod.id))
                        .clip(shape)
                        .background(if (mod.visible) colors.cardStrong else colors.card.copy(alpha = 0.55f))
                        .border(1.dp, if (isDragging) colors.accent else colors.border, shape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = if (mod.visible) 0.16f else 0.06f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Label("${index + 1}", 13, if (mod.visible) colors.accent else colors.dim, bold = true)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Label(
                                ThemeLabels.moduleName(mod.id, home = true),
                                15,
                                if (mod.visible) colors.text else colors.dim,
                                bold = true
                            )
                            Label(ThemeLabels.moduleDesc(mod.id, home = true), 12, colors.dim)
                        }
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = "拖动排序${ThemeLabels.moduleName(mod.id, true)}",
                            tint = colors.dim,
                            modifier = Modifier
                                .size(28.dp)
                                .padding(2.dp)
                                .then(handle)
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SizeSelector(
                            selected = mod.size,
                            colors = colors,
                            onSelect = { newSize ->
                                controller.updateHomeDraft(
                                    draft.map { if (it.id == mod.id) it.copy(size = newSize) else it }
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Glyph(
                                Icons.Rounded.ArrowUpward,
                                "上移${ThemeLabels.moduleName(mod.id, true)}",
                                18,
                                if (index > 0) colors.text else colors.dim.copy(alpha = 0.35f)
                            ) {
                                if (index > 0) controller.updateHomeDraft(draft.swapped(index, index - 1))
                            }
                            Glyph(
                                Icons.Rounded.ArrowDownward,
                                "下移${ThemeLabels.moduleName(mod.id, true)}",
                                18,
                                if (index < draft.lastIndex) colors.text else colors.dim.copy(alpha = 0.35f)
                            ) {
                                if (index < draft.lastIndex) controller.updateHomeDraft(draft.swapped(index, index + 1))
                            }
                            Switch(
                                checked = mod.visible,
                                onCheckedChange = { checked ->
                                    if (!checked && visibleCount <= 1) {
                                        hint = "首页至少需要保留一个显示模块"
                                    } else {
                                        hint = ""
                                        controller.updateHomeDraft(
                                            draft.map { if (it.id == mod.id) it.copy(visible = checked) else it }
                                        )
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.onAccent,
                                    checkedTrackColor = colors.accent
                                )
                            )
                        }
                    }
                }
            }

            if (hint.isNotEmpty()) {
                Label(hint, 12, colors.accent, bold = true, mod = Modifier.padding(horizontal = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
        }

        // Inline save/conflict/storage banner keeping draft intact.
        EditorFeedbackBanner(
            controller = controller,
            colors = colors,
            onReload = { controller.reloadHomeDraftFromSaved() },
            onRetry = { controller.saveHomeDraft(onClose) }
        )

        // Sticky bottom action bar.
        HorizontalDivider(color = colors.border)
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.sheetSurface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    if (!controller.saving) {
                        controller.discardHomeEdit()
                        onClose()
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).testTag(ThemeTags.CANCEL_EDITOR_BTN)
            ) {
                Text("取消")
            }
            Button(
                onClick = { controller.saveHomeDraft(onClose) },
                enabled = controller.canWrite,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1.4f).testTag(ThemeTags.SAVE_HOME_BTN)
            ) {
                if (controller.saving) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = colors.onAccent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("保存首页", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun HomeWireframePreview(layout: List<Module>, colors: ResolvedColors) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.clip(CircleShape).background(colors.accent.copy(alpha = 0.20f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("推荐", color = colors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.clip(CircleShape).background(colors.text.copy(alpha = 0.08f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("排行榜", color = colors.dim, fontSize = 10.sp)
            }
            Spacer(Modifier.weight(1f))
            Label("实时结构预览", 11, colors.dim)
        }
        layout.filter { it.visible }.forEach { mod ->
            val h = when (mod.size) {
                ModuleSize.S -> 24.dp
                ModuleSize.M -> 36.dp
                ModuleSize.L -> 50.dp
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(h)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when (mod.id) {
                            "recommendations" -> colors.accent.copy(alpha = 0.16f)
                            "playlists" -> colors.surface.copy(alpha = 0.85f)
                            else -> colors.text.copy(alpha = 0.08f)
                        }
                    )
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(ThemeLabels.moduleName(mod.id, true), 11, colors.text, bold = true, mod = Modifier.weight(1f))
                    Label(mod.size.name, 10, colors.accent, bold = true)
                }
            }
        }
    }
}

@Composable
fun PlayerLayoutEditor(
    controller: ThemeController,
    currentSong: Song,
    playing: Boolean,
    onClose: () -> Unit
) {
    val tokens = luma
    val uiColors = tokens.global
    val draft = controller.playerDraft ?: controller.activeProfile
    val isBuiltIn = ThemePresets.isBuiltIn(draft.id)
    var editorTab by remember { mutableIntStateOf(0) }
    var previewMotion by remember { mutableStateOf(playing) }

    val previewPalette = remember(draft.basePalette, draft.colorMode, controller.latestArtworkPixels, controller.latestArtworkKey) {
        val pixels = if (draft.colorMode == ColorMode.FIXED) null else controller.latestArtworkPixels
        ResolvedColors.from(PaletteResolver.resolvePalette(draft, controller.latestArtworkKey, pixels).player)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag(ThemeTags.PLAYER_EDITOR)
    ) {
        val sideBySide = maxWidth >= 600.dp && maxHeight < 580.dp
        val previewHeight = when {
            sideBySide -> (maxHeight - 90.dp).coerceIn(158.dp, 280.dp)
            maxHeight < 580.dp -> 158.dp
            else -> 238.dp
        }
        val scrollPreview = !sideBySide && maxHeight < 480.dp
        val preview: @Composable () -> Unit = {
            PlayerLivePreview(
                draft = draft,
                colors = previewPalette,
                song = currentSong,
                animate = previewMotion && draft.style.effectIntensity > 0.01f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(previewHeight)
            )
        }

        val header: @Composable () -> Unit = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Glyph(icons.ArrowBackIosNew, "返回", 20, uiColors.text) {
                    if (!controller.saving) {
                        controller.discardPlayerEdit()
                        onClose()
                    }
                }
                Column(Modifier.weight(1f)) {
                    Label("播放页 · 当前主题", 18, uiColors.text, bold = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Label(draft.name, 12, uiColors.accent, bold = true)
                        if (isBuiltIn) {
                            Icon(Icons.Rounded.Lock, "内置名称固定", Modifier.size(12.dp), tint = uiColors.dim)
                            Label("内置主题", 11, uiColors.dim)
                        }
                    }
                }
                Glyph(
                    if (previewMotion) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (previewMotion) "暂停预览动效" else "播放预览动效",
                    20,
                    uiColors.accent
                ) { previewMotion = !previewMotion }
            }

            if (!scrollPreview) preview()
        }

        val controls: @Composable ColumnScope.() -> Unit = {
            Spacer(Modifier.height(10.dp))
            // 3-tab editor selector: Layout / Color / Mix-and-match.
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(uiColors.card)
                    .border(1.dp, uiColors.border, CircleShape)
                    .padding(3.dp)
            ) {
                listOf("布局排序", "取色模式", "风格混搭").forEachIndexed { i, title ->
                    val sel = i == editorTab
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(if (sel) uiColors.accent else Color.Transparent)
                            .clickable { editorTab = i }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            title,
                            color = if (sel) uiColors.onAccent else uiColors.dim,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (scrollPreview) preview()
                if (!isBuiltIn) {
                    val trimmed = draft.name.trim()
                    val nameError = when {
                        trimmed.isEmpty() -> "名称不能为空"
                        trimmed.length > 48 -> "最多 48 个字符"
                        controller.themes.any { it.id != draft.id && it.name.equals(trimmed, ignoreCase = true) } -> "已有同名主题"
                        else -> ""
                    }
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { controller.updatePlayerDraft(draft.copy(name = it.take(48))) },
                        label = { Text("副本名称") },
                        singleLine = true,
                        isError = nameError.isNotEmpty(),
                        supportingText = if (nameError.isNotEmpty()) {
                            { Text(nameError) }
                        } else null,
                        colors = themedTextFieldColors(uiColors),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                when (editorTab) {
                    0 -> {
                        Label("拖动右侧手柄或点上下箭头调整播放页顺序（播放控制始终可达）", 12, uiColors.dim, lines = 2)
                        ReorderableModules(draft.playerLayout, 10.dp, {
                            controller.updatePlayerDraft(draft.copy(playerLayout = it))
                        }) { index, mod, isDragging, row, handle ->
                            val scale by animateFloatAsState(if (isDragging) 1.03f else 1f, tween(140), label = "playerDragScale")
                            val shape = RoundedCornerShape(18.dp)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .then(row)
                                    .graphicsLayer { scaleX = scale; scaleY = scale }
                                    .testTag(ThemeTags.playerModule(mod.id))
                                    .clip(shape)
                                    .background(uiColors.cardStrong)
                                    .border(1.dp, if (isDragging) uiColors.accent else uiColors.border, shape)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(26.dp).clip(CircleShape).background(uiColors.accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Label("${index + 1}", 12, uiColors.accent, bold = true)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Label(ThemeLabels.moduleName(mod.id, home = false), 15, uiColors.text, bold = true)
                                        Label(ThemeLabels.moduleDesc(mod.id, home = false), 11, uiColors.dim)
                                    }
                                    Glyph(
                                        Icons.Rounded.ArrowUpward,
                                        "上移${ThemeLabels.moduleName(mod.id, false)}",
                                        18,
                                        if (index > 0) uiColors.text else uiColors.dim.copy(alpha = 0.35f)
                                    ) {
                                        if (index > 0) controller.updatePlayerDraft(
                                            draft.copy(playerLayout = draft.playerLayout.swapped(index, index - 1))
                                        )
                                    }
                                    Glyph(
                                        Icons.Rounded.ArrowDownward,
                                        "下移${ThemeLabels.moduleName(mod.id, false)}",
                                        18,
                                        if (index < draft.playerLayout.lastIndex) uiColors.text else uiColors.dim.copy(alpha = 0.35f)
                                    ) {
                                        if (index < draft.playerLayout.lastIndex) controller.updatePlayerDraft(
                                            draft.copy(playerLayout = draft.playerLayout.swapped(index, index + 1))
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        "拖动排序${ThemeLabels.moduleName(mod.id, false)}",
                                        tint = uiColors.dim,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .then(handle)
                                    )
                                }
                                if (mod.id == "artwork") {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Label("封面尺寸", 12, uiColors.dim, bold = true)
                                        SizeSelector(
                                            selected = mod.size,
                                            colors = uiColors,
                                            onSelect = { newSize ->
                                                controller.updatePlayerDraft(
                                                    draft.copy(playerLayout = draft.playerLayout.map {
                                                        if (it.id == "artwork") it.copy(size = newSize) else it
                                                    })
                                                )
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Label("取色模式随当前主题独立保存", 12, uiColors.dim)
                        ColorMode.entries.forEach { mode ->
                            val sel = draft.colorMode == mode
                            val shape = RoundedCornerShape(18.dp)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .testTag(ThemeTags.colorModeChip(mode))
                                    .clip(shape)
                                    .background(if (sel) uiColors.cardStrong else uiColors.card)
                                    .border(if (sel) 1.5.dp else 1.dp, if (sel) uiColors.accent else uiColors.border, shape)
                                    .clickable { controller.updatePlayerDraft(draft.copy(colorMode = mode)) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Label(ThemeLabels.colorModeName(mode), 15, if (sel) uiColors.accent else uiColors.text, bold = true)
                                    Spacer(Modifier.height(2.dp))
                                    Label(ThemeLabels.colorModeDesc(mode), 12, uiColors.dim, lines = 2)
                                }
                                if (sel) {
                                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = uiColors.accent)
                                }
                            }
                        }
                        // Palette base swatch overview.
                        val bp = ResolvedColors.from(draft.basePalette)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(uiColors.card)
                                .border(1.dp, uiColors.border, RoundedCornerShape(16.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf("背景" to bp.background, "表面" to bp.surface, "文字" to bp.text, "强调" to bp.accent).forEach { (label, c) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(1.dp, uiColors.border, CircleShape)
                                    )
                                    Label(label, 11, uiColors.dim)
                                }
                            }
                        }
                    }

                    else -> {
                        StyleMixRow("背景氛围", "background", draft.style.backgroundId, uiColors) { id ->
                            controller.updatePlayerDraft(draft.copy(style = draft.style.copy(backgroundId = id)))
                        }
                        StyleMixRow("封面形态", "cover", draft.style.coverId, uiColors) { id ->
                            controller.updatePlayerDraft(draft.copy(style = draft.style.copy(coverId = id)))
                        }
                        StyleMixRow("控件风格", "control", draft.style.controlId, uiColors) { id ->
                            controller.updatePlayerDraft(draft.copy(style = draft.style.copy(controlId = id)))
                        }
                        StyleMixRow("装饰特效", "effect", draft.style.effectId, uiColors) { id ->
                            controller.updatePlayerDraft(draft.copy(style = draft.style.copy(effectId = id)))
                        }

                        val pct = (draft.style.effectIntensity * 100).roundToInt()
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(uiColors.card)
                                .border(1.dp, uiColors.border, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Label("特效强度", 14, uiColors.text, bold = true, mod = Modifier.weight(1f))
                                Label(if (pct == 0) "已关闭" else "$pct%", 13, uiColors.accent, bold = true)
                            }
                            Slider(
                                value = draft.style.effectIntensity,
                                onValueChange = { v ->
                                    controller.updatePlayerDraft(draft.copy(style = draft.style.copy(effectIntensity = v.coerceIn(0f, 1f))))
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = uiColors.accent, activeTrackColor = uiColors.accent)
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Label("动效速度", 14, uiColors.text, bold = true, mod = Modifier.weight(1f))
                                Label("${"%.2f".format(draft.style.motionSpeed)}×", 13, uiColors.accent, bold = true)
                            }
                            Slider(
                                value = draft.style.motionSpeed,
                                onValueChange = { v ->
                                    controller.updatePlayerDraft(draft.copy(style = draft.style.copy(motionSpeed = v.coerceIn(0.5f, 2f))))
                                },
                                valueRange = 0.5f..2f,
                                colors = SliderDefaults.colors(thumbColor = uiColors.accent, activeTrackColor = uiColors.accent)
                            )
                            Label("均为装饰动效，暂停或离开播放页时自动停止。", 11, uiColors.dim)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
            }

            EditorFeedbackBanner(
                controller = controller,
                colors = uiColors,
                onReload = { controller.reloadPlayerDraftFromSaved() },
                onRetry = { controller.savePlayerDraft(onClose) }
            )

            // Sticky action footer: Cancel / Save As Copy / Save Theme.
            HorizontalDivider(color = uiColors.border)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(uiColors.sheetSurface)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        if (!controller.saving) {
                            controller.discardPlayerEdit()
                            onClose()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.testTag(ThemeTags.CANCEL_EDITOR_BTN)
                ) {
                    Text("取消", fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { controller.openSaveAs(draft, controller.playerEditRevision) },
                    enabled = controller.canWrite,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("另存副本", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { controller.savePlayerDraft(onClose) },
                    enabled = controller.canWrite,
                    colors = ButtonDefaults.buttonColors(containerColor = uiColors.accent, contentColor = uiColors.onAccent),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1.1f).testTag(ThemeTags.SAVE_PLAYER_BTN)
                ) {
                    if (controller.saving) {
                        CircularProgressIndicator(Modifier.size(15.dp), color = uiColors.onAccent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("保存", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (sideBySide) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.42f).verticalScroll(rememberScrollState())) { header() }
                Column(Modifier.weight(0.58f), content = controls)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                header()
                controls()
            }
        }
    }
}

@Composable
private fun PlayerLivePreview(
    draft: ThemeProfile,
    colors: ResolvedColors,
    song: Song,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .border(1.dp, colors.border, shape)
    ) {
        val coverLimit = (maxHeight - 70.dp - with(LocalDensity.current) { 34.sp.toDp() }).coerceAtLeast(28.dp)
        ThemeBackground(
            backgroundId = draft.style.backgroundId,
            colors = colors,
            moving = animate,
            speed = draft.style.motionSpeed,
            intensity = draft.style.effectIntensity,
            modifier = Modifier.fillMaxSize()
        )
        ThemeEffectOverlay(
            effectId = draft.style.effectId,
            colors = colors,
            intensity = draft.style.effectIntensity,
            speed = draft.style.motionSpeed,
            playing = animate,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            draft.playerLayout.forEach { mod ->
                when (mod.id) {
                    "artwork" -> {
                        val side = when (mod.size) {
                            ModuleSize.S -> 68.dp
                            ModuleSize.M -> 92.dp
                            ModuleSize.L -> 112.dp
                        }
                        ThemeArtwork(
                            coverId = draft.style.coverId,
                            song = song,
                            colors = colors,
                            size = minOf(side, coverLimit),
                            playing = animate,
                            speed = draft.style.motionSpeed
                        )
                    }
                    "metadata" -> Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.title,
                                color = colors.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                song.artist,
                                color = colors.dim,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Rounded.Favorite, null, Modifier.size(16.dp), tint = HeartRed)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(16.dp), tint = colors.text)
                    }
                    "transport" -> Column(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(if (draft.style.controlId == "vinyl") RoundedCornerShape(1.dp) else CircleShape)
                                .background(colors.text.copy(alpha = 0.22f))
                        ) {
                            Box(Modifier.fillMaxWidth(0.42f).height(4.dp).background(colors.accent))
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = if (draft.style.controlId == "sakura") 0.14f else 0.90f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (animate) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    null,
                                    Modifier.size(17.dp),
                                    tint = if (draft.style.controlId == "sakura") colors.text else colors.onAccent
                                )
                            }
                        }
                    }
                }
            }
        }
        // Subtle corner badge.
        Text(
            "实时预览",
            color = colors.text.copy(alpha = 0.72f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(CircleShape)
                .background(colors.background.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun StyleMixRow(
    title: String,
    slot: String,
    selectedId: String,
    colors: ResolvedColors,
    onSelect: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Label(title, 13, colors.text, bold = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeLabels.installedIds.forEach { id ->
                val sel = selectedId == id
                val bg by animateColorAsState(
                    if (sel) colors.accent else colors.text.copy(alpha = 0.07f),
                    tween(180),
                    label = "mixChip"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .testTag(ThemeTags.styleChip(slot, id))
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .clickable { onSelect(id) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        ThemeLabels.presetName(id),
                        color = if (sel) colors.onAccent else colors.text,
                        fontSize = 12.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SizeSelector(
    selected: ModuleSize,
    colors: ResolvedColors,
    onSelect: (ModuleSize) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(colors.text.copy(alpha = 0.07f))
            .padding(3.dp)
    ) {
        ModuleSize.entries.forEach { sz ->
            val sel = sz == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (sel) colors.accent else Color.Transparent)
                    .clickable { onSelect(sz) }
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    ThemeLabels.sizeLabel(sz),
                    color = if (sel) colors.onAccent else colors.dim,
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun EditorFeedbackBanner(
    controller: ThemeController,
    colors: ResolvedColors,
    onReload: () -> Unit,
    onRetry: () -> Unit
) {
    val err = controller.actionError ?: controller.loadError ?: return
    val isConflict = err == ThemeError.CONFLICT
    val isStorage = err == ThemeError.STORAGE
    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        ThemeErrorBanner(
            message = controller.actionMessage.ifBlank { ThemeLabels.errorMessage(err, isRead = controller.loadError != null) },
            colors = colors,
            actionLabel = when {
                isConflict -> "重新载入"
                isStorage && controller.loadError == null -> "重试保存"
                isStorage -> "重试读取"
                else -> null
            },
            actionTag = if (isConflict) ThemeTags.RELOAD_CONFLICT_BTN else ThemeTags.RETRY_LOAD_BTN,
            onAction = when {
                isConflict -> onReload
                isStorage && controller.loadError == null -> onRetry
                isStorage -> ({ controller.retryLoad() })
                else -> null
            }
        )
    }
}

@Composable
fun SaveAsThemeDialog(controller: ThemeController, onSaved: () -> Unit = {}) {
    if (!controller.saveAsOpen) return
    val colors = luma.global
    val source = controller.saveAsSource ?: controller.activeProfile
    var name by remember(source.id, controller.saveAsOpen) { mutableStateOf("${source.name} 副本") }
    AlertDialog(
        onDismissRequest = { if (!controller.saving) controller.closeSaveAs() },
        containerColor = colors.sheetSurface,
        titleContentColor = colors.text,
        textContentColor = colors.dim,
        title = { Text("另存为新主题") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将复制当前播放页外观与布局为独立副本并立即切换，首页布局保持共用。", fontSize = 13.sp)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(48) },
                    singleLine = true,
                    label = { Text("主题名称") },
                    isError = controller.saveAsError.isNotEmpty(),
                    supportingText = {
                        Text(
                            if (controller.saveAsError.isNotEmpty()) controller.saveAsError
                            else "${name.trim().length} / 48 字符"
                        )
                    },
                    colors = themedTextFieldColors(colors),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !controller.saving, onClick = { controller.closeSaveAs() }) {
                Text("取消")
            }
        },
        confirmButton = {
            TextButton(
                enabled = !controller.saving && controller.canWrite,
                onClick = { controller.confirmSaveAs(name, onSaved) }
            ) {
                Text(if (controller.saving) "保存中…" else "保存并切换", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun themedTextFieldColors(colors: ResolvedColors) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = colors.text,
    unfocusedTextColor = colors.text,
    focusedBorderColor = colors.accent,
    unfocusedBorderColor = colors.border,
    focusedLabelColor = colors.accent,
    unfocusedLabelColor = colors.dim,
    focusedPlaceholderColor = colors.dim,
    unfocusedPlaceholderColor = colors.dim,
    cursorColor = colors.accent,
    focusedTrailingIconColor = colors.accent,
    unfocusedTrailingIconColor = colors.dim,
    focusedContainerColor = colors.card.copy(alpha = 0.45f),
    unfocusedContainerColor = colors.card.copy(alpha = 0.30f)
)

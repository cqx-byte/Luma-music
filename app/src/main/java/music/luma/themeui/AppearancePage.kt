package music.luma.themeui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import music.luma.Glyph
import music.luma.Label
import music.luma.Top
import music.luma.icons
import music.luma.theme.ThemeError
import music.luma.theme.ThemePresets
import music.luma.theme.ThemeProfile

@Composable
fun AppearancePage(
    controller: ThemeController,
    onOpenHomeEditor: () -> Unit,
    onOpenPlayerEditor: () -> Unit
) {
    val tokens = luma
    val colors = tokens.global
    val active = controller.activeProfile
    val builtIns = controller.themes.filter { ThemePresets.isBuiltIn(it.id) }
    val customs = controller.themes.filter { !ThemePresets.isBuiltIn(it.id) }
    var confirmReset by remember { mutableStateOf<ThemeProfile?>(null) }
    var confirmDelete by remember { mutableStateOf<ThemeProfile?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag(ThemeTags.APPEARANCE_PAGE),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 52.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Top("外观与主题")
            Spacer(Modifier.height(4.dp))
            Label(
                "首批开放 3 套精选主题，支持自由混搭与布局编辑。其余 5 套主题（魔方、霓虹、星河、磁带、液态玻璃）将在后续更新开放。",
                13,
                colors.dim,
                lines = 4,
                mod = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (controller.isLoading) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        color = colors.accent,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Label("正在读取已保存的主题配置…当前暂以默认外观展示", 13, colors.dim, lines = 2)
                }
            }
        }

        controller.loadError?.let { err ->
            item {
                ThemeErrorBanner(
                    message = ThemeLabels.errorMessage(err, isRead = true),
                    colors = colors,
                    actionLabel = if (err == ThemeError.STORAGE) "重试读取" else null,
                    actionTag = ThemeTags.RETRY_LOAD_BTN,
                    onAction = { controller.retryLoad() }
                )
            }
        }

        if (controller.loadError == null && controller.actionError != null) {
            item {
                ThemeErrorBanner(
                    message = controller.actionMessage.ifBlank { ThemeLabels.errorMessage(controller.actionError!!) },
                    colors = colors,
                    actionLabel = "知道了",
                    actionTag = "dismiss_theme_error",
                    onAction = { controller.clearActionError() }
                )
            }
        }

        // Active theme hero preview card with direct actions.
        item {
            val isBuiltIn = ThemePresets.isBuiltIn(active.id)
            val cardShape = RoundedCornerShape(24.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(colors.cardStrong)
                    .border(1.dp, colors.border, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Label("当前使用", 12, colors.accent, bold = true)
                            PillTag(
                                if (isBuiltIn) ThemeLabels.presetBadge(active.id) else "副本",
                                colors
                            )
                            PillTag(ThemeLabels.colorModeName(active.colorMode), colors)
                        }
                        Spacer(Modifier.height(4.dp))
                        Label(active.name, 22, colors.text, bold = true)
                    }
                    if (controller.saving) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = colors.accent, strokeWidth = 2.dp)
                    }
                }

                ThemeCardPreview(
                    backgroundId = active.style.backgroundId,
                    coverId = active.style.coverId,
                    controlId = active.style.controlId,
                    colors = tokens.player,
                    modifier = Modifier.fillMaxWidth().height(92.dp)
                )

                val mixSummary = buildMixSummary(active)
                Label(mixSummary, 12, colors.dim, lines = 2)

                // Primary DIY editor entry buttons.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EditorShortcutCard(
                        icon = Icons.Rounded.Tune,
                        title = "编辑播放页",
                        subtitle = "当前主题",
                        enabled = controller.canWrite,
                        colors = colors,
                        modifier = Modifier.weight(1f).testTag(ThemeTags.EDIT_PLAYER_BTN),
                        onClick = onOpenPlayerEditor
                    )
                    EditorShortcutCard(
                        icon = Icons.Rounded.DashboardCustomize,
                        title = "编辑首页",
                        subtitle = "所有主题共用",
                        enabled = controller.canWrite,
                        colors = colors,
                        modifier = Modifier.weight(1f).testTag(ThemeTags.EDIT_HOME_BTN),
                        onClick = onOpenHomeEditor
                    )
                }

                // Secondary actions: Save As & Reset/Delete.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { controller.openSaveAs(active, controller.savedState?.revision) },
                        enabled = controller.canWrite,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag(ThemeTags.SAVE_AS_BTN),
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存副本", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isBuiltIn) {
                        OutlinedButton(
                            onClick = { confirmReset = active },
                            enabled = controller.canWrite,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).testTag(ThemeTags.RESET_THEME_BTN),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Restore, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("恢复默认", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { confirmDelete = active },
                            enabled = controller.canWrite,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).testTag(ThemeTags.DELETE_THEME_BTN),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("删除副本", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Built-in theme presets.
        item {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = colors.accent)
                Label("内置主题", 18, colors.text, bold = true)
            }
        }
        items(builtIns, key = { it.id }) { profile ->
            ThemeChoiceCard(
                profile = profile,
                selected = profile.id == active.id,
                enabled = controller.canWrite,
                isBuiltIn = true,
                colors = colors,
                onSelect = { controller.selectTheme(profile.id) },
                onEdit = { controller.selectTheme(profile.id, onOpenPlayerEditor) }
            )
        }

        // Custom saved copies.
        item {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("我的主题副本", 18, colors.text, bold = true, mod = Modifier.weight(1f))
                Label("${customs.size}", 13, colors.dim, bold = true)
            }
        }
        if (customs.isEmpty()) {
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                        .padding(18.dp)
                ) {
                    Label(
                        "还没有保存过副本。点击「编辑播放页」混搭背景、封面与特效，再点「保存副本」即可留存。",
                        13,
                        colors.dim,
                        lines = 3
                    )
                }
            }
        } else {
            items(customs, key = { it.id }) { profile ->
                ThemeChoiceCard(
                    profile = profile,
                    selected = profile.id == active.id,
                    enabled = controller.canWrite,
                    isBuiltIn = false,
                    colors = colors,
                    onSelect = { controller.selectTheme(profile.id) },
                    onEdit = { controller.selectTheme(profile.id, onOpenPlayerEditor) },
                    onDelete = { confirmDelete = profile }
                )
            }
        }

        // Layout summary footer card.
        item {
            Spacer(Modifier.height(4.dp))
            val homeOrder = controller.homeLayout.joinToString(" → ") {
                val mark = if (it.visible) "" else "(隐藏)"
                "${ThemeLabels.moduleName(it.id, true)}$mark"
            }
            val playerOrder = active.playerLayout.joinToString(" → ") {
                val suffix = if (it.id == "artwork") "(${it.size.name})" else ""
                "${ThemeLabels.moduleName(it.id, false)}$suffix"
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ViewAgenda, null, Modifier.size(16.dp), tint = colors.dim)
                    Label("当前布局概览", 14, colors.text, bold = true)
                }
                Label("首页（共用）：$homeOrder", 12, colors.dim, lines = 2)
                Label("播放页（${active.name}）：$playerOrder", 12, colors.dim, lines = 2)
            }
        }
    }

    confirmReset?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmReset = null },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("恢复「${target.name}」默认设置？") },
            text = { Text("这将还原该内置主题的配色、混搭样式和播放页布局。所有主题共用的首页布局与你的主题副本不会受到影响。") },
            dismissButton = {
                TextButton(onClick = { confirmReset = null }) { Text("取消") }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    confirmReset = null
                    controller.resetTheme(id)
                }) { Text("恢复默认") }
            }
        )
    }

    confirmDelete?.let { target ->
        val fallback = ThemeLabels.presetName(target.basePresetId)
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("删除副本「${target.name}」？") },
            text = {
                Text(
                    if (target.id == active.id) "删除后将自动切回基础主题「$fallback」，共享首页布局保留。"
                    else "此副本将被移除，其他主题不受影响。"
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    confirmDelete = null
                    controller.deleteCustom(id)
                }) { Text("删除") }
            }
        )
    }
}

private fun buildMixSummary(p: ThemeProfile): String {
    val s = p.style
    val eff = if (s.effectIntensity <= 0.01f) "特效已关" else "特效 ${(s.effectIntensity * 100).toInt()}%"
    val spd = "速度 ${"%.1f".format(s.motionSpeed)}×"
    return "背景:${ThemeLabels.presetName(s.backgroundId)} · 封面:${ThemeLabels.presetName(s.coverId)} · 控件:${ThemeLabels.presetName(s.controlId)} · $eff · $spd"
}

@Composable
private fun PillTag(text: String, colors: ResolvedColors) {
    Text(
        text = text,
        color = colors.dim,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.text.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
private fun EditorShortcutCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    colors: ResolvedColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.accent.copy(alpha = if (enabled) 0.14f else 0.06f))
            .border(1.dp, colors.accent.copy(alpha = if (enabled) 0.30f else 0.12f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (enabled) colors.accent else colors.dim)
        Column(Modifier.weight(1f)) {
            Label(title, 13, if (enabled) colors.text else colors.dim, bold = true)
            Label(subtitle, 11, colors.dim)
        }
    }
}

@Composable
private fun ThemeChoiceCard(
    profile: ThemeProfile,
    selected: Boolean,
    enabled: Boolean,
    isBuiltIn: Boolean,
    colors: ResolvedColors,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val previewColors = remember(profile.basePalette) { ResolvedColors.from(profile.basePalette) }
    val borderColor by animateColorAsState(
        if (selected) colors.accent else colors.border,
        tween(240),
        label = "themeCardBorder"
    )
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(ThemeTags.themeCard(profile.id))
            .clip(shape)
            .background(if (selected) colors.cardStrong else colors.card)
            .border(if (selected) 1.6.dp else 1.dp, borderColor, shape)
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ThemeCardPreview(
            backgroundId = profile.style.backgroundId,
            coverId = profile.style.coverId,
            controlId = profile.style.controlId,
            colors = previewColors,
            modifier = Modifier.fillMaxWidth().height(72.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(profile.name, 16, if (selected) colors.accent else colors.text, bold = true)
                    if (selected) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            "当前主题",
                            Modifier.size(16.dp),
                            tint = colors.accent
                        )
                    }
                    PillTag(
                        if (isBuiltIn) ThemeLabels.presetBadge(profile.id) else "基于${ThemeLabels.presetName(profile.basePresetId)}",
                        colors
                    )
                }
                Spacer(Modifier.height(2.dp))
                Label(
                    if (isBuiltIn) ThemeLabels.presetTagline(profile.id)
                    else "${ThemeLabels.colorModeName(profile.colorMode)} · 封面:${ThemeLabels.presetName(profile.style.coverId)}",
                    12,
                    colors.dim,
                    lines = 1
                )
            }
            if (onDelete != null) {
                Glyph(Icons.Rounded.DeleteOutline, "删除副本", 20, colors.dim) {
                    if (enabled) onDelete()
                }
            }
            Glyph(Icons.Rounded.Tune, "编辑${profile.name}", 20, if (selected) colors.accent else colors.dim) {
                if (enabled) onEdit()
            }
        }
    }
}

@Composable
fun ThemeErrorBanner(
    message: String,
    colors: ResolvedColors,
    actionLabel: String? = null,
    actionTag: String = "",
    onAction: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(ThemeTags.ERROR_BANNER)
            .clip(shape)
            .background(colors.accent.copy(alpha = 0.14f))
            .border(1.dp, colors.accent.copy(alpha = 0.36f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(20.dp), tint = colors.accent)
        Label(message, 13, colors.text, lines = 3, mod = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                modifier = if (actionTag.isNotEmpty()) Modifier.testTag(actionTag) else Modifier,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(actionLabel, color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

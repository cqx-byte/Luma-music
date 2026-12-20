package music.luma

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import music.luma.Playback as P
import music.luma.themeui.luma
import music.luma.themeui.themeGlass
import music.luma.themeui.themedTextFieldColors

@Composable
fun Sheets(bg: Backdrop) {
    val u = ui
    val tokens = luma
    val colors = tokens.global
    val s = u.selected
    val p = P.player
    val name = u.sheet
    val close = { u.sheet = "" }
    val c = u.context
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) u.scope.launch(Dispatchers.IO) {
            runCatching {
                val raw = c.contentResolver.openInputStream(uri)!!.bufferedReader().use {
                    val buf = CharArray(300001)
                    var count = 0
                    while (count < buf.size) {
                        val read = it.read(buf, count, buf.size - count)
                        if (read < 0) break
                        count += read
                    }
                    require(count < buf.size)
                    String(buf, 0, count)
                }
                require(lyrics(raw).isNotEmpty())
                u.library.save(Entry("歌词", s.id, raw))
                c.notice("已导入歌词")
            }.onFailure { c.notice("请使用带时间标签的 LRC 文件") }
            withContext(Dispatchers.Main) { close() }
        }
    }
    Box(Modifier.fillMaxSize().imePadding()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (colors.isDark) 0.56f else 0.38f))
                .clickable(onClick = close)
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .heightIn(max = 480.dp)
                .themeGlass(bg, tokens.style.controlId, colors, RoundedCornerShape(30.dp), strong = true)
                .background(colors.sheetSurface.copy(alpha = if (colors.isDark) 0.86f else 0.90f), RoundedCornerShape(30.dp))
                .padding(horizontal = 23.dp, vertical = 13.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(if (name == "更多") s.title else name, 19, colors.text, bold = true, mod = Modifier.weight(1f))
                Glyph(icons.Close, "关闭", 22, colors.dim, close)
            }
            if (name == "播放队列") {
                val snapshot by P.coverFlow.state.collectAsState()
                val currentIndex = snapshot.currentIndex?.takeIf { P.queue.getOrNull(it) == P.current }
                    ?: p?.currentMediaItemIndex?.takeIf { P.queue.getOrNull(it) == P.current }
                    ?: P.queue.indexOf(P.current)
                LazyColumn {
                    itemsIndexed(P.queue) { i, item ->
                        val isCurrent = i == currentIndex
                        Menu(
                            item.title,
                            if (isCurrent) icons.GraphicEq else icons.PlayArrow,
                            item.artist,
                            iconColor = if (isCurrent) colors.accent else colors.dim,
                            selected = isCurrent
                        ) {
                            p?.seekToDefaultPosition(i)
                            if (p?.playbackState == Player.STATE_IDLE) p.prepare()
                            p?.play(); close()
                        }
                    }
                }
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                when (name) {
                    "更多" -> {
                        Menu(
                            if (u.liked(s)) "取消喜欢" else "喜欢",
                            if (u.liked(s)) icons.Favorite else icons.FavoriteBorder,
                            iconColor = if (u.liked(s)) HeartRed else colors.text
                        ) { u.like(s); close() }
                        Menu("添加到歌单", icons.PlaylistAdd) { u.sheet = "添加到歌单" }
                        Menu("导入 LRC 歌词", icons.Subtitles) { pick.launch(arrayOf("*/*")) }
                        if (s == P.current) Menu("音质与音频信息", icons.GraphicEq) { u.sheet = "音质" }
                        if (s.platform == "local") Menu("从本地曲库移除", icons.DeleteOutline) {
                            u.scope.launch { u.library.remove(LOCAL, s.id) }; close()
                        }
                    }
                    "添加到歌单" -> {
                        Menu("新建并添加", icons.Add) { u.sheet = "新建并添加" }
                        u.rows.map { it.shelf }.distinct().filter { it.startsWith("歌单/") }.forEach { h ->
                            Menu(h.substringAfter('/'), icons.QueueMusic) {
                                u.scope.launch { u.library.save(Entry(h, s.id, s.json)) }; close()
                            }
                        }
                    }
                    "昵称", "新建歌单", "新建并添加" -> {
                        // A null draft follows the initial preference load. Even an empty edit belongs to the user.
                        var draft by remember(name) { mutableStateOf<String?>(null) }
                        val input = draft ?: if (name == "昵称") u.pref("name", "Chinatsu") else ""
                        OutlinedTextField(
                            input,
                            { draft = it.take(32) },
                            Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = themedTextFieldColors(colors)
                        )
                        Menu("保存", icons.Check, iconColor = colors.accent) {
                            val v = input.trim()
                            if (v != "") {
                                if (name == "昵称") u.save("name", v)
                                else u.scope.launch {
                                    u.library.save(Entry("歌单/" + v, "", ""))
                                    if (name == "新建并添加") u.library.save(Entry("歌单/" + v, s.id, s.json))
                                }
                                close()
                            }
                        }
                    }
                    "删除歌单" -> Menu("确认删除「${u.heading.substringAfter('/')}」", icons.Delete, iconColor = HeartRed) {
                        val h = u.heading
                        u.scope.launch { u.library.clear(h) }; u.page = ""; close()
                    }
                    "音量" -> {
                        var volume by remember(p) { mutableFloatStateOf((p?.volume ?: 1f).coerceIn(0f, 1f)) }
                        DisposableEffect(p) {
                            if (p == null) return@DisposableEffect onDispose {}
                            volume = p.volume.coerceIn(0f, 1f)
                            val listener = object : Player.Listener {
                                override fun onVolumeChanged(v: Float) {
                                    volume = v.coerceIn(0f, 1f)
                                }
                            }
                            p.addListener(listener)
                            onDispose { p.removeListener(listener) }
                        }
                        Slider(
                            volume,
                            { next ->
                                val player = p ?: return@Slider
                                val clamped = next.coerceIn(0f, 1f)
                                volume = clamped
                                player.volume = clamped
                            },
                            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
                        )
                    }
                    "定时关闭" -> for (m in listOf(0, 10, 20, 30, 45, 60)) {
                        Menu(if (m == 0) "取消定时" else "$m 分钟", icons.Alarm) {
                            P.sleepUntil = if (m == 0) 0 else System.currentTimeMillis() + m * 60000L
                            close()
                        }
                    }
                    "默认音质", "音质" -> {
                        val global = name == "默认音质"
                        val current = P.current
                        val activeSource = P.active
                        val defaultQuality = u.pref("quality", P.preference)
                        val chosen = if (global) defaultQuality else {
                            activeSource.let { P.overrides[current.id] } ?: defaultQuality
                        }
                        if (!global) Label(P.format.ifBlank { "尚未读取音频信息" }, 14, colors.dim, lines = 3)
                        if (!global && !current.remote) Label("本地文件以原始音质播放", 15, colors.dim, mod = Modifier.padding(vertical = 20.dp))
                        else {
                            val available = if (global) qualities.keys.toList() else P.available(current)
                            for (q in listOf("auto") + available) {
                                Menu(
                                    qualities[q] ?: "自动",
                                    if (q == chosen) icons.CheckCircle else icons.RadioButtonUnchecked,
                                    when (q) { "128k" -> "128 kbps"; "320k" -> "320 kbps"; else -> "" },
                                    iconColor = if (q == chosen) colors.accent else colors.dim
                                ) {
                                    if (global) u.save("quality", q)
                                    else {
                                        P.overrides[current.id] = q
                                        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: u.position
                                        val index = p?.currentMediaItemIndex?.takeIf { P.queue.getOrNull(it) == current }
                                            ?: P.queue.indexOf(current)
                                        P.play(P.queue, current, pos, p?.playWhenReady == true, index)
                                    }
                                    close()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

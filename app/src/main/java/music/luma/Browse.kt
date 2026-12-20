package music.luma

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import music.luma.Playback as P
import music.luma.theme.ModuleSize
import music.luma.themeui.ThemeController
import music.luma.themeui.luma
import music.luma.themeui.themedTextFieldColors

val margins = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 139.dp)

@Composable
fun Options(names: List<String>, index: Int, select: (Int) -> Unit) {
    val colors = luma.global
    Row(
        Modifier
            .clip(CircleShape)
            .background(colors.card)
            .border(1.dp, colors.border, CircleShape)
            .padding(3.dp)
    ) {
        names.forEachIndexed { i, text ->
            val sel = i == index
            val pillBg = if (sel) {
                if (colors.isDark) colors.accent else Color.White
            } else Color.Transparent
            val pillText = if (sel) {
                if (colors.isDark) colors.onAccent else colors.accent
            } else colors.dim
            Label(
                text,
                13,
                pillText,
                true,
                Modifier
                    .clip(CircleShape)
                    .background(pillBg)
                    .clickable { select(i) }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
fun Track(
    s: Song,
    list: List<Song>,
    shelf: String = "",
    size: ModuleSize = ModuleSize.M
) {
    val u = ui
    val colors = luma.global
    val artSize = when (size) {
        ModuleSize.S -> 42.dp
        ModuleSize.M -> 49.dp
        ModuleSize.L -> 58.dp
    }
    val vPad = when (size) {
        ModuleSize.S -> 6.dp
        ModuleSize.M -> 10.dp
        ModuleSize.L -> 12.dp
    }
    val titleSize = when (size) {
        ModuleSize.S -> 14
        ModuleSize.M -> 16
        ModuleSize.L -> 17
    }
    val rowMod = if (size == ModuleSize.L) {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable { u.play(list, s) }
            .padding(horizontal = 12.dp, vertical = vPad)
    } else {
        Modifier
            .fillMaxWidth()
            .clickable { u.play(list, s) }
            .padding(vertical = vPad)
    }
    Row(rowMod, verticalAlignment = Alignment.CenterVertically) {
        Art(s, Modifier.size(artSize).clip(RoundedCornerShape(if (size == ModuleSize.L) 12.dp else 9.dp)))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Label(s.title, titleSize, if (P.current.id == s.id) colors.accent else colors.text, true)
            Spacer(Modifier.height(3.dp))
            Label(s.artist + if (s.album.isBlank()) "" else " · " + s.album, 13, colors.dim)
        }
        Label(clock(s.duration), 13, colors.dim, mod = Modifier.padding(start = 10.dp))
        if (shelf.startsWith("歌单/")) Glyph(icons.RemoveCircleOutline, "移出歌单", 20, colors.dim) {
            u.scope.launch { u.library.remove(shelf, s.id) }
        } else Glyph(icons.MoreVert, "更多", 19, colors.dim) { u.more(s) }
    }
}

@Composable
fun Discover(themeController: ThemeController? = null) {
    val u = ui
    val colors = luma.global
    var section by rememberSaveableInt()
    var seed by remember { mutableIntStateOf(java.time.LocalDate.now().dayOfYear) }
    // Parse the library once per Room snapshot, independent of theme animation frames.
    val history = remember(u.rows) { u.songs(HISTORY) }
    val favorites = remember(u.rows) { u.songs(LIKED) }
    val local = remember(u.rows) { u.songs(LOCAL) }
    val recommendations = remember(u.rows, seed, u.chart, P.capabilities) {
        val library = (local + history + favorites + demos +
            if (P.supports(u.chart.firstOrNull() ?: demos.first(), "musicUrl")) u.chart else emptyList()).distinctBy { it.id }
        val artists = (favorites + history.take(5)).mapTo(hashSetOf()) { it.artist }
        library.shuffled(kotlin.random.Random(seed)).sortedByDescending { it.artist in artists }
    }
    val daily = remember(recommendations, u.chart) {
        (recommendations.asSequence() + u.chart.asSequence()).distinctBy { it.id }.take(30).toList()
    }
    val playlists = remember(u.rows) {
        listOf(
            "日落公路 · 落日与远方" to demos.drop(1),
            "凌晨两点的合成器" to demos.drop(2),
            "海岸漫游 · 沉浸纯音" to demos.drop(3),
            "夜色来信" to demos.reversed()
        ) + u.rows.filter { it.shelf.startsWith("歌单/") && it.id.isNotEmpty() }
            .groupBy({ it.shelf.removePrefix("歌单/") }, { Song(it.json) }).toList()
    }
    val shuffledPlaylists = remember(playlists, seed) { playlists.shuffled(kotlin.random.Random(seed)) }
    val similar = history.firstOrNull() ?: P.current
    val next = remember(recommendations, similar) {
        recommendations.filter { it.id != similar.id }.sortedByDescending { it.artist == similar.artist }
    }

    val homeLayout = themeController?.homeLayout ?: music.luma.theme.ThemePresets.home
    val visibleModules = homeLayout.filter { it.visible }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = margins) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Options(listOf("推荐", "排行榜"), section) { section = it }
                Spacer(Modifier.weight(1f))
                if (section == 0 && themeController?.canWrite == true) {
                    Glyph(icons.Tune, "编辑首页布局", 20, colors.dim) {
                        u.openHomeEditor("")
                    }
                }
            }
            Spacer(Modifier.height(15.dp))
        }
        if (section == 1) {
            val ranked = u.chart.ifEmpty { history }
            item {
                Label(if (u.chart.isEmpty()) "最近热听" else "网易云音乐热歌榜", 24, colors.text, bold = true)
                Label(
                    if (u.chart.isEmpty()) "按你的最近播放顺序排列" else "热门单曲 · TOP ${ranked.size}",
                    13,
                    colors.dim,
                    mod = Modifier.padding(vertical = 10.dp)
                )
            }
            if (ranked.isEmpty() && u.chartError) {
                item { Label("播放一首歌，即可开始记录", 15, colors.dim) }
            }
            itemsIndexed(ranked) { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label((i + 1).toString().padStart(2, '0'), 15, if (i < 3) colors.accent else colors.dim, true, Modifier.width(34.dp))
                    Track(s, ranked)
                }
            }
        } else {
            visibleModules.forEachIndexed { idx, mod ->
                when (mod.id) {
                    "recommendations" -> item(key = "home_recommendations") {
                        val cardW = when (mod.size) {
                            ModuleSize.S -> 182.dp
                            ModuleSize.M -> 222.dp
                            ModuleSize.L -> 268.dp
                        }
                        val cardH = when (mod.size) {
                            ModuleSize.S -> 178.dp
                            ModuleSize.M -> 240.dp
                            ModuleSize.L -> 276.dp
                        }
                        Column(Modifier.testTag("discover_mod_recommendations")) {
                            val hello = when (LocalTime.now().hour) {
                                in 5..11 -> "早安"
                                in 12..17 -> "下午好"
                                else -> "晚上好"
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Label("$hello ${u.pref("name", "Chinatsu")}", 20, colors.text, bold = true, mod = Modifier.weight(1f, fill = false))
                                Label("  今日为你推荐", 16, colors.accent, true)
                            }
                            Spacer(Modifier.height(10.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                itemsIndexed(listOf("猜你喜欢" to recommendations, "每日${daily.size}首" to daily.reversed())) { i, (title, songs) ->
                                    val first = songs.first()
                                    Box(
                                        Modifier
                                            .size(cardW, cardH)
                                            .clip(RoundedCornerShape(23.dp))
                                            .border(1.dp, colors.border, RoundedCornerShape(23.dp))
                                            .clickable { u.open(title, songs) }
                                    ) {
                                        Art(first, Modifier.fillMaxSize())
                                        Box(
                                            Modifier.fillMaxSize().background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Black.copy(.62f), Color.Transparent, Color.Black.copy(.68f))
                                                )
                                            )
                                        )
                                        Column(Modifier.padding(17.dp)) {
                                            Label(title, if (mod.size == ModuleSize.S) 20 else 24, Color.White, bold = true)
                                            Label(if (i == 0) "按你的口味一直放" else "今天的新鲜旋律", 14, Color.White.copy(.77f))
                                        }
                                        Row(
                                            Modifier.align(Alignment.BottomCenter).padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Label(first.title, 16, Color.White, bold = true, mod = Modifier.weight(1f))
                                            Box(
                                                Modifier
                                                    .size(if (mod.size == ModuleSize.S) 38.dp else 45.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.White)
                                                    .clickable { u.play(songs, first) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(icons.PlayArrow, "播放", tint = Color.Black, modifier = Modifier.size(if (mod.size == ModuleSize.S) 24.dp else 29.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            if (idx < visibleModules.lastIndex) Spacer(Modifier.height(24.dp))
                        }
                    }

                    "playlists" -> item(key = "home_playlists") {
                        val artSide = when (mod.size) {
                            ModuleSize.S -> 102.dp
                            ModuleSize.M -> 125.dp
                            ModuleSize.L -> 154.dp
                        }
                        Column(Modifier.testTag("discover_mod_playlists")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Label("你的歌单补给站", 19, colors.text, bold = true, mod = Modifier.weight(1f))
                                Glyph(icons.Refresh, "换一批", 23, colors.dim) { seed++ }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(shuffledPlaylists) { (name, songs) ->
                                    Column(Modifier.width(artSide).clickable { u.open(name, songs) }) {
                                        Box {
                                            Art(songs.first(), Modifier.size(artSide).clip(RoundedCornerShape(13.dp)))
                                            Label(
                                                "▶  ${songs.size} 首",
                                                10,
                                                Color.White,
                                                bold = true,
                                                mod = Modifier
                                                    .padding(7.dp)
                                                    .background(Color.Black.copy(.55f), CircleShape)
                                                    .padding(6.dp, 3.dp)
                                            )
                                        }
                                        Label(name, if (mod.size == ModuleSize.S) 13 else 14, colors.text, bold = true, mod = Modifier.padding(top = 7.dp), lines = 2)
                                    }
                                }
                            }
                            if (idx < visibleModules.lastIndex) Spacer(Modifier.height(26.dp))
                        }
                    }

                    "similar" -> {
                        // Move as a module, but only compose rows that enter the viewport.
                        val shown = if (mod.size == ModuleSize.S) next.take(3) else next
                        item(key = "home_similar") {
                            Row(Modifier.fillMaxWidth().testTag("discover_mod_similar"), verticalAlignment = Alignment.CenterVertically) {
                                Label("听「${similar.title}」的人也听", 19, colors.text, bold = true, mod = Modifier.weight(1f))
                                Label("全部", 13, colors.dim, mod = Modifier.clickable { u.open("相似推荐", next) }.padding(6.dp))
                                Glyph(icons.Refresh, "换一批", 22, colors.dim) { seed++ }
                            }
                        }
                        items(shown, key = { "similar_${it.id}" }) { song -> Track(song, next, size = mod.size) }
                        if (idx < visibleModules.lastIndex) item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun rememberSaveableInt() = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

@Composable
fun SearchPage() {
    val u = ui
    val colors = luma.global
    val focus = LocalFocusManager.current
    val platforms = listOf("wy", "tx", "local")
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = margins) {
        item {
            Label("搜索", 28, colors.text, bold = true)
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                u.query,
                { u.query = it },
                Modifier.fillMaxWidth(),
                placeholder = { Text("歌曲、歌手、专辑") },
                singleLine = true,
                shape = CircleShape,
                colors = themedTextFieldColors(colors),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); u.find() }),
                trailingIcon = { Glyph(icons.Search, "搜索", color = colors.accent) { focus.clearFocus(); u.find() } }
            )
            Spacer(Modifier.height(16.dp))
            Options(listOf("网易云", "QQ 音乐", "本地"), platforms.indexOf(u.platform)) {
                if (!u.busy) { u.platform = platforms[it]; u.results = emptyList(); u.find() }
            }
            Spacer(Modifier.height(24.dp))
            if (u.busy) CircularProgressIndicator(color = colors.accent)
            else if (u.message != "") Label(u.message, 14, colors.dim, lines = 3)
        }
        if (!u.busy && u.results.isEmpty()) {
            val searched = u.rows.filter { it.shelf == "搜索" }
            if (searched.isNotEmpty()) item { Menu("搜索历史", icons.DeleteOutline) { u.scope.launch { u.library.clear("搜索") } } }
            items(searched.take(15)) { e ->
                Label(e.id, 16, colors.dim, mod = Modifier.fillMaxWidth().clickable { u.query = e.id; u.find() }.padding(vertical = 12.dp))
            }
        }
        items(u.results) { Track(it, u.results) }
    }
}

@Composable
fun Menu(
    title: String,
    icon: ImageVector = icons.ChevronRight,
    subtitle: String = "",
    iconColor: Color = Color.Unspecified,
    selected: Boolean? = null,
    action: () -> Unit
) {
    val colors = luma.global
    val resolvedIcon = if (iconColor == Color.Unspecified) colors.dim else iconColor
    val interaction = if (selected == null) Modifier.clickable(onClick = action)
        else Modifier.selectable(selected, onClick = action)
    Row(
        Modifier.fillMaxWidth().then(interaction).padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Label(title, 16, colors.text, bold = true, mod = Modifier.weight(1f))
        if (subtitle != "") Label(subtitle, 14, colors.dim, mod = Modifier.widthIn(max = 150.dp))
        Icon(icon, title, tint = resolvedIcon)
    }
}

@Composable
fun Top(title: String) {
    val u = ui
    val colors = luma.global
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(icons.ArrowBackIosNew, "返回", 20, colors.text) { u.back() }
        Label(title, 21, colors.text, bold = true)
    }
}

@Composable
fun CollectionPage() {
    val u = ui
    val colors = luma.global
    val h = u.heading
    val list = if (h.startsWith("歌单/") || h in listOf(LOCAL, LIKED, HISTORY)) u.songs(h) else u.collection
    LazyColumn(Modifier.fillMaxSize(), contentPadding = margins) {
        item {
            Top(h.removePrefix("歌单/"))
            if (list.isEmpty()) Label("还没有歌曲", 15, colors.dim, mod = Modifier.padding(18.dp))
            else Menu("播放全部 · ${list.size}", icons.PlayCircle) { u.play(list, list.first()) }
            if (h.startsWith("歌单/")) Menu("删除歌单", icons.DeleteOutline) { u.sheet = "删除歌单" }
        }
        items(list) { Track(it, list, h) }
    }
}

@Composable
fun Mine() {
    val u = ui
    val colors = luma.global
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        u.scope.launch(Dispatchers.IO) {
            var success = 0
            for (uri in uris) runCatching {
                u.context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val s = u.context.localSong(uri)
                u.library.save(Entry(LOCAL, s.id, s.json)); success++
            }
            if (uris.isNotEmpty()) u.context.notice("已导入 $success / ${uris.size} 首")
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = margins) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(u.pref("name", "Chinatsu"), 26, colors.text, bold = true, mod = Modifier.weight(1f))
                Glyph(icons.Settings, "设置", color = colors.text) { u.page = "设置" }
            }
            Spacer(Modifier.height(22.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(22.dp))
                    .clickable { u.open(LIKED, emptyList()) }
                    .padding(19.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icons.Favorite, null, Modifier.size(40.dp), tint = HeartRed)
                Spacer(Modifier.width(16.dp))
                Column {
                    Label(LIKED, 19, colors.text, bold = true)
                    Label("${u.songs(LIKED).size} 首歌曲", 13, colors.dim)
                }
            }
            Menu(HISTORY, icons.History) { u.open(HISTORY, emptyList()) }
            Menu("导入本地音乐", icons.FileOpen) { importer.launch(arrayOf("audio/*")) }
            Menu("音源管理", icons.CloudQueue, u.sourceLabel()) { u.page = "音源管理" }
            HorizontalDivider(color = colors.divider)
            Menu("新建歌单", icons.Add) { u.sheet = "新建歌单" }
        }
        items(u.rows.map { it.shelf }.distinct().filter { it.startsWith("歌单/") }) { h ->
            Menu(h.substringAfter('/'), icons.QueueMusic, u.songs(h).size.toString()) { u.open(h, emptyList()) }
        }
    }
}

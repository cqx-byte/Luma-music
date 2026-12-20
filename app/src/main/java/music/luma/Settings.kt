package music.luma

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import music.luma.Playback as P
import music.luma.themeui.ThemeLabels
import music.luma.themeui.ThemeTags
import music.luma.themeui.luma
import music.luma.themeui.themedTextFieldColors
import org.json.JSONObject

@Composable
fun SettingsPage() {
    val u = ui
    val colors = luma.global
    val themeController = u.themeController
    val activeTheme = themeController?.activeProfile
    val size = u.pref("font", "31").toIntOrNull()?.coerceIn(23, 40) ?: 31
    val offset = u.pref("offset", "0").toIntOrNull() ?: 0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = margins) {
        item {
            Top("设置")
            Spacer(Modifier.height(10.dp))
            // Prominent Appearance & Theme entry card.
            val cardShape = RoundedCornerShape(20.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .testTag(ThemeTags.SETTINGS_APPEARANCE)
                    .clip(cardShape)
                    .background(colors.cardStrong)
                    .border(1.dp, colors.accent.copy(alpha = 0.28f), cardShape)
                    .clickable { u.page = "外观与主题" }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icons.Palette, null, Modifier.size(26.dp), tint = colors.accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Label("外观与主题", 16, colors.text, bold = true)
                    val subtitle = if (activeTheme != null) {
                        "${activeTheme.name} · ${ThemeLabels.colorModeName(activeTheme.colorMode)}"
                    } else "樱花玻璃 · 流体极光 · 复古黑胶"
                    Label(subtitle, 12, colors.dim)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(end = 6.dp)) {
                    listOf(colors.accent, colors.surface, colors.text).forEach { swatch ->
                        Box(
                            Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(0.8.dp, colors.border, CircleShape)
                        )
                    }
                }
                Icon(icons.ChevronRight, "外观与主题", tint = colors.dim)
            }
            Spacer(Modifier.height(8.dp))
            Menu("昵称", subtitle = u.pref("name", "Chinatsu")) { u.sheet = "昵称" }
            Menu("音源管理", subtitle = u.sourceLabel()) { u.page = "音源管理" }
            Menu("默认音质", subtitle = qualities[u.pref("quality", P.preference)] ?: "自动") { u.sheet = "默认音质" }
            Label("自动模式在 Wi-Fi 下优先无损，计费网络优先 320 kbps。", 13, colors.dim, lines = 3)
            Spacer(Modifier.height(32.dp))
            Label("歌词", 21, colors.text, bold = true)
            Menu("显示翻译", if (u.pref("translate") == "off") icons.ToggleOff else icons.ToggleOn, iconColor = if (u.pref("translate") == "off") colors.dim else colors.accent) {
                u.save("translate", if (u.pref("translate") == "off") "on" else "off")
            }
            Label("字号 · $size sp", 15, colors.text)
            Slider(
                size.toFloat(),
                { v ->
                    val next = v.roundToInt().coerceIn(23, 40)
                    if (next != size) u.save("font", next.toString())
                },
                valueRange = 23f..40f,
                steps = 16,
                colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
            )
            Label("歌词提前 · $offset ms", 15, colors.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(icons.Remove, "延后", color = colors.text) { u.save("offset", (offset - 100).toString()) }
                TextButton(onClick = { u.save("offset", "0") }) { Text("重置", color = colors.accent) }
                Glyph(icons.Add, "提前", color = colors.text) { u.save("offset", (offset + 100).toString()) }
            }
            Spacer(Modifier.height(40.dp))
            Label("Luma Music   " + BuildConfig.VERSION_NAME, 13, colors.dim)
        }
    }
}

suspend fun Ui.activate(id: String, caps: String) {
    context.prefs.edit {
        it[stringPreferencesKey("active")] = id
        it[stringPreferencesKey("caps")] = caps
    }
}
fun JSONObject.sourceName() = optString("alias").ifBlank { optString("name").ifBlank { "自定义音源" } }
fun Ui.sourceLabel() = rows.find { it.shelf == "源" && it.id == P.active }?.let { JSONObject(it.json).sourceName() } ?: "未启用"

// Only commit the selection once this exact script has initialized successfully.
suspend fun Ui.switchSource(entry: Entry, init: suspend (String) -> JSONObject = { context.execute(it) as JSONObject }) {
    val caps = init(entry.id)
    if (caps.length() == 0 || caps.toString().length >= 30000) throw SourceFailure("没有可用平台")
    for (k in caps.keys()) caps.getJSONObject(k)
    if (caps.keys().asSequence().none { key ->
            val actions = caps.getJSONObject(key).optJSONArray("actions")
            actions != null && (0 until actions.length()).any { actions.optString(it) == "musicUrl" }
        }
    ) throw SourceFailure("此音源不支持播放")
    val data = JSONObject(entry.json).put("sources", caps).apply { remove("old") }
    library.save(entry.copy(json = data.toString()))
    activate(entry.id, caps.toString())
}

@Composable
fun Sources() {
    val u = ui
    val c = u.context
    val colors = luma.global
    var url by remember { mutableStateOf("") }
    var card by remember { mutableStateOf("") }
    var cardDialog by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Entry?>(null) }
    val working = u.sourceBusy
    var editing by remember { mutableStateOf<Entry?>(null) }
    var deleting by remember { mutableStateOf<Entry?>(null) }
    val sources = u.rows.filter { it.shelf == "源" }
    var status by remember { mutableStateOf("") }
    fun job(block: suspend () -> Unit) {
        if (working) return
        u.sourceBusy = true
        status = "处理中…"
        u.scope.launch {
            try { block() }
            catch (e: TimeoutCancellationException) { status = "音源请求超时"; c.notice(status) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "操作失败 · " + scriptFailure(e); c.notice(status) }
            finally { u.sourceBusy = false }
        }
    }
    fun import(uri: Uri?, address: String, key: String? = null) {
        job {
            val raw = withContext(Dispatchers.IO) {
                if (key != null) ceruScript(key)
                else if (uri != null) c.contentResolver.openInputStream(uri)!!.bufferedReader().use { reader ->
                    val code = StringBuilder()
                    val buf = CharArray(8192)
                    while (true) {
                        val count = reader.read(buf)
                        if (count < 0) break
                        code.append(buf, 0, count)
                        if (code.length > 1048576) throw SourceFailure("脚本过大")
                    }
                    code.toString()
                } else JSONObject(download(address)).apply { require(getInt("statusCode") in 200..299) }.getString("body")
            }
            if (raw.length !in 1..1048576 || !raw.contains("lx")) throw SourceFailure("请选择有效的洛雪 JS 文件（最多 1M 字符）")
            val id = UUID.randomUUID().toString()
            val meta = if (key != null) JSONObject().put("name", "聆澜 · 卡密导入").put("author", "source.shiqianjiang.cn")
            else metadata(raw).put("address", address)
            val base = meta.sourceName()
            val names = sources.map { JSONObject(it.json).sourceName() }.toSet()
            if (base in names) meta.put("alias", generateSequence(2) { it + 1 }.map { "$base · $it" }.first { it !in names })
            withContext(Dispatchers.IO) { c.scriptFile(id).writeText(raw) }
            u.library.save(Entry("源", id, meta.toString()))
            status = "导入完成，请确认后启用"
            url = ""
        }
    }
    fun select(entry: Entry) = job {
        u.switchSource(entry)
        status = "已启用 · " + JSONObject(entry.json).sourceName()
        c.notice(status)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) import(it, "") }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = margins) {
        item {
            Top("音源管理")
            Label("洛雪音乐助手 · JS 脚本", 18, colors.text, bold = true, mod = Modifier.padding(vertical = 15.dp))
            Label("脚本可以联网并接收歌曲信息。仅启用你信任的来源。", 14, colors.dim, lines = 3)
            Menu("从文件导入", icons.FileOpen) { pick.launch(arrayOf("*/*")) }
            Menu("从卡密导入 · CERU_KEY", icons.Key) { if (!working) cardDialog = true }
            OutlinedTextField(
                url,
                { url = it },
                Modifier.fillMaxWidth(),
                placeholder = { Text("https://…/source.js") },
                singleLine = true,
                colors = themedTextFieldColors(colors),
                trailingIcon = { Glyph(icons.Download, "下载导入", color = colors.accent) { import(null, url.trim()) } }
            )
            if (status.isNotEmpty()) Label(status, 14, colors.accent, mod = Modifier.padding(vertical = 12.dp), lines = 5)
        }
        item {
            Label("已保存的音源 · ${sources.size}", 18, colors.text, bold = true, mod = Modifier.padding(top = 24.dp))
            Label("点选音源即可切换，初始化失败时保留原音源。", 13, colors.dim, lines = 2)
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp), color = colors.accent)
        }
        items(sources, key = { it.id }) { entry ->
            val data = remember(entry.json) { JSONObject(entry.json) }
            val enabled = P.active == entry.id
            val address = data.optString("address")
            val caps = data.optJSONObject("sources")
            var expanded by remember { mutableStateOf(false) }
            fun choose() {
                if (enabled) expanded = !expanded
                else if (caps == null) pending = entry else select(entry)
            }
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(shape)
                    .background(if (enabled) colors.cardStrong else colors.card)
                    .border(1.dp, if (enabled) colors.accent.copy(.42f) else colors.border, shape)
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable(!working) { choose() }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = enabled,
                        onClick = null,
                        modifier = Modifier.padding(horizontal = 14.dp),
                        colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.dim)
                    )
                    Column(Modifier.weight(1f)) {
                        Label(data.sourceName(), 17, if (enabled) colors.accent else colors.text, true, lines = 2)
                        val state = if (enabled) "使用中" else if (caps == null) "待启用" else "点按切换"
                        Label(state + " · " + data.optString("author").ifBlank { "未知作者" }, 13, colors.dim)
                    }
                    Glyph(if (expanded) icons.ExpandLess else icons.ExpandMore, "音源详情", color = colors.dim) { expanded = !expanded }
                }
                if (expanded) Column(Modifier.padding(horizontal = 16.dp)) {
                    Label(data.optString("name") + " " + data.optString("version"), 14, colors.text, bold = true, lines = 2)
                    if (address != "") Label(Uri.parse(address).host.orEmpty(), 12, colors.dim)
                    if (caps != null) for (key in caps.keys()) {
                        val source = caps.getJSONObject(key)
                        val types = source.optJSONArray("qualitys")
                        Label(
                            source.optString("name", key) + "  " +
                                types?.let { (0 until it.length()).joinToString(" / ") { i -> it.optString(i) } }.orEmpty(),
                            13,
                            colors.dim,
                            lines = 4
                        )
                    }
                    Row {
                        TextButton(enabled = !working, onClick = { if (enabled) job { u.activate("", "{}"); status = "已停用" } else choose() }) {
                            Text(if (enabled) "停用" else "启用")
                        }
                        TextButton(enabled = !working, onClick = { editing = entry }) { Text("改名") }
                        TextButton(enabled = !working, onClick = { deleting = entry }) { Text("删除") }
                    }
                    if (enabled || address != "") Row {
                        if (enabled) TextButton(enabled = !working, onClick = { select(entry) }) { Text("重测初始化") }
                        if (address != "") TextButton(enabled = !working, onClick = { import(null, address) }) { Text("另存新版") }
                    }
                }
            }
        }
    }
    editing?.let { entry ->
        val data = JSONObject(entry.json)
        var name by remember(entry.id) { mutableStateOf(data.sourceName()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("音源名称") },
            text = { OutlinedTextField(name, { name = it.take(32) }, singleLine = true, colors = themedTextFieldColors(colors)) },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !working, onClick = {
                    editing = null
                    job { u.library.save(entry.copy(json = data.put("alias", name.trim()).toString())); status = "已改名" }
                }) { Text("保存") }
            }
        )
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("删除此音源？") },
            text = { Text(JSONObject(entry.json).sourceName() + " 将从设备移除，其他音源会保留。") },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !working, onClick = {
                    deleting = null
                    job {
                        if (P.active == entry.id) u.activate("", "{}")
                        u.library.remove("源", entry.id)
                        withContext(Dispatchers.IO) { c.scriptFile(entry.id).delete() }
                        status = "已删除"
                    }
                }) { Text("删除") }
            }
        )
    }
    if (cardDialog) {
        fun close() { card = ""; cardDialog = false }
        val valid = remember(card) { runCatching { ceruUrl(card) }.isSuccess }
        AlertDialog(
            onDismissRequest = { close() },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("聆澜卡密导入") },
            text = {
                Column {
                    Text("确认后会将卡密发送至 source.shiqianjiang.cn 下载洛雪插件。插件可能包含卡密，请勿分享。")
                    OutlinedTextField(
                        card,
                        { card = it.take(512) },
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        label = { Text("CERU_KEY- 开头的完整卡密") },
                        singleLine = true,
                        colors = themedTextFieldColors(colors),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        isError = card.isNotEmpty() && !valid,
                        supportingText = { Text(if (card.isNotEmpty() && !valid) "请检查前缀和卡密是否完整" else "自动去除空格与换行") }
                    )
                }
            },
            dismissButton = { TextButton(onClick = { close() }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = valid && !working, onClick = {
                    import(null, "", key = card)
                    close()
                }) { Text("下载导入") }
            }
        )
    }
    pending?.let { e ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = colors.sheetSurface,
            titleContentColor = colors.text,
            textContentColor = colors.dim,
            title = { Text("信任并运行此脚本？") },
            text = { Text("将执行脚本并测试初始化。脚本可向外部 HTTPS 服务发送请求。请确认来源可信。") },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    select(e)
                }) { Text("信任并启用") }
            }
        )
    }
}

package music.luma

import android.content.*
import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.*
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.kyant.backdrop.*
import com.kyant.backdrop.backdrops.*
import com.kyant.backdrop.effects.*
import kotlinx.coroutines.*
import org.json.*
import java.time.LocalTime
import music.luma.Playback as P
import java.util.UUID
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable fun SettingsPage(){
    val u=ui
    val size=u.pref("font","31").toInt()
    val offset=u.pref("offset","0").toInt()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=margins){
        item{
            Top("设置")
            Menu("昵称",subtitle=u.pref("name","Chinatsu")){u.sheet="昵称"}
            Menu("音源管理",subtitle=u.sourceLabel()){u.page="音源管理"}
            Menu("默认音质",subtitle=qualities[P.preference]?:"自动"){u.sheet="默认音质"}
            Label("自动模式在 Wi-Fi 下优先无损，计费网络优先 320 kbps。",13,Dim,lines=3)
            Spacer(Modifier.height(32.dp))
            Label("歌词",21,bold=true)
            Menu("显示翻译",if(u.pref("translate")=="off")icons.ToggleOff else icons.ToggleOn){
                u.save("translate",if(u.pref("translate")=="off")"on" else "off")
            }
            Label("字号 · $size sp",15)
            Slider(size.toFloat(),{u.save("font",it.toInt().toString())},valueRange=23f..40f,steps=16)
            Label("歌词提前 · $offset ms",15)
            Row(verticalAlignment=Alignment.CenterVertically){
                Glyph(icons.Remove,"延后"){u.save("offset",(offset-100).toString())}
                TextButton(onClick={u.save("offset","0")}){Text("重置")}
                Glyph(icons.Add,"提前"){u.save("offset",(offset+100).toString())}
            }
            Spacer(Modifier.height(40.dp))
            Label("Luma Music   "+BuildConfig.VERSION_NAME,13,Dim)
        }
    }
}

suspend fun Ui.activate(id:String,caps:String){
    context.prefs.edit{
        it[stringPreferencesKey("active")]=id
        it[stringPreferencesKey("caps")]=caps
    }
}
fun JSONObject.sourceName()=optString("alias").ifBlank{optString("name").ifBlank{"自定义音源"}}
fun Ui.sourceLabel()=rows.find{it.shelf=="源" && it.id==P.active}?.let{JSONObject(it.json).sourceName()}?:"未启用"

// Only commit the selection once this exact script has initialized successfully.
suspend fun Ui.switchSource(entry:Entry,init:suspend (String)->JSONObject={context.execute(it) as JSONObject}){
    val caps=init(entry.id)
    if(caps.length()==0 || caps.toString().length>=30000)throw SourceFailure("没有可用平台")
    for(k in caps.keys())caps.getJSONObject(k)
    if(caps.keys().asSequence().none{key->
        val actions=caps.getJSONObject(key).optJSONArray("actions")
        actions!=null && (0 until actions.length()).any{actions.optString(it)=="musicUrl"}
    })throw SourceFailure("此音源不支持播放")
    val data=JSONObject(entry.json).put("sources",caps).apply{remove("old")}
    library.save(entry.copy(json=data.toString()))
    activate(entry.id,caps.toString())
}

@Composable fun Sources(){
    val u=ui
    val c=u.context
    var url by remember{mutableStateOf("")}
    var card by remember{mutableStateOf("")}
    var cardDialog by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<Entry?>(null)}
    val working=u.sourceBusy
    var editing by remember{mutableStateOf<Entry?>(null)}
    var deleting by remember{mutableStateOf<Entry?>(null)}
    val sources=u.rows.filter{it.shelf=="源"}
    var status by remember{mutableStateOf("")}
    fun job(block:suspend ()->Unit){
        if(working)return
        u.sourceBusy=true
        status="处理中…"
        u.scope.launch{
            try{block()}
            catch(e:TimeoutCancellationException){status="音源请求超时";c.notice(status)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){status="操作失败 · "+scriptFailure(e);c.notice(status)}
            finally{u.sourceBusy=false}
        }
    }
    fun import(uri:Uri?,address:String,key:String?=null){
        job{
            val raw=withContext(Dispatchers.IO){
                if(key!=null)ceruScript(key)
                else if(uri!=null)c.contentResolver.openInputStream(uri)!!.bufferedReader().use{reader->
                    val code=StringBuilder()
                    val buf=CharArray(8192)
                    while(true){
                        val count=reader.read(buf)
                        if(count<0)break
                        code.append(buf,0,count)
                        if(code.length>1048576)throw SourceFailure("脚本过大")
                    }
                    code.toString()
                }else JSONObject(download(address)).apply{require(getInt("statusCode") in 200..299)}.getString("body")
            }
            if(raw.length !in 1..1048576 || !raw.contains("lx"))throw SourceFailure("请选择有效的洛雪 JS 文件（最多 1M 字符）")
            val id=UUID.randomUUID().toString()
            val meta=if(key!=null)JSONObject().put("name","聆澜 · 卡密导入").put("author","source.shiqianjiang.cn")
                else metadata(raw).put("address",address)
            val base=meta.sourceName()
            val names=sources.map{JSONObject(it.json).sourceName()}.toSet()
            if(base in names)meta.put("alias",generateSequence(2){it+1}.map{"$base · $it"}.first{it !in names})
            withContext(Dispatchers.IO){c.scriptFile(id).writeText(raw)}
            u.library.save(Entry("源",id,meta.toString()))
            status="导入完成，请确认后启用"
            url=""
        }
    }
    fun select(entry:Entry)=job{
        u.switchSource(entry)
        status="已启用 · "+JSONObject(entry.json).sourceName()
        c.notice(status)
    }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){if(it!=null)import(it,"")}
    LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=margins){
        item{
            Top("音源管理")
            Label("洛雪音乐助手 · JS 脚本",18,bold=true,mod=Modifier.padding(vertical=15.dp))
            Label("脚本可以联网并接收歌曲信息。仅启用你信任的来源。",14,Dim,lines=3)
            Menu("从文件导入",icons.FileOpen){pick.launch(arrayOf("*/*"))}
            Menu("从卡密导入 · CERU_KEY",icons.Key){if(!working)cardDialog=true}
            OutlinedTextField(url,{url=it},Modifier.fillMaxWidth(),placeholder={Text("https://…/source.js")},singleLine=true,
                trailingIcon={Glyph(icons.Download,"下载导入"){import(null,url.trim())}})
            if(status.isNotEmpty())Label(status,14,Accent,mod=Modifier.padding(vertical=12.dp),lines=5)
        }
        item{
            Label("已保存的音源 · ${sources.size}",18,bold=true,mod=Modifier.padding(top=24.dp))
            Label("点选音源即可切换，初始化失败时保留原音源。",13,Dim,lines=2)
            if(working)LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=10.dp))
        }
        items(sources,key={it.id}){entry->
            val data=remember(entry.json){JSONObject(entry.json)}
            val enabled=P.active==entry.id
            val address=data.optString("address")
            val caps=data.optJSONObject("sources")
            var expanded by remember{mutableStateOf(false)}
            fun choose(){
                if(enabled)expanded=!expanded
                else if(caps==null)pending=entry else select(entry)
            }
            val shape=RoundedCornerShape(20.dp)
            Column(Modifier.fillMaxWidth().padding(top=12.dp).clip(shape)
                .background(if(enabled)Color.White.copy(.8f) else Panel)
                .border(1.dp,if(enabled)Accent.copy(.35f) else Color.Transparent,shape)){
                Row(Modifier.fillMaxWidth().clickable(!working){choose()}.padding(vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    RadioButton(selected=enabled,onClick=null,modifier=Modifier.padding(horizontal=14.dp))
                    Column(Modifier.weight(1f)){
                        Label(data.sourceName(),17,if(enabled)Accent else Ink,true,lines=2)
                        val state=if(enabled)"使用中" else if(caps==null)"待启用" else "点按切换"
                        Label(state+" · "+data.optString("author").ifBlank{"未知作者"},13,Dim)
                    }
                    Glyph(if(expanded)icons.ExpandLess else icons.ExpandMore,"音源详情"){expanded=!expanded}
                }
                if(expanded)Column(Modifier.padding(horizontal=16.dp)){
                    Label(data.optString("name")+" "+data.optString("version"),14,bold=true,lines=2)
                    if(address!="")Label(Uri.parse(address).host.orEmpty(),12,Dim)
                    if(caps!=null)for(key in caps.keys()){
                        val source=caps.getJSONObject(key)
                        val types=source.optJSONArray("qualitys")
                        Label(source.optString("name",key)+"  "+types?.let{(0 until it.length()).joinToString(" / "){i->it.optString(i)}}.orEmpty(),13,Dim,lines=4)
                    }
                    Row{
                        TextButton(enabled=!working,onClick={if(enabled)job{u.activate("","{}");status="已停用"}else choose()}){Text(if(enabled)"停用" else "启用")}
                        TextButton(enabled=!working,onClick={editing=entry}){Text("改名")}
                        TextButton(enabled=!working,onClick={deleting=entry}){Text("删除")}
                    }
                    if(enabled || address!="")Row{
                        if(enabled)TextButton(enabled=!working,onClick={select(entry)}){Text("重测初始化")}
                        if(address!="")TextButton(enabled=!working,onClick={import(null,address)}){Text("另存新版")}
                    }
                }
            }
        }
    }
    editing?.let{entry->
        val data=JSONObject(entry.json)
        var name by remember(entry.id){mutableStateOf(data.sourceName())}
        AlertDialog(onDismissRequest={editing=null},title={Text("音源名称")},
            text={OutlinedTextField(name,{name=it.take(32)},singleLine=true)},
            dismissButton={TextButton(onClick={editing=null}){Text("取消")}},
            confirmButton={TextButton(enabled=name.isNotBlank() && !working,onClick={
                editing=null
                job{u.library.save(entry.copy(json=data.put("alias",name.trim()).toString()));status="已改名"}
            }){Text("保存")}})
    }
    deleting?.let{entry->
        AlertDialog(onDismissRequest={deleting=null},title={Text("删除此音源？")},
            text={Text(JSONObject(entry.json).sourceName()+" 将从设备移除，其他音源会保留。")},
            dismissButton={TextButton(onClick={deleting=null}){Text("取消")}},
            confirmButton={TextButton(enabled=!working,onClick={
                deleting=null
                job{
                    if(P.active==entry.id)u.activate("","{}")
                    u.library.remove("源",entry.id)
                    withContext(Dispatchers.IO){c.scriptFile(entry.id).delete()}
                    status="已删除"
                }
            }){Text("删除")}})
    }
    if(cardDialog){
        fun close(){card="";cardDialog=false}
        val valid=remember(card){runCatching{ceruUrl(card)}.isSuccess}
        AlertDialog(onDismissRequest={close()},title={Text("聆澜卡密导入")},
            text={Column{
                Text("确认后会将卡密发送至 source.shiqianjiang.cn 下载洛雪插件。插件可能包含卡密，请勿分享。")
                OutlinedTextField(card,{card=it.take(512)},Modifier.fillMaxWidth().padding(top=12.dp),
                    label={Text("CERU_KEY- 开头的完整卡密")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                    visualTransformation=PasswordVisualTransformation(),
                    isError=card.isNotEmpty() && !valid,
                    supportingText={Text(if(card.isNotEmpty() && !valid)"请检查前缀和卡密是否完整" else "自动去除空格与换行")})
            }},
            dismissButton={TextButton(onClick={close()}){Text("取消")}},
            confirmButton={TextButton(enabled=valid && !working,onClick={
                import(null,"",key=card)
                close()
            }){Text("下载导入")}})
    }
    pending?.let{e->
        AlertDialog(onDismissRequest={pending=null},title={Text("信任并运行此脚本？")},
            text={Text("将执行脚本并测试初始化。脚本可向外部 HTTPS 服务发送请求。请确认来源可信。")},
            dismissButton={TextButton(onClick={pending=null}){Text("取消")}},
            confirmButton={TextButton(onClick={
                pending=null
                select(e)
            }){Text("信任并启用")}})
    }
}

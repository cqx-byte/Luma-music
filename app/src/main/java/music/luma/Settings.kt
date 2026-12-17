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
            Menu("音源管理",subtitle=if(P.active=="")"未启用" else "已启用"){u.page="音源管理"}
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
@Composable fun Sources(){
    val u=ui
    val c=u.context
    var url by remember{mutableStateOf("")}
    var card by remember{mutableStateOf("")}
    var cardDialog by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<Entry?>(null)}
    var working by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    fun job(block:suspend ()->Unit){
        if(working)return
        working=true
        status="处理中…"
        u.scope.launch{
            try{block()}catch(e:Exception){status="操作失败 · "+e.message.orEmpty().take(100)}
            finally{working=false}
        }
    }
    fun import(uri:Uri?,address:String,old:String="",key:String?=null){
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
                        require(code.length<=1048576){"脚本过大"}
                    }
                    code.toString()
                }else JSONObject(download(address)).apply{require(getInt("statusCode") in 200..299)}.getString("body")
            }
            require(raw.length in 1..1048576 && raw.contains("lx")){"请选择有效的洛雪 JS 文件（最多 1M 字符）"}
            val id=UUID.randomUUID().toString()
            val meta=if(key!=null)JSONObject().put("name","聆澜 · 卡密导入").put("author","source.shiqianjiang.cn")
                else metadata(raw).put("address",address).put("old",old)
            withContext(Dispatchers.IO){c.scriptFile(id).writeText(raw)}
            u.library.save(Entry("源",id,meta.toString()))
            status="导入完成，请确认后启用"
            url=""
        }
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
        items(u.rows.filter{it.shelf=="源"}){entry->
            val data=JSONObject(entry.json)
            val enabled=P.active==entry.id
            val address=data.optString("address")
            Column(Modifier.padding(top=14.dp).clip(RoundedCornerShape(18.dp)).background(Panel).padding(15.dp)){
                Label(data.optString("name").ifBlank{"自定义音源"}+"  "+data.optString("version"),18,if(enabled)Accent else Ink,true)
                Label(data.optString("author").ifBlank{"未知作者"}+" · "+if(enabled)"已启用" else "未启用",13,Dim)
                if(address!="")Label(address,12,Dim,lines=2)
                val caps=data.optJSONObject("sources")
                if(caps!=null)for(key in caps.keys()){
                    val source=caps.getJSONObject(key)
                    Label(source.optString("name",key)+"  "+source.optJSONArray("qualitys")?.join(" / ")?.replace("\"","").orEmpty(),13,Dim,lines=3)
                }
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    TextButton(onClick={if(enabled)job{u.activate("","{}");status="已停用"}else pending=entry}){Text(if(enabled)"停用" else "启用")}
                    if(enabled)TextButton(onClick={pending=entry}){Text("重测初始化")}
                    if(address!="")TextButton(onClick={import(null,address,entry.id)}){Text("更新")}
                    TextButton(onClick={job{
                        if(enabled)u.activate("","{}")
                        u.library.remove("源",entry.id)
                        c.scriptFile(entry.id).delete()
                        status="已删除"
                    }}){Text("删除")}
                }
            }
        }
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
                job{
                    val caps=c.execute(e.id) as JSONObject
                    require(caps.length()>0 && caps.toString().length<30000){"没有可用平台"}
                    for(k in caps.keys())caps.getJSONObject(k)
                    val meta=JSONObject(e.json).put("sources",caps)
                    u.library.save(e.copy(json=meta.toString()))
                    u.activate(e.id,caps.toString())
                    val old=meta.optString("old")
                    if(old!=""){u.library.remove("源",old);c.scriptFile(old).delete()}
                    status="已启用 · 尚未验证歌曲播放"
                }
            }){Text("信任并启用")}})
    }
}

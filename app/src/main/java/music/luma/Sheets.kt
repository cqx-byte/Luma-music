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
@Composable fun Sheets(bg:Backdrop){
    val u=ui
    val s=u.selected
    val p=P.player
    val name=u.sheet
    val close={u.sheet=""}
    val c=u.context
    var input by remember(name){mutableStateOf(if(name=="昵称")u.pref("name","Chinatsu") else "")}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)u.scope.launch(Dispatchers.IO){
            runCatching{
                val raw=c.contentResolver.openInputStream(uri)!!.bufferedReader().use{
                    val buf=CharArray(300001)
                    var count=0
                    while(count<buf.size){
                        val read=it.read(buf,count,buf.size-count)
                        if(read<0)break
                        count+=read
                    }
                    require(count<buf.size)
                    String(buf,0,count)
                }
                require(lyrics(raw).isNotEmpty())
                u.library.save(Entry("歌词",s.id,raw))
                c.notice("已导入歌词")
            }.onFailure{c.notice("请使用带时间标签的 LRC 文件")}
            withContext(Dispatchers.Main){close()}
        }
    }
    Box(Modifier.fillMaxSize().imePadding()){
        Box(Modifier.fillMaxSize().background(Color.Black.copy(.38f)).clickable(onClick=close))
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)
            .fillMaxWidth().heightIn(max=480.dp).glass(bg,RoundedCornerShape(30.dp),Color(0xf7fff7fa)).padding(horizontal=23.dp,vertical=13.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Label(if(name=="更多")s.title else name,19,bold=true,mod=Modifier.weight(1f))
                Glyph(icons.Close,"关闭",22,Dim,close)
            }
            if(name=="播放队列")LazyColumn{
                itemsIndexed(P.queue){i,item->
                    Menu(item.title,if(P.current==item)icons.GraphicEq else icons.PlayArrow,item.artist){
                        p?.seekToDefaultPosition(i)
                        if(p?.playbackState==Player.STATE_IDLE)p.prepare()
                        p?.play();close()
                    }
                }
            }else Column(Modifier.verticalScroll(rememberScrollState())){
                when(name){
                    "更多" -> {
                        Menu(if(u.liked(s))"取消喜欢" else "喜欢",if(u.liked(s))icons.Favorite else icons.FavoriteBorder,iconColor=if(u.liked(s))HeartRed else Ink){u.like(s);close()}
                        Menu("添加到歌单",icons.PlaylistAdd){u.sheet="添加到歌单"}
                        Menu("导入 LRC 歌词",icons.Subtitles){pick.launch(arrayOf("*/*"))}
                        if(s==P.current)Menu("音质与音频信息",icons.GraphicEq){u.sheet="音质"}
                        if(s.platform=="local")Menu("从本地曲库移除",icons.DeleteOutline){
                            u.scope.launch{u.library.remove(LOCAL,s.id)};close()
                        }
                    }
                    "添加到歌单" -> {
                        Menu("新建并添加",icons.Add){u.sheet="新建并添加"}
                        u.rows.map{it.shelf}.distinct().filter{it.startsWith("歌单/")}.forEach{h->
                            Menu(h.substringAfter('/'),icons.QueueMusic){u.scope.launch{u.library.save(Entry(h,s.id,s.json))};close()}
                        }
                    }
                    "昵称","新建歌单","新建并添加" -> {
                        OutlinedTextField(input,{input=it.take(32)},Modifier.fillMaxWidth(),singleLine=true)
                        Menu("保存",icons.Check){
                            val v=input.trim()
                            if(v!=""){
                                if(name=="昵称")u.save("name",v)
                                else u.scope.launch{
                                    u.library.save(Entry("歌单/"+v,"",""))
                                    if(name=="新建并添加")u.library.save(Entry("歌单/"+v,s.id,s.json))
                                }
                                close()
                            }
                        }
                    }
                    "删除歌单" -> Menu("确认删除「${u.heading.substringAfter('/')}」",icons.Delete){
                        val h=u.heading
                        u.scope.launch{u.library.clear(h)};u.page="";close()
                    }
                    "音量" -> {
                        var volume by remember{mutableFloatStateOf(p?.volume?:1f)}
                        Slider(volume,{volume=it;p?.volume=it})
                    }
                    "定时关闭" -> for(m in listOf(0,10,20,30,45,60)){
                        Menu(if(m==0)"取消定时" else "$m 分钟",icons.Alarm){
                            P.sleepUntil=if(m==0)0 else System.currentTimeMillis()+m*60000L
                            close()
                        }
                    }
                    "默认音质","音质" -> {
                        val global=name=="默认音质"
                        val current=P.current
                        val chosen=if(global)P.preference else P.overrides[current.id]?:P.preference
                        if(!global)Label(P.format.ifBlank{"尚未读取音频信息"},14,Dim,lines=3)
                        if(!global && !current.remote)Label("本地文件以原始音质播放",15,Dim,mod=Modifier.padding(vertical=20.dp))
                        else {
                            val available=if(global)qualities.keys.toList() else P.available(current)
                            for(q in listOf("auto")+available){
                                Menu(qualities[q]?:"自动",if(q==chosen)icons.CheckCircle else icons.RadioButtonUnchecked,
                                    when(q){"128k"->"128 kbps";"320k"->"320 kbps";else->""}){
                                    if(global)u.save("quality",q)
                                    else {
                                        P.overrides[current.id]=q
                                        P.play(P.queue,current,u.position,p?.playWhenReady==true)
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

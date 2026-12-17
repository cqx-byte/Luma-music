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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager

val margins=PaddingValues(start=16.dp,end=16.dp,top=16.dp,bottom=139.dp)
@Composable fun Options(names:List<String>,index:Int,select:(Int)->Unit){
    Row(Modifier.clip(CircleShape).background(Panel).padding(3.dp)){
        names.forEachIndexed{i,text->
            val sel=i==index
            Label(text,13,if(sel)Accent else Dim,true,
                Modifier.clip(CircleShape).background(if(sel)Color.White else Color.Transparent).clickable{select(i)}
                    .padding(horizontal=16.dp,vertical=8.dp))
        }
    }
}

@Composable fun Track(s:Song,list:List<Song>,shelf:String=""){
    val u=ui
    Row(Modifier.fillMaxWidth().clickable{u.play(list,s)}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
        Art(s,Modifier.size(49.dp).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)){
            Label(s.title,16,if(P.current.id==s.id)Accent else Ink,true)
            Spacer(Modifier.height(3.dp))
            Label(s.artist+if(s.album.isBlank())"" else " · "+s.album,13,Dim)
        }
        Label(clock(s.duration),13,Dim,mod=Modifier.padding(start=10.dp))
        if(shelf.startsWith("歌单/"))Glyph(icons.RemoveCircleOutline,"移出歌单",20,Dim){
            u.scope.launch{u.library.remove(shelf,s.id)}
        }else Glyph(icons.MoreVert,"更多",19,Dim){u.more(s)}
    }
}

@Composable fun Discover(){
    val u=ui
    var section by rememberSaveableInt()
    var seed by remember {mutableIntStateOf(java.time.LocalDate.now().dayOfYear)}
    val history=u.songs(HISTORY)
    val favorites=u.songs(LIKED)
    val local=u.songs(LOCAL)
    val library=(local+history+favorites+demos+if(P.supports(u.chart.firstOrNull()?:demos.first(),"musicUrl"))u.chart else emptyList()).distinctBy{it.id}
    val recommendations=remember(u.rows,seed,u.chart,P.capabilities){
        val artists=(favorites+history.take(5)).map{it.artist}
        library.shuffled(kotlin.random.Random(seed)).sortedByDescending{it.artist in artists}
    }
    val daily=(recommendations+u.chart).distinctBy{it.id}.take(30)
    val playlists=listOf("日落公路 · 落日与远方" to demos.drop(1),"凌晨两点的合成器" to demos.drop(2),
        "海岸漫游 · 沉浸纯音" to demos.drop(3),"夜色来信" to demos.reversed())+
        u.rows.filter{it.shelf.startsWith("歌单/")}.map{it.shelf}.distinct().map{it.removePrefix("歌单/") to u.songs(it)}.filter{it.second.isNotEmpty()}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=margins){
        item{Options(listOf("推荐","排行榜"),section){section=it};Spacer(Modifier.height(15.dp))}
        if(section==1){
            val ranked=u.chart.ifEmpty{history}
            item{Label(if(u.chart.isEmpty())"最近热听" else "网易云音乐热歌榜",24,bold=true)
                Label(if(u.chart.isEmpty())"按你的最近播放顺序排列" else "热门单曲 · TOP ${ranked.size}",13,Dim,mod=Modifier.padding(vertical=10.dp))}
            if(ranked.isEmpty() && u.chartError)item{Label("播放一首歌，即可开始记录",15,Dim)}
            itemsIndexed(ranked){i,s->
                Row(verticalAlignment=Alignment.CenterVertically){
                    Label((i+1).toString().padStart(2,'0'),15,if(i<3)Accent else Dim,true,Modifier.width(34.dp))
                    Track(s,ranked)
                }
            }
        }else{
            item{
                val hello=when(LocalTime.now().hour){in 5..11->"早安";in 12..17->"下午好";else->"晚上好"}
                Row(verticalAlignment=Alignment.CenterVertically){
                    Label("$hello ${u.pref("name","Chinatsu")}",20,bold=true,mod=Modifier.weight(1f,fill=false))
                    Label("  今日为你推荐",16,Accent,true)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    itemsIndexed(listOf("猜你喜欢" to recommendations,"每日${daily.size}首" to daily.reversed())){i,(title,songs)->
                        val first=songs.first()
                        Box(Modifier.size(222.dp,240.dp).clip(RoundedCornerShape(23.dp)).clickable{u.open(title,songs)}){
                            Art(first,Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.62f),Color.Transparent,Color.Black.copy(.68f)))))
                            Column(Modifier.padding(17.dp)){
                                Label(title,24,Color.White,bold=true)
                                Label(if(i==0)"按你的口味一直放" else "今天的新鲜旋律",14,Color.White.copy(.77f))
                            }
                            Row(Modifier.align(Alignment.BottomCenter).padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                                Label(first.title,16,Color.White,bold=true,mod=Modifier.weight(1f))
                                Box(Modifier.size(45.dp).clip(CircleShape).background(Color.White).clickable{u.play(songs,first)},contentAlignment=Alignment.Center){
                                    Icon(icons.PlayArrow,"播放",tint=Color.Black,modifier=Modifier.size(29.dp))
                                }
                            }
                        }
                    }
                }
            }
            item{
                Spacer(Modifier.height(24.dp))
                Row(verticalAlignment=Alignment.CenterVertically){
                    Label("你的歌单补给站",19,bold=true,mod=Modifier.weight(1f))
                    Glyph(icons.Refresh,"换一批",23,Dim){seed++}
                }
                LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    items(playlists.shuffled(kotlin.random.Random(seed))){(name,songs)->
                        Column(Modifier.width(125.dp).clickable{u.open(name,songs)}){
                            Box{
                                Art(songs.first(),Modifier.size(125.dp).clip(RoundedCornerShape(13.dp)))
                                Label("▶  ${songs.size} 首",10,Color.White,bold=true,mod=Modifier.padding(7.dp).background(Color.Black.copy(.55f),CircleShape).padding(6.dp,3.dp))
                            }
                            Label(name,14,bold=true,mod=Modifier.padding(top=7.dp),lines=2)
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
            val similar=history.firstOrNull()?:P.current
            val next=recommendations.sortedByDescending{it.artist==similar.artist}.filter{it.id!=similar.id}
            item{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Label("听「${similar.title}」的人也听",19,bold=true,mod=Modifier.weight(1f))
                    Label("全部",13,Dim,mod=Modifier.clickable{u.open("相似推荐",next)}.padding(6.dp))
                    Glyph(icons.Refresh,"换一批",22,Dim){seed++}
                }
            }
            items(next){Track(it,next)}
        }
    }
}

@Composable fun rememberSaveableInt()=androidx.compose.runtime.saveable.rememberSaveable{mutableIntStateOf(0)}

@Composable fun SearchPage(){
    val u=ui
    val focus=LocalFocusManager.current
    val platforms=listOf("wy","tx","local")
    LazyColumn(Modifier.fillMaxSize().imePadding(),contentPadding=margins){
        item{
            Label("搜索",28,bold=true)
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(u.query,{u.query=it},Modifier.fillMaxWidth(),placeholder={Text("歌曲、歌手、专辑")},
                singleLine=true,shape=CircleShape,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={focus.clearFocus();u.find()}),
                trailingIcon={Glyph(icons.Search,"搜索"){focus.clearFocus();u.find()}})
            Spacer(Modifier.height(16.dp))
            Options(listOf("网易云","QQ 音乐","本地"),platforms.indexOf(u.platform)){
                if(!u.busy){u.platform=platforms[it];u.results=emptyList();u.find()}
            }
            Spacer(Modifier.height(24.dp))
            if(u.busy)CircularProgressIndicator() else if(u.message!="")Label(u.message,14,Dim,lines=3)
        }
        if(!u.busy && u.results.isEmpty()){
            val searched=u.rows.filter{it.shelf=="搜索"}
            if(searched.isNotEmpty())item{Menu("搜索历史",icons.DeleteOutline){u.scope.launch{u.library.clear("搜索")}}}
            items(searched.take(15)){e->Label(e.id,16,Dim,mod=Modifier.fillMaxWidth().clickable{u.query=e.id;u.find()}.padding(vertical=12.dp))}
        }
        items(u.results){Track(it,u.results)}
    }
}
@Composable fun Menu(title:String,icon:ImageVector=icons.ChevronRight,subtitle:String="",iconColor:Color=Dim,action:()->Unit){
    Row(Modifier.fillMaxWidth().clickable{action()}.padding(vertical=15.dp),verticalAlignment=Alignment.CenterVertically){
        Label(title,16,bold=true,mod=Modifier.weight(1f))
        if(subtitle!="")Label(subtitle,14,Dim,mod=Modifier.widthIn(max=150.dp))
        Icon(icon,title,tint=iconColor)
    }
}
@Composable fun Top(title:String){
    val u=ui
    Row(verticalAlignment=Alignment.CenterVertically){
        Glyph(icons.ArrowBackIosNew,"返回",20){u.back()}
        Label(title,21,bold=true)
    }
}
@Composable fun CollectionPage(){
    val u=ui
    val h=u.heading
    val list=if(h.startsWith("歌单/") || h in listOf(LOCAL,LIKED,HISTORY))u.songs(h) else u.collection
    LazyColumn(Modifier.fillMaxSize(),contentPadding=margins){
        item{
            Top(h.removePrefix("歌单/"))
            if(list.isEmpty())Label("还没有歌曲",15,Dim,mod=Modifier.padding(18.dp))
            else Menu("播放全部 · ${list.size}",icons.PlayCircle){u.play(list,list.first())}
            if(h.startsWith("歌单/"))Menu("删除歌单",icons.DeleteOutline){u.sheet="删除歌单"}
        }
        items(list){Track(it,list,h)}
    }
}
@Composable fun Mine(){
    val u=ui
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        u.scope.launch(Dispatchers.IO){
            var success=0
            for(uri in uris)runCatching{
                u.context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val s=u.context.localSong(uri)
                u.library.save(Entry(LOCAL,s.id,s.json));success++
            }
            if(uris.isNotEmpty())u.context.notice("已导入 $success / ${uris.size} 首")
        }
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=margins){
        item{
            Row(verticalAlignment=Alignment.CenterVertically){
                Label(u.pref("name","Chinatsu"),26,bold=true,mod=Modifier.weight(1f))
                Glyph(icons.Settings,"设置"){u.page="设置"}
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel).clickable{u.open(LIKED,emptyList())}.padding(19.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(icons.Favorite,null,Modifier.size(40.dp),tint=HeartRed)
                Spacer(Modifier.width(16.dp))
                Column{Label(LIKED,19,bold=true);Label("${u.songs(LIKED).size} 首歌曲",13,Dim)}
            }
            Menu(HISTORY,icons.History){u.open(HISTORY,emptyList())}
            Menu(LOCAL,icons.LibraryMusic,u.songs(LOCAL).size.toString()){u.open(LOCAL,emptyList())}
            Menu("导入本地音乐",icons.FileOpen){importer.launch(arrayOf("audio/*"))}
            Menu("音源管理",icons.CloudQueue,if(P.active=="")"未启用" else "已启用"){u.page="音源管理"}
            HorizontalDivider(color=Panel)
            Menu("新建歌单",icons.Add){u.sheet="新建歌单"}
        }
        items(u.rows.map{it.shelf}.distinct().filter{it.startsWith("歌单/")}){h->Menu(h.substringAfter('/'),icons.QueueMusic,u.songs(h).size.toString()){u.open(h,emptyList())}}
    }
}

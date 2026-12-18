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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.*
import java.time.LocalTime
import music.luma.Playback as P
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import android.os.Bundle

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.light(0,0),androidx.activity.SystemBarStyle.light(0,0))
        val connection=MediaController.Builder(this,SessionToken(this,ComponentName(this,MusicService::class.java))).buildAsync()
        setContent {
            DisposableEffect(Unit){onDispose{MediaController.releaseFuture(connection)}}
            MaterialTheme(colorScheme=lightColorScheme(primary=Accent,onPrimary=Color.White,background=Color.White,surface=Color.White,onSurface=Ink,onBackground=Ink,surfaceTint=Accent)){
                Surface(color=Color.White,contentColor=Ink){
                    App()
                    if(savedInstanceState==null) CubeIntro()
                }
            }
        }
    }
}

val Ink=Color(0xff281923)
val Accent=Color(0xffac2056)
val Dim=Color(0xff705863)
val Panel=Color(0x99f4dce6)
val HeartRed=Color(0xffed163c)
val icons=Icons.Rounded
val LocalUi=staticCompositionLocalOf<Ui>{error("Missing Ui")}
val ui:Ui @Composable get()=LocalUi.current

class Ui(val context:Context,val scope:CoroutineScope){
    val library=context.database.library()
    var tab by mutableIntStateOf(0)
    var page by mutableStateOf("")
    var full by mutableStateOf(false)
    var words by mutableStateOf(false)
    var sheet by mutableStateOf("")
    var selected by mutableStateOf(demos.first())
    var rows by mutableStateOf<List<Entry>>(emptyList())
    var prefs by mutableStateOf<Preferences>(emptyPreferences())
    var playing by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var lyricStatus by mutableStateOf("")
    var lyricRetry by mutableIntStateOf(0)
    var lines by mutableStateOf<List<Line>>(emptyList())
    var chart by mutableStateOf<List<Song>>(emptyList())
    var chartError by mutableStateOf(false)
    var results by mutableStateOf<List<Song>>(emptyList())
    var query by mutableStateOf("")
    var platform by mutableStateOf("wy")
    var sourceBusy by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    var collection by mutableStateOf<List<Song>>(emptyList())
    var heading by mutableStateOf("")
    fun pref(k:String,default:String="")=prefs[stringPreferencesKey(k)]?:default
    fun save(k:String,value:String){scope.launch{context.prefs.edit{it[stringPreferencesKey(k)]=value}}}
    fun songs(shelf:String)=rows.filter{it.shelf==shelf && it.id.isNotEmpty()}.map{Song(it.json)}
    private val pendingLikes=mutableStateMapOf<String,Boolean>()
    private val likeWrites=Mutex()
    private fun savedLike(id:String)=rows.any{it.shelf==LIKED && it.id==id}
    fun liked(s:Song)=pendingLikes[s.id]?:savedLike(s.id)
    fun like(s:Song){
        val target=!liked(s)
        pendingLikes[s.id]=target
        scope.launch {
            likeWrites.withLock {
                if(pendingLikes[s.id]!=target)return@withLock
                try {
                    if(target) library.save(Entry(LIKED,s.id,s.json)) else library.remove(LIKED,s.id)
                    // Keep the immediate tap feedback until Room delivers the updated list.
                    withTimeoutOrNull(2500){snapshotFlow{savedLike(s.id)}.first{it==target}}
                } catch(e:Exception){
                    ensureActive()
                    context.notice("收藏更新失败，请重试")
                } finally {
                    if(pendingLikes[s.id]==target)pendingLikes.remove(s.id)
                }
            }
        }
    }
    fun more(s:Song){selected=s;sheet="更多"}
    fun open(title:String,list:List<Song>){collection=list;heading=title;page="曲目"}
    fun play(songs:List<Song>,s:Song){
        if(s.remote && !P.supports(s,"musicUrl")){
            context.notice("请先启用支持该平台的洛雪音源")
            page="音源管理";full=false;sheet="";return
        }
        if(P.player==null){context.notice("播放器连接中");return}
        P.play(songs,s)
        sheet="";full=true;words=false
    }
    fun back(){
        when {
            sheet!="" -> sheet=""
            full && words -> words=false
            full -> full=false
            page=="音源管理" && tab==2 -> page="设置"
            else -> page=""
        }
    }
    fun find(){
        val key=query.trim()
        if(key.isBlank() || busy)return
        val src=platform
        busy=true;message="";results=emptyList()
        scope.launch{
            library.save(Entry("搜索",key,key))
            try{
                results=withContext(Dispatchers.IO){
                    if(src=="local")(songs(LOCAL)+demos).filter{(it.title+it.artist+it.album).contains(key,true)}
                    else search(key,src)
                }
                if(results.isEmpty())message="没有找到相关歌曲"
            }catch(e:Exception){message="搜索暂不可用，试试其他平台或本地搜索"}
            finally {busy=false}
        }
    }
}

@Composable fun App(){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    val u=remember{ Ui(c,scope) }
    LaunchedEffect(Unit){
        try { u.chart=withContext(Dispatchers.IO){chart()} }
        catch(e:Exception){u.chartError=true}
    }
    LaunchedEffect(Unit){ u.library.entries().collect{u.rows=it} }
    LaunchedEffect(Unit){ c.prefs.data.collect{
        u.prefs=it
        P.preference=u.pref("quality","auto")
        val switching=P.active.isNotBlank() && P.active!=u.pref("active")
        P.active=u.pref("active")
        P.capabilities=u.pref("caps")
            .ifBlank{"{}"}
        if(switching){
            P.overrides.clear()
            P.artwork.clear()
            val player=P.player
            if(P.current.remote && player!=null)P.play(P.queue,P.current,player.currentPosition.coerceAtLeast(0),P.active.isNotEmpty() && player.playWhenReady)
        }
    } }
    LaunchedEffect(P.player){
        val p=P.player?:return@LaunchedEffect
        while(isActive){
            u.playing=p.isPlaying
            u.position=p.currentPosition.coerceAtLeast(0)
            u.duration=p.duration.takeIf{it>0}?:P.current.duration
            delay(if(u.full)100 else 500)
        }
    }
    LaunchedEffect(P.current,P.active,P.capabilities,u.lyricRetry,u.rows.firstOrNull{it.shelf=="歌词" && it.id==P.current.id}){
        val s=P.current
        u.lines=emptyList()
        u.lyricStatus=""
        val imported=u.rows.find{it.shelf=="歌词" && it.id==s.id}
        when{
            imported!=null -> u.lines=runCatching{lyrics(imported.json)}.getOrDefault(emptyList())
            s.platform=="demo" -> u.lines=demoLines(s)
            s.remote -> {
                if(s.art.isEmpty() && P.supports(s,"pic"))launch{
                    runCatching{c.execute(P.active,s,"pic") as String}.getOrNull()?.takeIf{it.startsWith("https://")}?.let{P.artwork[s.id]=it}
                }
                val source=P.active
                val script:(suspend ()->Any)?=if(source.isNotBlank() && P.supports(s,"lyric")){
                    { c.execute(source,s,"lyric") }
                } else null
                u.lyricStatus="正在加载歌词…"
                try{
                    val result=loadTimedLyrics(script){platformLyrics(s)}
                    ensureActive()
                    u.lines=result
                    u.lyricStatus=if(result.isEmpty())"平台暂无同步歌词" else ""
                }catch(e:Exception){
                    ensureActive()
                    u.lyricStatus="歌词加载失败"
                }
            }
        }
    }
    BackHandler(u.full || u.page!="" || u.sheet!=""){u.back()}
    CompositionLocalProvider(LocalUi provides u){
        Box(Modifier.fillMaxSize()){
            val bg=rememberLayerBackdrop()
            val overlay=rememberLayerBackdrop()
            Box(Modifier.fillMaxSize().layerBackdrop(overlay)){
            Box(Modifier.fillMaxSize().layerBackdrop(bg)){
                PinkFlow(Modifier.fillMaxSize(),moving=!u.full)
                Box(Modifier.fillMaxSize().statusBarsPadding()){
                when(u.page){
                    "设置" -> SettingsPage()
                    "音源管理" -> Sources()
                    "曲目" -> CollectionPage()
                    else -> when(u.tab){0->Discover();1->SearchPage();else->Mine()}
                }
            }
            }
            if(u.page.isEmpty())Dock(bg,Modifier.align(Alignment.BottomCenter))
            AnimatedVisibility(u.full,enter=slideInVertically(tween(350)){it},exit=slideOutVertically(tween(300)){it}){NowPlaying()}
            }
            if(u.sheet.isNotBlank())Sheets(overlay)
        }
    }
}

fun Modifier.glass(bg:Backdrop,shape:Shape=CircleShape,tint:Color=Color.White.copy(.8f))=
    if(android.os.Build.VERSION.SDK_INT<31) clip(shape).background(tint).border(1.dp,Ink.copy(.09f),shape) else border(1.dp,Ink.copy(.09f),shape).drawBackdrop(backdrop=bg,shape={shape},effects={
        vibrancy()
        blur(12.dp.toPx())
        lens(17.dp.toPx(),24.dp.toPx(),true,true)
    },onDrawSurface={drawRect(tint)}).clip(shape)

@Composable fun Label(text:String,size:Int=15,color:Color=Ink,bold:Boolean=false,mod:Modifier=Modifier,lines:Int=1){
    Text(text,mod,color,fontSize=size.sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal,
        lineHeight=(size*1.28).sp,maxLines=lines,overflow=TextOverflow.Ellipsis)
}
@Composable fun Glyph(icon:ImageVector,name:String,size:Int=24,color:Color=Ink,click:()->Unit){
    IconButton(onClick=click){Icon(icon,name,Modifier.size(size.dp),tint=color)}
}
@Composable fun Art(s:Song,m:Modifier){
    if(s.platform=="demo"){
        val res=listOf(R.drawable.art0,R.drawable.art1,R.drawable.art2,R.drawable.art3,R.drawable.art4)
        Image(androidx.compose.ui.res.painterResource(res[demos.indexOf(s).coerceAtLeast(0)]),s.title,m,contentScale=ContentScale.Crop)
        return
    }
    AsyncImage(P.artwork[s.id]?:s.art.ifBlank{R.drawable.logo},s.title,m.background(Panel),
        contentScale=ContentScale.Crop,error=androidx.compose.ui.res.painterResource(R.drawable.logo))
}
@Composable fun Dock(bg:Backdrop,m:Modifier){
    val u=ui
    Row(m.navigationBarsPadding().padding(horizontal=25.dp,vertical=14.dp).height(62.dp),verticalAlignment=Alignment.CenterVertically){
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().glass(bg,tint=Color.White.copy(.82f))){
            val w=maxWidth/3
            val x by animateDpAsState(w*u.tab,spring(stiffness=430f))
            Box(Modifier.offset(x).width(w).fillMaxHeight().padding(3.dp).glass(bg,tint=Color(0xf2ffd7e6)))
            Row{
                listOf(icons.Explore to "发现",icons.Search to "搜索",icons.PersonOutline to "我的").forEachIndexed{i,(icon,title)->
                    val color by animateColorAsState(if(i==u.tab)Accent else Ink)
                    Column(Modifier.weight(1f).fillMaxHeight().clickable{u.tab=i},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        Icon(icon,title,tint=color,modifier=Modifier.size(23.dp))
                        Label(title,11,color,true)
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        val rotation=remember{Animatable(0f)}
        LaunchedEffect(u.playing){while(u.playing){rotation.animateTo(rotation.value+360,tween(20000,easing=LinearEasing))}}
        Box(Modifier.size(60.dp).glass(bg,tint=Color.White.copy(.82f)).clickable{u.words=false;u.full=true}.padding(6.dp)){
            Art(P.current,Modifier.fillMaxSize().graphicsLayer{rotationZ=rotation.value}.clip(CircleShape))
        }
    }
}

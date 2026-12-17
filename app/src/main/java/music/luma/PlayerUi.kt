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
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.abs

// Read the animation clock during drawing, keeping lists and text out of the frame loop.
@Composable fun PinkFlow(modifier:Modifier,moving:Boolean=true,cover:Color=Color(0xffffc4d8)){
    val phase=if(moving){
        rememberInfiniteTransition(label="粉白流光").animateFloat(
            0f,6.2831855f,infiniteRepeatable(tween(22000,easing=LinearEasing)),label="光晕位置")
    }else null
    val blush=lerp(Color(0xffffbad3),cover,.13f)
    Canvas(modifier){
        val t=phase?.value?:0f
        val x=kotlin.math.sin(t)
        val y=kotlin.math.cos(t)
        val w=size.width
        val h=size.height
        val radius=maxOf(w,h*.58f)
        fun glow(color:Color,cx:Float,cy:Float,r:Float){
            drawRect(Brush.radialGradient(listOf(color,color.copy(alpha=0f)),Offset(w*cx,h*cy),radius*r))
        }
        drawRect(Color(0xfffff8fa))
        glow(blush.copy(.89f),.5f+.49f*x,.09f+.12f*y,.86f)
        glow(Color(0xffffc0df),.54f-.55f*x,.59f-.16f*y,.87f)
        glow(Color(0xffffd2c9),.52f+.5f*y,.96f+.08f*x,.79f)
        glow(Color.White,.46f-.44f*y,.31f+.19f*x,.62f)
        glow(Color.White,.5f+.46f*x,.78f-.08f*y,.72f)
    }
}

@Composable fun Aura(bg:LayerBackdrop){
    val c=LocalContext.current
    val s=P.current
    val model=P.artwork[s.id]?:s.art.ifEmpty{R.drawable.logo}
    var hue by remember {mutableStateOf(Color(0xffffc4d8))}
    LaunchedEffect(model){
        val art=c.imageLoader.execute(ImageRequest.Builder(c).data(model).size(64).allowHardware(false).build()).drawable
        val bitmap=art?.toBitmap(16,16)
        hue=if(bitmap==null)Color(0xffffc4d8) else List(256){Color(bitmap.getPixel(it%16,it/16))}
            .maxBy{maxOf(it.red,it.green,it.blue)-minOf(it.red,it.green,it.blue)}
    }
    val color by animateColorAsState(hue,tween(950))
    PinkFlow(Modifier.fillMaxSize().layerBackdrop(bg),cover=color)
}

@Composable fun GlassIcon(bg:Backdrop,icon:ImageVector,name:String,color:Color=Ink,click:()->Unit){
    Box(Modifier.size(40.dp).glass(bg),contentAlignment=Alignment.Center){
        Glyph(icon,name,21,color,click)
    }
}
@Composable fun SongHeader(bg:Backdrop,compact:Boolean){
    val u=ui
    val s=P.current
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()){
        if(compact){
            Art(s,Modifier.size(59.dp).clip(RoundedCornerShape(11.dp)).clickable{u.words=false})
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f).clickable{u.words=!compact}){
            Label(s.title,if(compact)19 else 25,bold=true)
            Label(s.artist,if(compact)15 else 18,Ink.copy(.72f))
        }
        val liked=u.liked(s)
        val pulse=remember(s.id){Animatable(1f)}
        val scope=rememberCoroutineScope()
        IconToggleButton(checked=liked,onCheckedChange={checked->
            u.like(s)
            scope.launch{
                pulse.snapTo(if(checked)1.32f else .85f)
                pulse.animateTo(1f,spring(dampingRatio=.54f,stiffness=470f))
            }
        },modifier=Modifier.size(48.dp)){
            Box(Modifier.size(40.dp).glass(bg),contentAlignment=Alignment.Center){
                Icon(if(liked)icons.Favorite else icons.FavoriteBorder,if(liked)"取消喜欢" else "喜欢",
                    Modifier.size(24.dp).graphicsLayer{scaleX=pulse.value;scaleY=pulse.value},
                    tint=if(liked)HeartRed else Ink)
            }
        }
        Spacer(Modifier.width(5.dp))
        GlassIcon(bg,icons.MoreHoriz,"更多"){u.more(s)}
    }
}
@Composable fun NowPlaying(){
    val u=ui
    val bg=rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(Color.White)){
        Aura(bg)
        Crossfade(u.words,animationSpec=tween(320)){words->
            if(words)LyricsPage(bg) else BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=27.dp)){
                val side=minOf(maxWidth,(maxHeight-250.dp).coerceAtLeast(128.dp),maxHeight*.53f)
                var drag by remember{mutableFloatStateOf(0f)}
                Column(Modifier.fillMaxSize().pointerInput(Unit){
                    detectVerticalDragGestures(onDragStart={drag=0f},onDragEnd={
                        if(drag>85.dp.toPx())u.full=false else if(drag< -65.dp.toPx())u.words=true
                    }){_,dy->drag+=dy}
                }.then(if(maxHeight<400.dp)Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    horizontalAlignment=Alignment.CenterHorizontally){
                    Spacer(Modifier.weight(1.1f))
                    Art(P.current,Modifier.size(side).clip(RoundedCornerShape(17.dp)).clickable{u.words=true})
                    Spacer(Modifier.height(if(this@BoxWithConstraints.maxHeight>620.dp)25.dp else 10.dp))
                    SongHeader(bg,false)
                    Spacer(Modifier.weight(1f))
                    if(P.failure.isNotBlank())Label(P.failure,13,Ink,true,Modifier.padding(vertical=4.dp),2)
                    Transport(bg)
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Transport(bg:Backdrop){
    val u=ui
    val p=P.player
    var seek by remember(P.current){mutableFloatStateOf(-1f)}
    val dur=u.duration.coerceAtLeast(1)
    val pos=if(seek>=0) (seek*dur).toLong() else u.position
    var shuffle by remember{mutableStateOf(p?.shuffleModeEnabled==true)}
    var loop by remember{mutableIntStateOf(p?.repeatMode?:0)}
    Slider(thumb={Box(Modifier.size(9.dp).background(Accent,CircleShape))},
        track={state->
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Ink.copy(.25f))){
                Box(Modifier.fillMaxWidth(state.value).fillMaxHeight().background(Accent))
            }
        },value=(pos.toFloat()/dur).coerceIn(0f,1f),onValueChange={seek=it},
        onValueChangeFinished={p?.seekTo((dur*seek).toLong().coerceAtLeast(0));seek=-1f},
        colors=SliderDefaults.colors(thumbColor=Ink,activeTrackColor=Ink,inactiveTrackColor=Ink.copy(.25f)),
        modifier=Modifier.fillMaxWidth().height(36.dp))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        Label(clock(pos),13,Ink.copy(.76f))
        Row(Modifier.glass(bg).clickable{u.sheet="音质"}.padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(icons.GraphicEq,null,Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Label(P.format.substringBefore(" · ").ifBlank{"音质"},12,bold=true)
        }
        Label("-"+clock(dur-pos),13,Ink.copy(.76f))
    }
    Row(Modifier.fillMaxWidth().height(84.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
        Glyph(if(shuffle)icons.Shuffle else if(loop==1)icons.RepeatOne else if(loop==2)icons.Repeat else icons.TrendingFlat,"播放顺序",22){
            when{shuffle->{shuffle=false;loop=1};loop==1->loop=2;loop==2->loop=0;else->shuffle=true}
            p?.shuffleModeEnabled=shuffle;p?.repeatMode=loop
            u.context.notice(if(shuffle)"随机播放" else listOf("顺序播放","单曲循环","列表循环")[loop])
        }
        Glyph(icons.FastRewind,"上一首",39){if(p?.hasPreviousMediaItem()==true)p.seekToPreviousMediaItem() else p?.seekTo(0)}
        Icon(if(u.playing)icons.Pause else icons.PlayArrow,"播放或暂停",Modifier.size(62.dp).clickable{P.toggle()})
        Glyph(icons.FastForward,"下一首",39){if(p?.hasNextMediaItem()==true)p.seekToNextMediaItem() else p?.seekTo(0,0)}
        Glyph(icons.VolumeUp,"音量",23){u.sheet="音量"}
    }
    Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.SpaceEvenly){
        Glyph(icons.Subtitles,"歌词",22,Dim){u.words=true}
        Glyph(icons.QueueMusic,"队列",24,Dim){u.sheet="播放队列"}
        Glyph(icons.Alarm,"定时关闭",22,if(P.sleepUntil>0)Accent else Dim){u.sheet="定时关闭"}
    }
}
@Composable fun LyricsPage(bg:Backdrop){
    val u=ui
    val lines=u.lines
    val time=u.position+(u.pref("offset","0").toLongOrNull()?:0L)
    val index=lines.indexOfLast{it.ms<=time}.coerceAtLeast(0)
    val size=u.pref("font","31").toInt()
    val state=rememberLazyListState()
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=23.dp).padding(top=22.dp)){
        SongHeader(bg,true)
        if(lines.isEmpty()){
            Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                Label(u.lyricStatus.ifBlank{"暂无歌词"},17,Dim)
                if(P.current.remote && u.lyricStatus!="正在加载歌词…"){
                    TextButton(onClick={u.lyricRetry++}){Text("重新加载")}
                }
                TextButton(onClick={u.words=false}){Text("返回播放器")}
            }
        }else{
            BoxWithConstraints(Modifier.fillMaxSize()){
                val inset=maxHeight*.31f
                LaunchedEffect(index,lines){state.animateScrollToItem(index)}
                LazyColumn(Modifier.fillMaxSize(),state,contentPadding=PaddingValues(top=inset,bottom=maxHeight*.62f)){
                    itemsIndexed(lines){i,line->
                        val d=abs(i-index)
                        val alpha by animateFloatAsState(if(d==0)1f else if(d==1).49f else .26f,tween(310))
                        val blur by animateDpAsState(if(d==0)0.dp else if(d==1)1.dp else 2.7.dp)
                        Column(Modifier.fillMaxWidth().blur(blur).alpha(alpha).clickable{
                            P.player?.seekTo((line.ms-u.pref("offset","0").toLong()).coerceAtLeast(0))
                        }.padding(vertical=17.dp)){
                            val text=buildAnnotatedString{
                                if(d==0 && line.words.isNotEmpty())line.words.forEach{(ms,word)->
                                    withStyle(SpanStyle(color=if(time>=ms)Ink else Dim)){append(word)}
                                }else append(line.text)
                            }
                            Text(text,fontWeight=FontWeight.ExtraBold,fontSize=size.sp,lineHeight=(size*1.13).sp,color=Ink)
                            if(u.pref("translate")!="off" && line.translation.isNotEmpty())
                                Label(line.translation,17,Ink.copy(.78f),true,Modifier.padding(top=5.dp),4)
                        }
                    }
                }
            }
        }
    }
}

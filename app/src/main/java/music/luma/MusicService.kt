package music.luma

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

object Playback {
    var current by mutableStateOf(demos.first())
    var queue by mutableStateOf(demos)
    var player by mutableStateOf<Player?>(null)
    var format by mutableStateOf("")
    var sleepUntil by mutableLongStateOf(0L)
    var preference by mutableStateOf("auto")
    var active by mutableStateOf("")
    var capabilities by mutableStateOf("{}")
    val overrides=ConcurrentHashMap<String,String>()
    val artwork=mutableStateMapOf<String,String>()
    fun supports(song:Song,action:String):Boolean {
        val a=JSONObject(capabilities).optJSONObject(song.platform)?.optJSONArray("actions")?:return false
        return (0 until a.length()).any{a.optString(it)==action}
    }
    fun available(song:Song):List<String>{
        val a=JSONObject(capabilities).optJSONObject(song.platform)?.optJSONArray("qualitys")?:return emptyList()
        return (0 until a.length()).map{a.getString(it)}.filter { it in qualities && (song.types.isEmpty() || it in song.types) }
    }
    fun toggle(){
        player?.apply {
            if(isPlaying || (playWhenReady && playbackState==Player.STATE_BUFFERING)) pause()
            else {
                if(playbackState==Player.STATE_IDLE) prepare()
                if(playbackState==Player.STATE_ENDED) seekTo(0,0)
                play()
            }
        }
    }
    fun play(songs:List<Song>,s:Song,position:Long=0,auto:Boolean=true){
        if(songs.isEmpty())return
        val p=player?:return
        queue=songs
        current=s
        p.setMediaItems(songs.map {
            MediaItem.Builder().setMediaId(it.id)
                .setUri(if(it.remote)"luma://track/"+Uri.encode(it.id) else it.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist)
                    .setAlbumTitle(it.album).setArtworkUri(it.art.takeIf(String::isNotBlank)?.let(Uri::parse)).build()).build()
        },songs.indexOf(s).coerceAtLeast(0),position)
        p.playWhenReady=auto
        if(auto)p.prepare()
    }
}

fun Context.notice(message:String) {
    android.os.Handler(mainLooper).post { Toast.makeText(applicationContext,message,Toast.LENGTH_SHORT).show() }
}
@androidx.annotation.OptIn(UnstableApi::class)
class MusicService:MediaSessionService(){
    private lateinit var session:MediaSession
    private lateinit var exo:ExoPlayer
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val state by lazy{getSharedPreferences("playback",0)}
    private val writer=Dispatchers.IO.limitedParallelism(1)
    private val file by lazy{File(filesDir,"queue.json")}
    private val failures=ConcurrentHashMap<String,MutableSet<String>>()
    private val last=ConcurrentHashMap<String,String>()
    private fun resolve(spec:DataSpec):DataSpec {
        if(spec.uri.scheme!="luma")return spec
        val s=Playback.queue.find{it.id==spec.uri.lastPathSegment}?:throw IOException("队列已变更")
        val source=Playback.active
        if(source.isBlank() || !Playback.supports(s,"musicUrl"))throw IOException("请在音源管理中启用支持该平台的音源")
        val order=qualityOrder(Playback.available(s),Playback.overrides[s.id]?:Playback.preference,
            getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
        for(q in order){
            if(failures[s.id]?.contains(q)==true)continue
            val url=try { runBlocking { execute(source,s,type=q) as String } }
                catch(e:InterruptedException){ throw IOException(e) } catch(e:Exception){continue}
            if(!url.startsWith("https://")) continue
            last[s.id]=q
            if(q!=order.first())notice("已切换至 ${qualities[q]}")
            return spec.withUri(Uri.parse(url))
        }
        throw IOException("当前音源没有可用的 HTTPS 音频")
    }
    override fun onCreate(){
        super.onCreate()
        val factory=ResolvingDataSource.Factory(DefaultDataSource.Factory(this)){resolve(it)}
        exo=ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build().apply{
            setAudioAttributes(AudioAttributes.DEFAULT,true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
        }
        session=MediaSession.Builder(this,exo).setSessionActivity(PendingIntent.getActivity(this,0,
            Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)).build()
        Playback.player=exo
        exo.addListener(object:Player.Listener{
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                val s=Playback.queue.find{it.id==mediaItem?.mediaId}?:return
                Playback.current=s
                Playback.format=""
                failures.clear()
                last.clear()
                val copy=Playback.queue
                scope.launch(writer){
                    val temp=File(filesDir,"queue.tmp")
                    temp.writeText(JSONArray(copy.map{it.json}).toString())
                    temp.renameTo(file)
                }
            }
            override fun onIsPlayingChanged(isPlaying:Boolean){
                if(isPlaying){
                    val s=Playback.current
                    scope.launch { database.library().save(Entry(HISTORY,s.id,s.json)) }
                } else savePosition()
            }
            override fun onPlayerError(error:PlaybackException){
                val s=Playback.current
                val q=last.remove(s.id)
                if(q!=null){
                    val failed=failures.getOrPut(s.id){ConcurrentHashMap.newKeySet()}
                    failed.add(q)
                    if(Playback.available(s).any{it !in failed}){
                        exo.prepare()
                        return
                    }
                }
                failures.clear()
                notice(if(s.remote)"播放失败，请检查网络、音源和可用音质" else "无法读取音频，请重新导入")
            }
        })
        val songs=runCatching{
            val arr=JSONArray(file.readText())
            List(arr.length()){Song(arr.getString(it))}
        }.getOrNull()?.takeIf{it.isNotEmpty()}?:demos
        Playback.play(songs,songs.find{it.id==state.getString("id","")}?:songs.first(),state.getLong("ms",0),false)
        scope.launch{
            while(isActive){
                delay(1000)
                if(Playback.sleepUntil in 1..System.currentTimeMillis()){
                    exo.pause()
                    Playback.sleepUntil=0
                }
                exo.audioFormat?.let{f->
                    val mime=f.sampleMimeType?.substringAfter("/")?.uppercase()?.replace("MP4A-LATM","AAC")
                    val bits=when(f.pcmEncoding){C.ENCODING_PCM_16BIT->16;C.ENCODING_PCM_24BIT->24;C.ENCODING_PCM_32BIT->32;else->null}
                    Playback.format=listOfNotNull(mime,if(f.bitrate>0)"${f.bitrate/1000} kbps" else null,
                        if(f.sampleRate>0)"${f.sampleRate/1000f} kHz" else null,bits?.let{"$it bit"}).joinToString(" · ")
                }
                if(exo.isPlaying && exo.currentPosition/1000%5==0L)savePosition()
            }
        }
    }
    private fun savePosition(){
        state.edit().putString("id",exo.currentMediaItem?.mediaId).putLong("ms",exo.currentPosition).apply()
    }
    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
    override fun onDestroy(){
        savePosition()
        scope.cancel()
        Playback.player=null
        session.release()
        exo.release()
        super.onDestroy()
    }
}

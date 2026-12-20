package music.luma

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*
import kotlinx.coroutines.*
import music.luma.coverflow.CoverFlowController
import music.luma.coverflow.Media3CoverFlowController
import org.json.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

object Playback {
    var current by mutableStateOf(demos.first())
    var queue by mutableStateOf(demos)
    internal val coverFlowEngine = Media3CoverFlowController { queue }
    val coverFlow: CoverFlowController get() = coverFlowEngine
    var player by mutableStateOf<Player?>(null)
    var failure by mutableStateOf("")
    var format by mutableStateOf("")
    var sleepUntil by mutableLongStateOf(0L)
    var preference by mutableStateOf("auto")
    var active by mutableStateOf("")
    var capabilities by mutableStateOf("{}")
    val overrides = TrackQuality { active }
    val artwork=mutableStateMapOf<String,String>()
    internal fun updateSource(settings: Preferences) {
        val next = settings[stringPreferencesKey("active")].orEmpty()
        val switching = active.isNotBlank() && next != active
        preference = settings[stringPreferencesKey("quality")] ?: "auto"
        capabilities = settings[stringPreferencesKey("caps")].orEmpty().ifBlank { "{}" }
        active = next
        if (switching) {
            artwork.clear()
            val p = player ?: return
            if (current.remote) play(queue, current, p.currentPosition.coerceAtLeast(0),
                active.isNotEmpty() && p.playWhenReady, p.currentMediaItemIndex)
        }
    }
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
                if(playbackState==Player.STATE_IDLE) { failure=""; prepare() }
                if(playbackState==Player.STATE_ENDED) seekTo(0,0)
                play()
            }
        }
    }
    fun play(songs:List<Song>,s:Song,position:Long=0,auto:Boolean=true,index:Int=songs.indexOf(s)){
        if(songs.isEmpty())return
        val p=player?:return
        failure=""
        queue=songs
        current=s
        p.setMediaItems(songs.map {
            MediaItem.Builder().setMediaId(it.id)
                .setUri(if(it.remote)"luma://track/"+Uri.encode(it.id) else it.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).setArtist(it.artist)
                    .setAlbumTitle(it.album).setArtworkUri(it.art.takeIf(String::isNotBlank)?.let(Uri::parse)).build()).build()
        },index.coerceIn(songs.indices),position)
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
    private val store by lazy { PlaybackStore(this) }
    private val failures=ConcurrentHashMap<String,MutableSet<String>>()
    private val last=ConcurrentHashMap<String,String>()
    private fun resolve(spec:DataSpec):DataSpec {
        if(spec.uri.scheme!="luma")return spec
        val s=Playback.queue.find{it.id==spec.uri.lastPathSegment}?:throw IOException("队列已变更")
        val source=Playback.active
        if(source.isBlank() || !Playback.supports(s,"musicUrl"))throw SourceFailure("请在音源管理中启用支持该平台的音源")
        val order=qualityOrder(Playback.available(s),Playback.overrides[s.id]?:Playback.preference,
            getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
        if(order.isEmpty())throw SourceFailure("歌曲与音源没有共同音质")
        var reason="没有其他可用音质"
        for(q in order){
            if(failures[s.id]?.contains(q)==true)continue
            val resolved=try {
                streamSpec(spec,runBlocking { execute(source,s,type=q) })
            } catch(e:InterruptedException){
                throw IOException(e)
            } catch(e:Exception){
                reason="$q · "+scriptFailure(e)
                continue
            }
            last[s.id]=q
            if(q!=order.first())notice("已切换至 ${qualities[q]}")
            return resolved
        }
        throw SourceFailure(reason)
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
        Playback.overrides.attach(this)
        store.restoreControls(exo)
        Playback.player=exo
        Playback.coverFlowEngine.attach(exo)
        val resume = runCatching { store.restore() }.getOrElse {
            notice("播放队列读取失败，已保留原记录")
            ResumePoint(demos, 0, 0)
        }
        Playback.play(resume.songs, resume.songs[resume.index], resume.position, false, resume.index)
        scope.launch {
            observeSettings { notice("设置读取失败，正在重试") }.collect { Playback.updateSource(it) }
        }
        exo.addListener(object:Player.Listener{
            override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                val s=Playback.queue.getOrNull(exo.currentMediaItemIndex)
                    ?.takeIf { it.id == mediaItem?.mediaId }
                    ?: Playback.queue.find { it.id == mediaItem?.mediaId } ?: return
                Playback.current=s
                Playback.format=""
                Playback.failure=""
                failures.clear()
                last.clear()
                // Restoration happens before this listener is attached. Only a later
                // playlist replacement may supersede an unreadable saved queue.
                savePosition(playlistChanged = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo, reason: Int) = savePosition()
            override fun onRepeatModeChanged(repeatMode: Int) = store.saveControls(exo)
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = store.saveControls(exo)
            override fun onVolumeChanged(volume: Float) = store.saveControls(exo)
            override fun onIsPlayingChanged(isPlaying:Boolean){
                if(isPlaying){
                    Playback.failure=""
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
                    val order=qualityOrder(Playback.available(s),Playback.overrides[s.id]?:Playback.preference,
                        getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered)
                    if(order.dropWhile{it!=q}.drop(1).any{it !in failed}){
                        exo.prepare()
                        return
                    }
                }
                failures.clear()
                Playback.failure=if(s.remote) {
                    val stage=if(q==null)"" else "$q · "
                    "${s.platform} · $stage"+playbackFailure(error)
                } else "无法读取音频，请重新导入"
                notice(Playback.failure)
            }
        })
        scope.launch{
            var elapsed = 0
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
                if (exo.isPlaying && ++elapsed >= 5) {
                    savePosition()
                    elapsed = 0
                }
            }
        }
    }
    private fun savePosition(playlistChanged: Boolean = false){
        val index = exo.currentMediaItemIndex
        if (Playback.queue.getOrNull(index)?.id != exo.currentMediaItem?.mediaId) return
        store.save(Playback.queue, index, exo.currentPosition, playlistChanged)
    }
    override fun onGetSession(controllerInfo:MediaSession.ControllerInfo)=session
    override fun onDestroy(){
        savePosition()
        scope.cancel()
        Playback.coverFlowEngine.detach(exo)
        if (Playback.player === exo) Playback.player=null
        session.release()
        exo.release()
        super.onDestroy()
    }
}

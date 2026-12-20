package music.luma

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

val Context.prefs by preferencesDataStore(name="luma")

// Keep the last good settings while storage is unavailable. Cancellation stops the retry delay.
internal fun Context.observeSettings(onFirstFailure: () -> Unit = {}) = prefs.data.retryWhen { error, attempt ->
    if (error !is IOException) return@retryWhen false
    if (attempt == 0L) onFirstFailure()
    delay(250L shl attempt.coerceAtMost(6).toInt()) // 250 ms, 500 ms, …, at most 16 s
    true
}

const val LOCAL="本地音乐"
const val HISTORY="最近播放"
const val LIKED="我喜欢的音乐"

data class Song(val json:String) {
    val data=JSONObject(json)
    val title=data.optString("name")
    val artist=data.optString("singer")
    val platform=data.optString("source")
    val remote=platform=="wy" || platform=="tx"
    val id=platform+":"+data.optString("songmid")
    val art=data.optString("img")
    val duration=data.optLong("duration")
    val uri=data.optString("uri")
    val album=data.optString("albumName")
    val types=data.optJSONObject("_types")?.keys()?.asSequence()?.toList().orEmpty()
}
fun song(name:String,artist:String,uri:String,art:String,duration:Long,source:String="local",album:String="") =
    Song(JSONObject().put("name",name).put("singer",artist).put("songmid",uri).put("uri",uri)
        .put("duration",duration).put("source",source).put("img",art).put("albumName",album).toString())

val demos=listOf("Into the Quiet","日落之前","Velvet Sky","潮汐来信","After Hours").mapIndexed { i,title ->
    val base="android.resource://${BuildConfig.APPLICATION_ID}/"
    song(title,listOf("Luma Ensemble","暮色电台","Nocturne","澄海","Luma Ensemble")[i],
        base+"raw/demo"+i,base+"drawable/art"+i,42000,"demo","Horizon · 试听")
}
fun demoLines(s:Song):List<Line> {
    val phrases=listOf("Below a silver moon","The last light turns to gold","Under a velvet sky","A letter from the tide","After the city sleeps")
    val chinese=listOf("银色月光下","最后一缕光化作金色","在天鹅绒般的夜空下","潮水捎来一封信","城市入睡以后")
    val index=demos.indexOf(s).coerceAtLeast(0)
    return listOf(phrases[index] to chinese[index],"We left the lights behind" to "我们把灯火留在身后",
        "The ocean kept our time" to "大海为我们打着节拍","Let the night unfold" to "让夜色缓缓铺开",
        "We drift where rivers go" to "我们随河流漂向远方","Every little sound" to "每一声轻响",
        "Finds its way back home" to "都找到了归途", phrases[index] to chinese[index]).mapIndexed { i,(en,zh) ->
        Line(i*5000L,en,zh,en.split(" ").mapIndexed{j,w->i*5000L+j*780L to "$w "})
    }
}
fun Context.localSong(uri:Uri):Song {
    val m=MediaMetadataRetriever()
    try {
        m.setDataSource(this,uri)
        val art=m.embeddedPicture?.let {
            val f=File(filesDir,"cover-"+uri.hashCode()+".jpg")
            f.writeBytes(it)
            Uri.fromFile(f).toString()
        }.orEmpty()
        return song(m.extractMetadata(7)?:uri.lastPathSegment.orEmpty().substringAfterLast('/'),
            m.extractMetadata(2)?:"未知歌手",uri.toString(),art,m.extractMetadata(9)?.toLongOrNull()?:0,
            album=m.extractMetadata(1).orEmpty())
    } finally { m.release() }
}

@Entity(primaryKeys=["shelf","id"])
data class Entry(val shelf:String,val id:String,val json:String,val added:Long=System.currentTimeMillis())
@Dao interface Library {
    @Query("SELECT * FROM Entry ORDER BY added DESC") fun entries():Flow<List<Entry>>
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(entry:Entry)
    @Query("DELETE FROM Entry WHERE shelf=:shelf AND id=:id") suspend fun remove(shelf:String,id:String)
    @Query("DELETE FROM Entry WHERE shelf=:shelf") suspend fun clear(shelf:String)
}
// Store the v1 baseline for future migrations. Never silently recreate a user's library.
@Database(entities=[Entry::class],version=1,exportSchema=true)
abstract class MusicDatabase:RoomDatabase() { abstract fun library():Library }
val Context.database:MusicDatabase get() = synchronized(MusicDatabase::class.java) {
    db ?: Room.databaseBuilder(applicationContext,MusicDatabase::class.java,"music.db").build().also { db=it }
}
private var db:MusicDatabase?=null
fun JSONArray.objects()=(0 until length()).mapNotNull{optJSONObject(it)}


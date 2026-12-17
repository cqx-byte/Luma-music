package music.luma

import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.IOException

internal fun parseTimedLyrics(value:Any):List<Line> {
    val root=when(value){
        is JSONObject -> value
        is String -> if(value.trimStart().startsWith("{")) runCatching{JSONObject(value)}.getOrNull() else null
        else -> null
    }
    if(root==null)return lyrics(value as? String ?: "")
    val data=root.optJSONObject("data")?:root
    fun field(key:String):String = when(val part=data.opt(key)){
        is String -> part
        is JSONObject -> part.opt("lyric") as? String ?: ""
        else -> ""
    }
    val translation=field("tlyric").ifBlank{field("trans")}
    for(key in listOf("lxlyric","lyric","lrc","data")){
        val raw=field(key)
        if(raw.isBlank())continue
        val lines=runCatching{lyrics(raw,translation)}.getOrNull()
        if(!lines.isNullOrEmpty())return lines
    }
    return emptyList()
}

internal fun platformLyrics(song:Song, fetch:(String,String)->String=::get):List<Line>{
    val id=song.data.getString("songmid")
    val response=when(song.platform){
        "wy" -> {
            require(id.matches(Regex("[0-9]+")))
            JSONObject(fetch("https://music.163.com/api/song/lyric?id=$id&lv=-1&kv=-1&tv=-1","https://music.163.com/"))
        }
        "tx" -> {
            require(id.matches(Regex("[a-zA-Z0-9]+")))
            JSONObject(fetch("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?format=json&nobase64=1&songmid=$id","https://y.qq.com/"))
        }
        else -> return emptyList()
    }
    if(response.optInt("code",-1)!=(if(song.platform=="wy")200 else 0) || response.optInt("retcode",0)!=0)
        throw IOException("歌词服务暂不可用")
    return parseTimedLyrics(response)
}

internal suspend fun loadTimedLyrics(script:(suspend ()->Any)?,fallback:()->List<Line>):List<Line>{
    if(script!=null){
        val lines=try {
            withTimeoutOrNull(4500){parseTimedLyrics(script())}
        } catch(e:Exception){
            currentCoroutineContext().ensureActive()
            null
        }
        if(!lines.isNullOrEmpty())return lines
    }
    return withContext(Dispatchers.IO){fallback()}
}

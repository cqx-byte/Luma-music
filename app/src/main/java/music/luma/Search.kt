package music.luma

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

val http=OkHttpClient.Builder().callTimeout(14,TimeUnit.SECONDS).build()
fun get(url:String,origin:String=""):String {
    val request=Request.Builder().url(url).apply {
        if(origin.isNotEmpty()) header("Referer",origin)
    }.build()
    return http.newCall(request).execute().use {
        check(it.isSuccessful) { "HTTP ${it.code}" }
        it.body!!.string()
    }
}
fun search(query:String, source:String):List<Song> {
    val q=URLEncoder.encode(query,"UTF-8")
    val wy=source=="wy"
    val items=if(wy) JSONObject(get("https://music.163.com/api/search/get?s=$q&type=1&offset=0&limit=30","https://music.163.com/"))
        .getJSONObject("result").optJSONArray("songs")
    else JSONObject(get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&w=$q&p=1&n=30","https://y.qq.com/"))
        .getJSONObject("data").getJSONObject("song").optJSONArray("list")
    val found=items?.objects().orEmpty()
    if(wy && found.isNotEmpty()){
        val ids=found.joinToString(","){it.getLong("id").toString()}
        val rich=runCatching{JSONObject(get("https://music.163.com/api/song/detail/?ids=%5B$ids%5D","https://music.163.com/"))
            .getJSONArray("songs").objects()}.getOrNull()
        if(rich?.size==found.size)return parseSongs(rich,true)
    }
    return parseSongs(found,wy)
}

fun chart()=parseSongs(JSONObject(get("https://music.163.com/api/playlist/detail?id=3778678","https://music.163.com/"))
    .getJSONObject("result").getJSONArray("tracks").objects().take(60),true)

fun parseSongs(items:List<JSONObject>,wy:Boolean):List<Song> =
    items.map { item ->
        val source=if(wy)"wy" else "tx"
        val album=item.optJSONObject("album")
        val mid=item.optString("albummid")
        val duration=if(wy)item.optLong("duration") else item.optLong("interval")*1000
        val artists=item.optJSONArray(if(wy)"artists" else "singer")?.objects()?.joinToString("、"){it.optString("name")}
        val types=JSONObject()
        if(!wy) {
            for((k,v) in mapOf("128k" to "size128","320k" to "size320","flac" to "sizeflac","flac24bit" to "sizehires"))
                if(item.optLong(v)>0) types.put(k,JSONObject().put("size",item.optLong(v)))
        } else {
            for((k,v) in mapOf("128k" to "lMusic","320k" to "hMusic","flac" to "sqMusic","flac24bit" to "hrMusic"))
                item.optJSONObject(v)?.let { types.put(k,it) }
        }
        val art=if(wy)album?.optString("picUrl").orEmpty().replace("http://","https://")
            else "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg"
        val result=JSONObject()
        for(key in listOf("id","songid","albummid","strMediaMid","media_mid","copyrightId","mid"))
            if(item.has(key))result.put(key,item.get(key))
        Song(result.put("source",source).put("name",item.optString(if(wy)"name" else "songname"))
            .put("songmid",item.get(if(wy)"id" else "songmid")).put("singer",artists.orEmpty())
            .put("albumId",if(wy) album?.opt("id") else mid).put("albumName",album?.optString("name")?:item.optString("albumname"))
            .put("img",art).put("duration",duration).put("interval",clock(duration))
            .put("_types",types).put("types",JSONArray(types.keys().asSequence().map{JSONObject().put("type",it)}.toList())).toString())
    }

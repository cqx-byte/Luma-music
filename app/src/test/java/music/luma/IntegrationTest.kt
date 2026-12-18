package music.luma

import android.content.*
import android.net.Uri
import android.os.Looper
import androidx.media3.datasource.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import androidx.datastore.preferences.core.stringPreferencesKey
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class IntegrationTest {
    @Test fun switchAndRetainSources(){
        val app=RuntimeEnvironment.getApplication()
        runBlocking{
            withTimeout(10000){
                val ui=Ui(app,this)
                val a=Entry("源","first","""{"name":"A"}""")
                val b=Entry("源","second","""{"name":"B","old":"first"}""")
                val key=stringPreferencesKey("active")
                val caps=stringPreferencesKey("caps")
                fun init(id:String)=JSONObject().put(id,JSONObject("""{"actions":["musicUrl"],"qualitys":["128k"]}"""))
                ui.library.save(a)
                ui.library.save(b)
                ui.switchSource(a){init(it)}
                check(runCatching{ui.switchSource(b){JSONObject()}}.isFailure)
                check(app.prefs.data.first()[key]==a.id)
                ui.switchSource(b){init(it)}
                val prefs=app.prefs.data.first()
                check(prefs[key]==b.id && JSONObject(prefs[caps]!!).has(b.id))
                val saved=ui.library.entries().first().filter{it.shelf=="源"}
                check(saved.size==2 && saved.all{JSONObject(it.json).has("sources")})
                ui.switchSource(saved.single{it.id==a.id}){init(it)}
                check(app.prefs.data.first()[key]==a.id)
                ui.activate("","{}")
                check(app.prefs.data.first()[key]=="" && ui.library.entries().first().size==2)
            }
        }
    }

    @Test fun streamFormats(){
        val req=DataSpec.Builder().setUri("luma://track/wy%3A123").setPosition(99L).build()
        val url="https://example.invalid/a?sig=abc%2Bdef"
        for(raw in listOf(url,"  $url ",url.removePrefix("https:"),url.replace("https:","http:"),
            JSONObject().put("url",url),JSONObject().put("data",url))){
            val result=streamSpec(req,raw)
            check(result.uri.toString()==url)
            check(result.position==99L)
        }
        val headers=JSONObject().put("User-Agent","Luma").put("Referer","https://example.invalid/")
            .put("Cookie","sensitive").put("Origin","fake\r\nX-Test: value")
        val nested=JSONObject().put("data",JSONObject().put("url",url).put("headers",headers))
        check(streamSpec(req,nested).httpRequestHeaders==mapOf("User-Agent" to "Luma","Referer" to "https://example.invalid/"))
    }

    @Test fun safeErrors(){
        val spec=DataSpec(Uri.parse("luma://track/wy%3A123"))
        for(bad in listOf(JSONObject.NULL,"file:///data/test","content://abc","https://x:y@example.com","")){
            check(runCatching{streamSpec(spec,bad)}.exceptionOrNull() is SourceFailure)
        }
        val reason=scriptFailure(Exception("HTTP 403 CERU_KEY-do_not_display"))
        check("拒绝" in reason && "CERU" !in reason)
    }

    @Test fun openSamples(){
        val app=RuntimeEnvironment.getApplication()
        for(song in demos){
            val ds=DefaultDataSource.Factory(app).createDataSource()
            try {
                ds.open(DataSpec(Uri.parse(song.uri)))
                val header=ByteArray(12)
                check(ds.read(header,0,12)==12)
                check(String(header,4,4)=="ftyp")
            } finally { ds.close() }
        }
    }

    @Test fun lxBridge(){
        val app=RuntimeEnvironment.getApplication()
        val service=Robolectric.buildService(ScriptService::class.java).create()
        val binder=service.get().onBind(Intent())
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app,ScriptService::class.java),binder)
        app.scriptFile("test").writeText(File("../tests/fixture.js").readText())
        val job=CoroutineScope(Dispatchers.IO).async{
            val init=app.execute("test")
            check(init is JSONObject){init.toString()}
            check(init.getJSONObject("wy").getJSONArray("qualitys").length()==3)
            val song=Song("""{"source":"wy","songmid":123}""")
            check(app.execute("test",song,type="320k")=="https://example.invalid/wy/123/320k")
            app.scriptFile("test").appendText("""
                lx.on('request', async () => {
                    const {buffer,crypto,zlib}=lx.utils
                    const key=crypto.randomBytes(16)
                    const data=await zlib.inflate(await zlib.deflate(buffer.from('Luma')))
                    if(crypto.aesEncrypt(data,'aes-128-cbc',key,key).length!==16)throw Error('AES')
                    await new Promise(resolve=>setTimeout(resolve,10))
                    return {tlyric:buffer.bufToString(data)+'你好'}
                })
            """)
            check((app.execute("test",song,"lyric") as JSONObject).getString("tlyric").endsWith("Luma你好"))
            app.scriptFile("test").appendText("""
                lx.on('request', async () => ({url:'https://example.invalid/audio',headers:{Referer:'https://example.invalid/'}}))
            """)
            val result=streamSpec(DataSpec(Uri.parse("luma://track/wy%3A123")),app.execute("test",song))
            check(result.uri.host=="example.invalid" && result.httpRequestHeaders.containsKey("Referer"))
            app.scriptFile("test").appendText("""
                lx.on('request', async () => {throw Error('LX_HTTP_403')})
            """)
            val failure=runCatching{app.execute("test",song)}.exceptionOrNull()
            check(failure!=null && scriptFailure(failure)=="音源接口返回 HTTP 403"){failure.toString()}
        }
        val limit=System.nanoTime()+12_000_000_000L
        while(!job.isCompleted && System.nanoTime()<limit){
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(10)
        }
        check(job.isCompleted)
        runBlocking{job.await()}
        service.destroy()
    }
}

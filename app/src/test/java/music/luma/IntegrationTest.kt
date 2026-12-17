package music.luma

import android.content.*
import android.net.Uri
import android.os.Looper
import androidx.media3.datasource.*
import kotlinx.coroutines.*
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

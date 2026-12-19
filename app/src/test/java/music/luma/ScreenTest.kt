package music.luma

import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.MotionEvent
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w400dp-h890dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @Test fun launch(){
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val app=RuntimeEnvironment.getApplication()
        val service=Robolectric.buildService(MusicService::class.java).create()
        val name=android.content.ComponentName(app,MusicService::class.java)
        val binder=service.get().onBind(android.content.Intent("androidx.media3.session.MediaSessionService"))
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(name,binder)
        val activity=Robolectric.buildActivity(MainActivity::class.java).setup()
        val view=activity.get().window.decorView
        val looper=Shadows.shadowOf(Looper.getMainLooper())
        fun tap(x:Float,y:Float){
            val now=android.os.SystemClock.uptimeMillis()
            for (a in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val e=MotionEvent.obtain(now,now+a*30L,a,view.width*x,view.height*y,0)
                view.dispatchTouchEvent(e)
                e.recycle()
            }
        }
        fun capture(page:String,frames:Int=22):Bitmap{
            repeat(frames){looper.idleFor(Duration.ofMillis(80));Thread.sleep(60)}
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            var result=-1
            PixelCopy.request(activity.get().window,bitmap,{result=it},android.os.Handler(Looper.getMainLooper()))
            looper.idleFor(Duration.ofMillis(100))
            check(result==PixelCopy.SUCCESS)
            File("build/$page.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            return bitmap
        }
        fun hasHeart(image:Bitmap,x:Float,y:Float):Boolean {
            val cx=(image.width*x).toInt()
            val cy=(image.height*y).toInt()
            var red=0
            for(i in cx-50..cx+50)for(j in cy-50..cy+50){
                val pixel=image.getPixel(i,j)
                if(android.graphics.Color.red(pixel)>210 && android.graphics.Color.green(pixel)<55 &&
                    android.graphics.Color.blue(pixel)<94)red++
            }
            return red>350
        }
        capture("scramble",3)
        capture("turn",5)
        val solved=capture("solved",12)
        check(android.graphics.Color.green(solved.getPixel(view.width/2,view.height/2-100))>220)
        capture("home")
        kotlinx.coroutines.runBlocking{
            for(id in listOf("one","two")){
                app.scriptFile(id).writeText(File("../tests/fixture.js").readText())
                app.database.library().save(Entry("源",id,"""{"name":"测试音源 $id","author":"Luma","sources":{}}"""))
            }
        }
        val scripts=Robolectric.buildService(ScriptService::class.java).create()
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            android.content.ComponentName(app,ScriptService::class.java),scripts.get().onBind(android.content.Intent()))
        tap(.64f,.945f)
        capture("mine",12)
        tap(.25f,.367f)
        capture("sources",10)
        tap(.43f,.5f)
        capture("selected",14)
        check(Playback.active=="two"){Playback.active}
        tap(.43f,.622f)
        capture("switched",14)
        check(Playback.active=="one"){Playback.active}
        activity.get().onBackPressedDispatcher.onBackPressed()
        looper.idleFor(Duration.ofMillis(250))
        activity.get().onBackPressedDispatcher.onBackPressed()
        capture("returned",10)
        tap(.86f,.94f)
        val before=capture("before")
        tap(.76f,.60f)
        val liked=capture("player")
        check(!hasHeart(before,.76f,.60f) && hasHeart(liked,.76f,.60f))
        // Default sakura theme is FIXED and paused here, so heavy background motion stops cleanly.
        tap(.5f,.35f)
        check(hasHeart(capture("lyrics"),.77f,.06f))
        tap(.77f,.06f)
        check(!hasHeart(capture("unliked"),.77f,.06f))
        activity.pause().stop().destroy()
        scripts.destroy()
        service.destroy()
    }
}

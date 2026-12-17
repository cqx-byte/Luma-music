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
        fun capture(page:String){
            repeat(22){looper.idleFor(Duration.ofMillis(80));Thread.sleep(60)}
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            var result=-1
            PixelCopy.request(activity.get().window,bitmap,{result=it},android.os.Handler(Looper.getMainLooper()))
            looper.idleFor(Duration.ofMillis(100))
            check(result==PixelCopy.SUCCESS)
            File("build/$page.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        capture("home")
        tap(.86f,.94f)
        capture("player")
        tap(.5f,.35f)
        capture("lyrics")
        activity.pause().stop().destroy()
        service.destroy()
    }
}

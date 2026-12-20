package music.luma

import android.os.Looper
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

// Use a fresh JVM so the process-wide preferences delegate has no cached settings.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceRecoveryTest {
    private fun awaitState(description: String, condition: () -> Boolean) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (!condition()) {
            if (System.nanoTime() >= deadline) fail(description)
            looper.idleFor(Duration.ofMillis(20))
            Thread.sleep(10) // Allow the DataStore IO dispatcher to finish.
        }
    }

    @Test fun failedFirstReadRecoversAndStillFollowsSubsequentSourceChanges() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.preferencesDataStoreFile("luma")
        file.parentFile!!.mkdirs()
        val truncated = byteArrayOf(0x80.toByte())
        file.writeBytes(truncated)
        val service = Robolectric.buildService(MusicService::class.java).create()
        try {
            awaitState("Expected the initial read to fail") { ShadowToast.getTextOfLatestToast() != null }
            assertEquals("设置读取失败，正在重试", ShadowToast.getTextOfLatestToast())
            assertArrayEquals(truncated, file.readBytes())

            // Simulate recovery of the backing file without restarting MusicService.
            file.writeBytes(byteArrayOf())
            val caps = """{"wy":{"actions":["musicUrl"],"qualitys":["128k"]}}"""
            for (source in listOf("recovered", "second")) {
                runBlocking {
                    Ui(app, this).activate(source, caps)
                    assertEquals(source, app.prefs.data.first()[stringPreferencesKey("active")])
                }
                awaitState("Player did not observe $source") { Playback.active == source }
                assertEquals(caps, Playback.capabilities)
            }
        } finally { service.destroy() }
    }
}

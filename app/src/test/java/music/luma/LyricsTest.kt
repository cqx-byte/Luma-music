package music.luma

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class LyricsTest {
    @Test fun wyFallback()=runBlocking {
        val song=Song("""{"source":"wy","songmid":417859631}""")
        val lines=loadTimedLyrics(null){
            platformLyrics(song){url,origin->
                check("id=417859631&" in url && origin=="https://music.163.com/")
                """{"code":200,"lrc":{"lyric":"[00:01.00]A"},"tlyric":{"lyric":"[00:01.00]甲"}}"""
            }
        }
        check(lines.single()==Line(1000,"A","甲"))
    }
    @Test fun txFallback()=runBlocking {
        val song=Song("""{"source":"tx","songmid":"004VBMk71TdUuR"}""")
        val lines=loadTimedLyrics({error("unsupported")}){
            platformLyrics(song){url,origin->
                check("songmid=004VBMk71TdUuR" in url && origin=="https://y.qq.com/")
                """{"code":0,"retcode":0,"lyric":"[ti:title]\n[00:02.33]B","trans":"[00:02.33]乙"}"""
            }
        }
        check(lines.single()==Line(2330,"B","乙"))
    }
    @Test fun scriptPreferred()=runBlocking {
        val lines=loadTimedLyrics({JSONObject("""{"data":{"lxlyric":"invalid","lyric":"[00:01]ok"}}""")}){error("unexpected fallback")}
        check(lines.single().text=="ok")
    }
    @Test fun emptyScriptFallsBack()=runBlocking {
        val lines=loadTimedLyrics({JSONObject("""{"lyric":"","tlyric":"[00:01]translation"}""")}){listOf(Line(0,"fallback"))}
        check(lines.single().text=="fallback")
    }
    @Test fun emptyPlatform(){
        check(parseTimedLyrics(JSONObject("""{"nolyric":true,"code":200}""")).isEmpty())
    }
}

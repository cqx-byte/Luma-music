package music.luma

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun ceruImport(){
        val sample="A1b2".repeat(12)
        val url=ceruUrl(" CERU_KEY-\n"+sample.chunked(8).joinToString(" ")+"\r\n")
        assertEquals("https",url.scheme)
        assertEquals("source.shiqianjiang.cn",url.host)
        assertEquals("/api/script/lx",url.encodedPath)
        assertEquals(listOf("CERU_KEY-"+sample),url.queryParameterValues("key"))
        for(bad in listOf("",sample,"CERU_KEY-short","CERU_KEY-"+sample+"&other=1","https://example.org")){
            assertThrows(IllegalArgumentException::class.java){ceruUrl(bad)}
        }
    }
    private val all=qualities.keys
    @Test fun meteredDefault(){assertEquals(listOf("320k","128k"),qualityOrder(all,"auto",true))}
    @Test fun unlimitedDefault(){assertEquals(listOf("flac","320k","128k"),qualityOrder(all,"auto",false))}
    @Test fun unavailable(){assertTrue(qualityOrder(emptyList(),"auto",true).isEmpty())}
    @Test fun manualFallback(){assertEquals(listOf("128k"),qualityOrder(listOf("flac","128k"),"320k",false))}
    @Test fun parseLyrics(){
        val l=lyrics("[ar:Test]\n[00:02.40][00:05.000]rain\n[00:00.1]hello","[00:02.400]雨")
        assertEquals(listOf(100L,2400L,5000L),l.map{it.ms})
        assertEquals("雨",l[1].translation)
    }
    @Test fun enhancedLyrics(){
        val l=lyrics("[01:02.10]<0,400>春<400,300>天").single()
        assertEquals("春天",l.text)
        assertEquals(62500L,l.words.last().first)
    }
}

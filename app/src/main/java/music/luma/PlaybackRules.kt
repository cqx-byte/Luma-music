package music.luma


data class Line(val ms:Long,val text:String,val translation:String="",val words:List<Pair<Long,String>> = emptyList())

private val tag = Regex("""\[(\d+):(\d+)(?:[.:](\d+))?]""")
private val word = Regex("""<(\d+),(\d+)>([^<]*)""")
fun lyrics(raw:String, trans:String=""):List<Line> {
    val result = sortedMapOf<Long,Line>()
    for (row in raw.lineSequence()) {
        val content = row.substringAfterLast(']').trim()
        if (content.isBlank()) continue
        for (match in tag.findAll(row)) {
            val (min,sec,frac) = match.destructured
            val time = (min.toLong()*60+sec.toLong())*1000 + frac.padEnd(3,'0').take(3).toLong()
            val words = word.findAll(content).map {
                (time+it.groupValues[1].toLong()) to it.groupValues[3]
            }.toList()
            val text = words.takeIf{it.isNotEmpty()}?.joinToString(""){it.second} ?: content
            result[time] = result[time]?.copy(translation=text) ?: Line(time,text,words=words)
        }
    }
    if(result.isNotEmpty() && trans.isNotBlank()){
        for(line in lyrics(trans)){
            val original=result[line.ms]?:continue
            if(line.text!=original.text)result[line.ms]=original.copy(translation=line.text)
        }
    }
    return result.values.toList()
}

val qualities = linkedMapOf("flac24bit" to "Hi-Res","flac" to "无损","320k" to "高品质","128k" to "标准")
fun qualityOrder(supported:Collection<String>, preference:String, metered:Boolean):List<String> {
    val order = qualities.keys.filter { it in supported }
    val limit = if(preference=="auto") (if(metered) "320k" else "flac") else preference
    val lower = qualities.keys.dropWhile { it!=limit }.filter { it in order }
    return lower.ifEmpty { order.takeLast(1) }
}
fun clock(ms:Long) = "%d:%02d".format(ms.coerceAtLeast(0)/60000,ms.coerceAtLeast(0)/1000%60)


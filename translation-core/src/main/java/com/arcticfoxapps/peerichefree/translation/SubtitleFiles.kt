package com.arcticfoxapps.peerichefree.translation

/** Plain SRT/WebVTT cues; styling is deliberately not interpreted as executable markup. */
fun parseSubtitleFile(input: String): List<SubtitleCue> {
    require(input.length <= 2_000_000) { "Файл субтитров слишком большой" }
    val timestamp = Regex("(?:(\\d+):)?(\\d{2}):(\\d{2})[.,](\\d{3})")
    fun time(value: String): Long {
        val m = timestamp.matchEntire(value) ?: error("Некорректное время субтитров")
        val (h, min, sec, ms) = m.destructured
        require(min.toInt() < 60 && sec.toInt() < 60)
        return (h.ifEmpty { "0" }.toLong()*3600 + min.toLong()*60 + sec.toLong())*1000+ms.toLong()
    }
    val result = input.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n')
        .split(Regex("\n[ \\t]*\n")).mapNotNull { block ->
            val lines = block.lines()
            if (lines.firstOrNull()?.let { it.startsWith("NOTE") || it == "STYLE" || it == "REGION" } == true) return@mapNotNull null
            val at = lines.indexOfFirst { " --> " in it }
            if (at < 0) return@mapNotNull null
            val parts = lines[at].trim().split(Regex("\\s+-->\\s+"),limit=2)
            val start = time(parts[0]); val end = time(parts[1].substringBefore(' '))
            require(end > start) { "Некорректный интервал субтитров" }
            val text = lines.drop(at+1).joinToString("\n").replace(Regex("<[^>]*>"),"")
                .replace("&lt;","<").replace("&gt;",">").replace("&amp;","&").replace("&nbsp;"," ").trim()
            if (text.isEmpty()) null else SubtitleCue(start,end,text)
        }.sortedBy { it.startMs }
    require(result.isNotEmpty() && result.size <= 10_000) { "Нужны субтитры SRT или WebVTT (до 10 000 фраз)" }
    return result
}

/** Includes overlapping cues and excludes the exact end boundary. */
fun subtitleTextAt(cues: List<SubtitleCue>, translated: Map<Int,String>, positionMs: Long, useTranslation: Boolean): String =
    cues.withIndex().filter { positionMs >= it.value.startMs && positionMs < it.value.endMs }
        .joinToString("\n") { (i,cue) -> if(useTranslation) translated[i] ?: cue.text else cue.text }

package com.arcticfoxapps.peerichefree.translation

import org.junit.Assert.*
import org.junit.Test

class SubtitleFilesTest {
    @Test fun srtAndBoundaries() {
        val cues=parseSubtitleFile("\uFEFF1\r\n00:00:01,000 --> 00:00:03,000\r\n<b>Hello</b>\r\nworld\r\n")
        assertEquals("Hello\nworld",cues.single().text)
        assertEquals("",subtitleTextAt(cues,emptyMap(),999,true))
        assertEquals("Привет",subtitleTextAt(cues,mapOf(0 to "Привет"),1000,true))
        assertEquals("Hello\nworld",subtitleTextAt(cues,mapOf(0 to "Привет"),1000,false))
        assertEquals("",subtitleTextAt(cues,emptyMap(),3000,true))
    }
    @Test fun vttAndOverlap() {
        val cues=parseSubtitleFile("WEBVTT\n\nNOTE ignored\ncomment\n\nid\n00:01.000 --> 00:03.000 align:start\nOne\n\n00:02.000 --> 00:04.000\nTwo")
        assertEquals("One\nTwo",subtitleTextAt(cues,emptyMap(),2500,true))
    }
    @Test(expected=IllegalArgumentException::class) fun reversedTimeRejected() { parseSubtitleFile("00:00:03,000 --> 00:00:01,000\nWrong") }
}

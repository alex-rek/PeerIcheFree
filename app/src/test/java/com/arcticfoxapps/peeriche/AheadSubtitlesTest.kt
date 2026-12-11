package com.arcticfoxapps.peeriche
import org.junit.Assert.*
import org.junit.Test
class AheadSubtitlesTest {
    private val cues=(0..999).map { SpeechCue(it*4000L,it*4000L+3500,"Line $it","en") }
    @Test fun limitsWorkToNearbyWindow() { assertEquals(listOf(0,1,2),aheadIndices(cues,emptySet(),0)); assertTrue(aheadIndices(cues,(0..22).toSet(),0).isEmpty()) }
    @Test fun seekImmediatelyReprioritizesUntranslatedCues() { assertEquals(listOf(900,901,902),aheadIndices(cues,setOf(0,1,2),3_600_000)); assertEquals(listOf(0,1,2),aheadIndices(cues,setOf(900),0)) }
    @Test fun completedAndExpiredCuesAreSkipped() { assertEquals(listOf(11,12,13),aheadIndices(cues,setOf(10),40_000)); assertTrue(aheadIndices(cues,cues.indices.toSet(),0).isEmpty()) }
}

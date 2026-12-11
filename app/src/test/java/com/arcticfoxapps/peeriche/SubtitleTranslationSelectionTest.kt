package com.arcticfoxapps.peeriche
import org.junit.Assert.*
import org.junit.Test
class SubtitleTranslationSelectionTest {
    @Test fun germanSelectionCannotBeReplacedByRussianOverlay() {
        assertFalse(displaysLocalTranslation(SubtitleDisplayChoice("v","original"),"v",true))
        assertTrue(displaysLocalTranslation(SubtitleDisplayChoice("v","translated"),"v",true))
        assertTrue(displaysLocalTranslation(SubtitleDisplayChoice("v","auto"),"v",true))
        assertFalse(displaysLocalTranslation(SubtitleDisplayChoice("v","translated"),"v",false))
        assertTrue(displaysLocalTranslation(SubtitleDisplayChoice("old","original"),"new",true))
    }
    @Test fun pendingRussianTranslationDoesNotAttemptMissingGermanVoice() {
        val de=SpeechCue(0,3760,"Ein deutscher Satz.","de")
        assertTrue(waitsForSpeechTranslation("auto",de,null,"ru","translating"))
        assertFalse(waitsForSpeechTranslation("original",de,null,"ru","translating"))
        assertFalse(waitsForSpeechTranslation("auto",de,de.copy(language="ru"),"ru","ready"))
        assertFalse(waitsForSpeechTranslation("auto",de,null,"ru","error"))
    }
    @Test fun lateTranslationGetsItsOwnSpeechRequestAndEnoughTimeToFinish() {
        val cue=SpeechCue(0,3000,"German","de")
        assertNotEquals(speechRequestKey(cue,listOf(SpeechPart("German","de"))),speechRequestKey(cue,listOf(SpeechPart("Русский","ru"))))
        assertTrue(speechDeadlineMs(SubtitleSpeechSettings(),3000,1f,100,1f)>7000)
        assertEquals(30_000L,speechDeadlineMs(SubtitleSpeechSettings(strategy="wait"),1000,1f,10,1f))
        assertTrue(speechDeadlineMs(SubtitleSpeechSettings(),1,1f,10000,.5f)<=30_000)
    }
}

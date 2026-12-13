package com.arcticfoxapps.peeriche

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class OfflineLanguageIdTest {
    @Test fun russianNewsTitleIsRecognizedInUppercase() = runBlocking {
        assertEquals("ru", OfflineLanguageId.detect("⚡ НОВОСТИ | ТРАМП ОТКАЗАЛ КИЕВУ В РАКЕТАХ | ВЗРЫВЫ"))
    }

    @Test fun russianNewsTitleIsRecognizedInSentenceCase() = runBlocking {
        assertEquals("ru", OfflineLanguageId.detect("Новости | Трамп отказал Киеву в ракетах | Взрывы"))
    }

    @Test fun foreignUppercaseTitlesStillHaveTheirOwnLanguage() = runBlocking {
        assertEquals("de", OfflineLanguageId.detect("DIE NEUESTEN NACHRICHTEN AUS DEUTSCHLAND UND DER WELT"))
        assertEquals("en", OfflineLanguageId.detect("THE LATEST NEWS FROM AROUND THE WORLD TODAY"))
        assertEquals("uk", OfflineLanguageId.detect("ОСТАННІ НОВИНИ УКРАЇНИ: СЬОГОДНІ ВІДБУЛАСЯ ВАЖЛИВА ЗУСТРІЧ"))
    }

    @Test fun detectionDoesNotDependOnTurkishDeviceLocale() = runBlocking {
        val previous=Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            assertEquals("en", OfflineLanguageId.detect("THIS IS IMPORTANT INFORMATION ABOUT THE WORLD TODAY"))
        } finally { Locale.setDefault(previous) }
    }

    @Test fun ambiguousShortTextStaysUntranslated() = runBlocking {
        assertEquals("", OfflineLanguageId.detect("LIVE 2026 ⚡"))
    }
}

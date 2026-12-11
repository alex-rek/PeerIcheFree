package com.arcticfoxapps.peerichefree.translation

import org.junit.Assert.*
import org.junit.Test

class TranslationRouteTest {
    @Test fun englishRussianNeedsOnlyOneModel() {
        assertEquals(listOf(Direction("en", "ru")), translationRoute("en-US", "ru-RU"))
    }
    @Test fun nonEnglishPairUsesOrderedEnglishPivot() {
        assertEquals(listOf(Direction("de", "en"), Direction("en", "ru")), translationRoute("de", "ru"))
    }
    @Test fun sameLanguageDoesNotDownloadOrTranslate() {
        assertTrue(translationRoute("ru-RU", "ru").isEmpty())
    }
    @Test fun chineseScriptAndHebrewAliasesAreExplicit() {
        assertEquals("zh-Hant", normalizeLanguage("zh-TW"))
        assertEquals("zh-Hans", normalizeLanguage("zh-CN"))
        assertEquals("zh-Hant", normalizeLanguage("zh-Hant"))
        assertEquals("he", normalizeLanguage("iw-IL"))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsMalformedLanguageTag() {
        translationRoute("../../ru", "en")
    }
    @Test fun subtitleTextChangesWithoutMovingTimings() {
        val cues = listOf(SubtitleCue(0, 1000, "Hello"), SubtitleCue(1500, 2500, "World"))
        val translated = replaceCueText(cues, listOf("Привет", "Мир"))
        assertEquals(listOf(0L, 1500L), translated.map { it.startMs })
        assertEquals(listOf(1000L, 2500L), translated.map { it.endMs })
        assertEquals(listOf("Привет", "Мир"), translated.map { it.text })
        assertEquals("Hello", cues.first().text)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsLostSubtitleRows() {
        replaceCueText(listOf(SubtitleCue(0, 1000, "a")), emptyList())
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidCueTiming() { SubtitleCue(10, 5, "a") }
}

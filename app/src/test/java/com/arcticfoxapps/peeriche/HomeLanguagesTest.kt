package com.arcticfoxapps.peeriche

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking

class HomeLanguagesTest {
    private fun video(id: String, language: String?) = Video(uuid = id, name = id, host = "example.org",
        language = language?.let { VideoLanguage(it) })

    @Test fun emptySelectionMeansAnyLanguage() {
        assertEquals(emptySet<String>(), resolveHomeVideoLanguages(emptyList(), "ru"))
        val videos = listOf(video("a", "en"), video("b", "ru"))
        assertEquals(videos, videos.preferVideoLanguages(emptySet()))
    }

    @Test fun interfaceChoiceFollowsInterfaceAndRegionalCodesCount() {
        assertEquals(setOf("ru", "de"), resolveHomeVideoLanguages(listOf(INTERFACE_VIDEO_LANGUAGE, "de"), "ru"))
        assertEquals(setOf("pt", "pt-BR", "pt-PT"), resolveHomeVideoLanguages(listOf(INTERFACE_VIDEO_LANGUAGE), "pt"))
        assertEquals(setOf("zh", "zh-Hans", "zh-Hant"), resolveHomeVideoLanguages(listOf("zh"), "en"))
    }

    @Test fun preferredLanguagesFirstThenUnknownThenOthersKeepingOrder() {
        val videos = listOf(video("en1", "en"), video("ru1", "ru"), video("none", null), video("en2", "en"), video("ru2", "ru"))
        assertEquals(listOf("ru1", "ru2", "none", "en1", "en2"), videos.preferVideoLanguages(setOf("ru")).map { it.uuid })
    }

    @Test fun subscriptionsStayInFirstGroup() {
        val videos = listOf(video("sub", "en"), video("ru", "ru"), video("other", "en"))
        assertEquals(listOf("sub", "ru", "other"), videos.preferVideoLanguages(setOf("ru"), setOf("sub")).map { it.uuid })
    }

    @Test fun languageResultsComeFirstAndAreNotRepeated() {
        val preferred = listOf(video("ru1", "ru"), video("ru2", "ru"))
        val all = listOf(video("en1", "en"), video("ru1", "ru"), video("en2", "en"))
        assertEquals(listOf("ru1", "ru2", "en1", "en2"), mergeLanguageFirst(preferred, all, "https://example.org").map { it.uuid })
        assertEquals(listOf("ru1", "ru2", "en1"), mergeLanguageFirst(preferred, all, "https://example.org", limit = 3).map { it.uuid })
    }

    @Test fun successfulLanguageRequestSurvivesUnfilteredFailure() = runBlocking {
        val result = loadLanguageFirst("https://example.org", setOf("ru")) { filter ->
            if (filter == null) error("offline")
            listOf(video("ru1", "ru"))
        }
        assertEquals(listOf("ru1"), result.map { it.uuid })
    }

    @Test fun fullPreferredPageCancelsUnfilteredRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var cancelled = false
        val result = loadLanguageFirst("https://example.org", setOf("ru"), limit = 1) { filter ->
            if (filter == null) {
                try { started.complete(Unit); awaitCancellation() }
                finally { cancelled = true }
            } else {
                started.await()
                listOf(video("ru1", "ru"))
            }
        }
        assertEquals(listOf("ru1"), result.map { it.uuid })
        assertEquals(true, cancelled)
    }

    @Test fun failedLanguageRequestFallsBackAndCancellationPropagates() = runBlocking {
        val result = loadLanguageFirst("https://example.org", setOf("ru")) { filter ->
            if (filter != null) error("offline")
            listOf(video("en1", "en"))
        }
        assertEquals(listOf("en1"), result.map { it.uuid })
        try {
            loadLanguageFirst("https://example.org", setOf("ru")) { throw CancellationException("cancelled") }
            throw AssertionError("Cancellation was swallowed")
        } catch (_: CancellationException) { }
    }
}

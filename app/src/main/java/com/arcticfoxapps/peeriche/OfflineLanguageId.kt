package com.arcticfoxapps.peeriche

import com.optimaize.langdetect.LanguageDetectorBuilder
import com.optimaize.langdetect.ngram.NgramExtractors
import com.optimaize.langdetect.profiles.LanguageProfileReader
import com.optimaize.langdetect.text.CommonTextObjectFactories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Apache-licensed local n-gram detector; ambiguous short text stays untranslated. */
internal object OfflineLanguageId {
    private val detector by lazy {
        LanguageDetectorBuilder.create(NgramExtractors.standard()).withProfiles(LanguageProfileReader().readAllBuiltIn()).build()
    }
    suspend fun detect(text: String): String = withContext(Dispatchers.Default) {
        if (text.count(Char::isLetter)<8) return@withContext ""
        synchronized(this@OfflineLanguageId) {
            val value=detector.detect(CommonTextObjectFactories.forDetectingOnLargeText().forText(text.take(5000)))
            if(value.isPresent) value.get().toString().replace('_','-') else ""
        }
    }
}

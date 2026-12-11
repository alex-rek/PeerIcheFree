package com.arcticfoxapps.peerichefree.translation

import org.junit.Assert.*
import org.junit.Test

class BergamotCatalogTest {
    @Test fun everySelectableLanguageHasBothEnglishDirections() {
        assertTrue(BergamotCatalog.languages.size>40)
        for(language in BergamotCatalog.languages) {
            assertTrue("en → $language",BergamotCatalog.supports("en",language))
            assertTrue("$language → en",BergamotCatalog.supports(language,"en"))
        }
    }
    @Test fun chineseAliasesAndUnsupportedRoutes() {
        assertTrue(BergamotCatalog.supports("zh-TW","ru"))
        assertTrue(BergamotCatalog.supports("en","az"))
        assertFalse(BergamotCatalog.supports("az","en"))
        assertFalse(BergamotCatalog.supports("xx","ru"))
        assertFalse(BergamotCatalog.supports("und","ru"))
    }
}

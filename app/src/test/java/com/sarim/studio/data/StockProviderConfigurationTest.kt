package com.sarim.studio.data
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class StockProviderConfigurationTest {
    @Test fun providersRequireKeysBeforeSearching() {
        val pexels = PexelsProvider { null }
        val pixabay = PixabayProvider { null }
        assertTrue(pexels.requiresApiKey)
        assertTrue(pixabay.requiresApiKey)
        assertFalse(pexels.isConfigured)
        assertFalse(pixabay.isConfigured)
    }
}

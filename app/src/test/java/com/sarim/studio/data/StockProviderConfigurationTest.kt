package com.sarim.studio.data
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
class StockProviderConfigurationTest {
    @Test fun providersRequireKeysBeforeSearching() {
        val pexels = PexelsProvider({ null })
        val pixabay = PixabayProvider({ null })
        val freesound = FreesoundProvider { null }
        assertTrue(pexels.requiresApiKey)
        assertTrue(pixabay.requiresApiKey)
        assertTrue(freesound.requiresApiKey)
        assertFalse(pexels.isConfigured)
        assertFalse(pixabay.isConfigured)
        assertFalse(freesound.isConfigured)
    }
}

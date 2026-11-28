package com.sarim.studio.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class StudioPluginRegistryTest {
    @Test fun builtInCatalogHasUniqueIdsAndHonestMaturity() {
        val registry = StudioPluginRegistry.builtInCatalog()
        val all = registry.all()
        assertEquals(all.size, all.map { it.id }.distinct().size)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.timeline")?.maturity)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.particle-lab")?.maturity)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.character-animation")?.maturity)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.audio-workbench")?.maturity)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.video-export")?.maturity)
        assertEquals(PluginMaturity.INTEGRATED, registry.find("studio.auto-motion-generator")?.maturity)
        assertEquals("studio.auto-motion-generator",
            registry.supporting(PluginCapability.AUTO_MOTION_GENERATION).single().id)
    }

    @Test fun filtersByCategoryAndCapability() {
        val registry = StudioPluginRegistry.builtInCatalog()
        assertNotNull(registry.inCategory(PluginCategory.AUDIO).singleOrNull())
        assertEquals("studio.character-animation",
            registry.supporting(PluginCapability.INVERSE_KINEMATICS).single().id)
        assertEquals("studio.character-animation",
            registry.supporting(PluginCapability.ARTWORK_DECOMPOSITION).single().id)
    }

    @Test fun missingPluginReturnsNull() {
        assertNull(StudioPluginRegistry.builtInCatalog().find("missing.plugin"))
    }

    @Test fun duplicatePluginIdsAreRejected() {
        val descriptor = StudioPluginRegistry.builtInCatalog().all().first()
        assertThrows(IllegalArgumentException::class.java) {
            StudioPluginRegistry(listOf(descriptor, descriptor))
        }
    }

    @Test fun invalidDescriptorIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            StudioPluginDescriptor("../unsafe", "Unsafe", "Invalid ID", PluginCategory.WORKFLOW,
                capabilities = setOf(PluginCapability.TIMELINE_EDITING),
                maturity = PluginMaturity.PLANNED, worksOffline = true)
        }
    }
}

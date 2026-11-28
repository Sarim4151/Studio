package com.sarim.studio.render

import com.sarim.studio.model.ParticleEmitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ParticleEmitterTest {
    @Test fun seededEmitterParametersRemainStable() {
        val first = ParticleEmitter(seed = 123)
        val second = ParticleEmitter(seed = 123)
        assertEquals(first.seed, second.seed)
        assertEquals(first.emissionRate, second.emissionRate)
        assertEquals(first.lifetimeSeconds, second.lifetimeSeconds)
    }
    @Test fun invalidEmissionRateIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ParticleEmitter(emissionRate = 500f) }
    }
    @Test fun invalidLifetimeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ParticleEmitter(lifetimeSeconds = 0f) }
    }
    @Test fun invalidParticleSizeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ParticleEmitter(particleSize = -1f) }
    }
    @Test fun variationAndSpreadHaveExplicitBounds() {
        assertThrows(IllegalArgumentException::class.java) { ParticleEmitter(sizeVariation = 2f) }
        assertThrows(IllegalArgumentException::class.java) { ParticleEmitter(spreadDegrees = 361f) }
    }
}

package com.sarim.studio.render

import org.junit.Assert.assertEquals
import org.junit.Test

class AnimationMathTest {
    @Test
    fun progressIsClampedAndTimeBased() {
        assertEquals(0f, AnimationMath.progress(0f, 1f, 2f))
        assertEquals(0.5f, AnimationMath.progress(2f, 1f, 2f))
        assertEquals(1f, AnimationMath.progress(9f, 1f, 2f))
    }

    @Test
    fun interpolationUsesClampedFraction() {
        assertEquals(15f, AnimationMath.lerp(10f, 20f, 0.5f))
        assertEquals(10f, AnimationMath.lerp(10f, 20f, -1f))
    }

    @Test
    fun zeroDurationCompletesAtStartTime() {
        assertEquals(0f, AnimationMath.progress(0f, 1f, 0f))
        assertEquals(1f, AnimationMath.progress(1f, 1f, 0f))
    }
}

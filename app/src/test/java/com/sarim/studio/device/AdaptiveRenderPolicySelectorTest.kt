package com.sarim.studio.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveRenderPolicySelectorTest {
    @Test fun lowMemorySelectsConservativeProfileAndSingleDecoder() {
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 900L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = null,
        )
        assertEquals("Conservative", policy.tier)
        assertEquals(960, policy.previewLongEdgePx)
        assertEquals(24, policy.previewFrameRate)
        assertEquals(1, policy.maxConcurrentVideoDecoders)
        assertEquals(3, policy.recommendedSegmentMinutes)
    }

    @Test fun severeThermalStatusSelectsConservativeProfile() {
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 3,
            benchmark = null,
        )
        assertEquals("Conservative", policy.tier)
        assertEquals(1, policy.maxConcurrentVideoDecoders)
    }

    @Test fun missingBenchmarkKeepsHealthyDeviceOnConservativeDefault() {
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = null,
        )
        assertEquals("Conservative", policy.tier)
        assertEquals(960, policy.previewLongEdgePx)
        assertEquals(24, policy.previewFrameRate)
        assertEquals(1, policy.maxConcurrentVideoDecoders)
        assertTrue(policy.reason.contains("No Studio workload benchmark"))
    }

    @Test fun measuredHealthyWorkloadCanSelectPerformanceProfile() {
        val benchmark = WorkloadBenchmarkResult(
            canvasFramesPerSecond = 45.0,
            yuvFramesPerSecond = 32.0,
            encoderFramesPerSecond = 38.0,
            decoderFramesPerSecond = 36.0,
            encoderName = "test.hardware.encoder",
            encodedFrames = 90,
            elapsedMs = 2_000,
            thermalStop = false,
        )
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = benchmark,
        )
        assertEquals("Performance", policy.tier)
        assertEquals(1600, policy.previewLongEdgePx)
        assertEquals(2, policy.maxConcurrentVideoDecoders)
    }

    @Test fun slowEncoderBenchmarkPreventsPerformanceTier() {
        val benchmark = WorkloadBenchmarkResult(
            canvasFramesPerSecond = 45.0,
            yuvFramesPerSecond = 32.0,
            encoderFramesPerSecond = 12.0,
            decoderFramesPerSecond = 25.0,
            encoderName = "test.software.encoder",
            encodedFrames = 90,
            elapsedMs = 7_500,
            thermalStop = false,
        )
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = benchmark,
        )
        assertEquals("Conservative", policy.tier)
        assertTrue(policy.reason.contains("constrained"))
    }
    @Test fun thermallyInterruptedBenchmarkForcesConservativeProfile() {
        val benchmark = WorkloadBenchmarkResult(
            canvasFramesPerSecond = 45.0,
            yuvFramesPerSecond = 32.0,
            encoderFramesPerSecond = 38.0,
            decoderFramesPerSecond = 36.0,
            encoderName = "test.hardware.encoder",
            encodedFrames = 42,
            elapsedMs = 2_000,
            thermalStop = true,
        )
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = benchmark,
        )
        assertEquals("Conservative", policy.tier)
    }

    @Test fun slowDecoderBenchmarkPreventsPerformanceTier() {
        val benchmark = WorkloadBenchmarkResult(
            canvasFramesPerSecond = 45.0,
            yuvFramesPerSecond = 32.0,
            encoderFramesPerSecond = 38.0,
            decoderFramesPerSecond = 10.0,
            encoderName = "test.hardware.encoder",
            encodedFrames = 90,
            elapsedMs = 2_000,
            thermalStop = false,
        )
        val policy = AdaptiveRenderPolicySelector.select(
            availableRamBytes = 3L * 1024L * 1024L * 1024L,
            lowMemory = false,
            thermalStatus = 0,
            benchmark = benchmark,
        )
        assertEquals("Conservative", policy.tier)
    }

}

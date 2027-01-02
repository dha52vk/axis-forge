package com.dha.axisforge.service

import com.dha.axisforge.model.FpsCameraConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FpsLookMathTest {

    @Test
    fun computeStep_noResistanceAppliesLinearSensitivityAndInvert() {
        val cfg = FpsCameraConfig(
            sensitivity = 1.0f,
            sensitivityX = 2.0f,
            sensitivityY = 1.5f,
            resistanceRatio = 0f,
            resistanceRatioY = 0f,
            invertX = false,
            invertY = true
        )
        val res = FpsLookMath.computeStep(
            cfg = cfg, dx = 10, dy = 4, count = 1,
            currentAimX = 1000f, currentAimY = 500f, aimAnchorX = 1000f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        assertEquals(1020f, res.aimX, 0.001f)
        assertEquals(494f, res.aimY, 0.001f)
        assertFalse(res.outOfBounds)
    }

    @Test
    fun computeStep_adsOverridesNormalAndFireBoost() {
        val cfg = FpsCameraConfig(
            sensitivity = 1.0f,
            sensitivityX = 2.0f,
            sensitivityY = 2.0f,
            resistanceRatio = 0f,
            resistanceRatioY = 0f,
            adsEnabled = true,
            adsSensitivityX = 0.5f,
            adsSensitivityY = 0.5f,
            fireSensYEnabled = true,
            fireSensitivityY = 3.0f
        )
        val resAds = FpsLookMath.computeStep(
            cfg = cfg, dx = 10, dy = 10, count = 1,
            currentAimX = 1000f, currentAimY = 500f, aimAnchorX = 1000f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = true, adsActive = true,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        assertEquals(1005f, resAds.aimX, 0.001f)
        assertEquals(505f, resAds.aimY, 0.001f)

        val resFire = FpsLookMath.computeStep(
            cfg = cfg, dx = 10, dy = 10, count = 1,
            currentAimX = 1000f, currentAimY = 500f, aimAnchorX = 1000f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = true, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        assertEquals(1020f, resFire.aimX, 0.001f)
        assertEquals(530f, resFire.aimY, 0.001f)
    }

    @Test
    fun computeStep_k7xdResistanceSlowsMovementFartherFromAnchor() {
        val cfg = FpsCameraConfig(
            sensitivity = 1.0f,
            sensitivityX = 2.0f,
            resistanceRatio = 80f,
            resistanceRatioY = 0f,
            mousePollingRate = 250
        )
        val near = FpsLookMath.computeStep(
            cfg = cfg, dx = 10, dy = 0, count = 1,
            currentAimX = 1200f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        val far = FpsLookMath.computeStep(
            cfg = cfg, dx = 10, dy = 0, count = 1,
            currentAimX = 1600f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        assertTrue("Expected resistance to slow motion farther from anchor", (far.aimX - 1600f) < (near.aimX - 1200f))
    }

    @Test
    fun computeStep_nativePollingHighHzMouseDoesNotUnderestimateVelY() {
        val cfg = FpsCameraConfig(
            sensitivity = 1.0f,
            sensitivityY = 1.0f,
            resistanceRatio = 0f,
            resistanceRatioY = 50f,
            mousePollingRate = 0
        )
        // 1000Hz native mouse: 1ms between packets (1_000_000 ns)
        val fast1000Hz = FpsLookMath.computeStep(
            cfg = cfg, dx = 0, dy = 20, count = 1,
            currentAimX = 1200f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 9_000_000L, lastMouseYNs = 9_000_000L
        )
        // 250Hz mouse: 4ms between packets (4_000_000 ns) with same dy = 4x slower velocity
        val slower250Hz = FpsLookMath.computeStep(
            cfg = cfg, dx = 0, dy = 20, count = 1,
            currentAimX = 1200f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 10_000_000L, lastMouseNs = 6_000_000L, lastMouseYNs = 6_000_000L
        )
        assertTrue(
            "Expected 1000Hz native dy to trigger stronger Y resistance than 250Hz",
            (fast1000Hz.aimY - 540f) < (slower250Hz.aimY - 540f)
        )
    }

    @Test
    fun computeStep_batchedPacketsAfterLagDoNotOverResistVelY() {
        val cfg = FpsCameraConfig(
            sensitivity = 1.0f,
            sensitivityY = 1.0f,
            resistanceRatio = 0f,
            resistanceRatioY = 50f,
            mousePollingRate = 250
        )
        // 4 packets batched after a 20ms stall (> maxDtY=13ms): fallback uses 4 * 4ms = 16ms
        val batched = FpsLookMath.computeStep(
            cfg = cfg, dx = 0, dy = 80, count = 4,
            currentAimX = 1200f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 30_000_000L, lastMouseNs = 10_000_000L, lastMouseYNs = 10_000_000L
        )
        // Single-packet fast flick after 20ms idle: fallback uses 1 * 4ms = 4ms -> much stronger resistance
        val singleFlick = FpsLookMath.computeStep(
            cfg = cfg, dx = 0, dy = 80, count = 1,
            currentAimX = 1200f, currentAimY = 540f, aimAnchorX = 1200f,
            densityDpi = 326, screenWidth = 2400, screenHeight = 1080,
            fireActive = false, adsActive = false,
            nowNs = 30_000_000L, lastMouseNs = 10_000_000L, lastMouseYNs = 10_000_000L
        )
        assertTrue(
            "Expected batched 4-packet fallback to resist less than 1-packet flick of same dy",
            (batched.aimY - 540f) > (singleFlick.aimY - 540f)
        )
    }

    @Test
    fun isOutOfBounds_respectsEdgeResetModes() {
        assertFalse(FpsLookMath.isOutOfBounds(0, 10f, 540f, 2400, 1080))
        assertTrue(FpsLookMath.isOutOfBounds(1, 40f, 540f, 2400, 1080))
        assertFalse(FpsLookMath.isOutOfBounds(1, 600f, 540f, 2400, 1080))
        assertTrue(FpsLookMath.isOutOfBounds(2, 1100f, 540f, 2400, 1080))
        assertFalse(FpsLookMath.isOutOfBounds(2, 1400f, 540f, 2400, 1080))
    }
}

package com.dha.axisforge.service

import com.dha.axisforge.model.FpsCameraConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure Kotlin math helpers for FPS Look sensitivity, K7XD X/Y resistance scaling,
 * ADS sensitivity switching, dual-state Y fire boost, and edge-reset bounds.
 */
object FpsLookMath {

    data class DeltaResult(
        val aimX: Float,
        val aimY: Float,
        val updatedLastMouseYNs: Long,
        val outOfBounds: Boolean
    )

    fun computeStep(
        cfg: FpsCameraConfig,
        dx: Int,
        dy: Int,
        count: Int,
        currentAimX: Float,
        currentAimY: Float,
        aimAnchorX: Float,
        densityDpi: Int,
        screenWidth: Int,
        screenHeight: Int,
        fireActive: Boolean,
        adsActive: Boolean,
        nowNs: Long,
        lastMouseNs: Long,
        lastMouseYNs: Long
    ): DeltaResult {
        val fireYBoost = cfg.fireSensYEnabled && fireActive && !(cfg.adsEnabled && adsActive)
        val baseSensX = if (cfg.adsEnabled && adsActive) cfg.adsSensitivityX else cfg.sensitivityX
        val baseSensY = when {
            cfg.adsEnabled && adsActive -> cfg.adsSensitivityY
            fireYBoost -> cfg.fireSensitivityY
            else -> cfg.sensitivityY
        }
        val sensX = cfg.sensitivity * baseSensX
        val sensY = cfg.sensitivity * baseSensY
        val invX = if (cfg.invertX) -1f else 1f
        val invY = if (cfg.invertY) -1f else 1f
        val resX = cfg.resistanceRatio
        val resY = if (fireYBoost) 0f else cfg.resistanceRatioY

        var aimX = currentAimX
        var aimY = currentAimY
        var nextLastMouseYNs = lastMouseYNs

        if (resX <= 0f && resY <= 0f) {
            aimX += dx * sensX * invX
            aimY += dy * sensY * invY
        } else {
            val dtNs = (nowNs - lastMouseNs).coerceAtLeast(0L)
            val targetPeriod = if (cfg.mousePollingRate > 0) 1_000_000_000L / cfg.mousePollingRate else 4_000_000L
            val substeps = if (dtNs <= 3 * targetPeriod + 1_000_000L) {
                max(count, (dtNs / 1_000_000f).roundToInt()).coerceIn(1, 32)
            } else {
                count.coerceIn(1, 32)
            }
            val stepX = dx.toFloat() / substeps
            val stepY = dy.toFloat() / substeps

            val factorY = if (resY > 0f && dy != 0) {
                val rawDtY = (nowNs - lastMouseYNs).coerceAtLeast(1L)
                val minDtY = if (cfg.mousePollingRate > 0) targetPeriod / 2 else 250_000L
                val maxDtY = max(3 * targetPeriod + 1_000_000L, 10_000_000L)
                val fallbackDtY = max(1, count).toLong() * targetPeriod
                val dtY = if (rawDtY in minDtY..maxDtY) rawDtY else fallbackDtY
                val velY = abs(dy) * 1_000_000f / max(1L, dtY)
                val vNorm = velY / 300f
                (1f / (1f + (resY / 150f) * 20f * 48f * vNorm * vNorm)).coerceIn(0f, 1f)
            } else 1f
            if (dy != 0) nextLastMouseYNs = nowNs

            val dpiScale = 326f / max(1, densityDpi)
            for (s in 0 until substeps) {
                val factorX = if (resX > 0f && dx != 0) {
                    val dist = abs(aimX - aimAnchorX)
                    val t = ((dist + abs(stepX) * 0.5f) * dpiScale) / 300f
                    (30f / (resX * (t * 3f + 1f))).coerceIn(0f, 1f)
                } else 1f
                aimX += stepX * sensX * factorX * invX
            }
            aimY += stepY * substeps * sensY * factorY * invY
        }

        val outOfBounds = isOutOfBounds(cfg.edgeResetMode, aimX, aimY, screenWidth, screenHeight)
        return DeltaResult(
            aimX = aimX,
            aimY = aimY,
            updatedLastMouseYNs = nextLastMouseYNs,
            outOfBounds = outOfBounds
        )
    }

    fun isOutOfBounds(edgeResetMode: Int, aimX: Float, aimY: Float, screenWidth: Int, screenHeight: Int): Boolean =
        when (edgeResetMode) {
            1 -> aimX < 50f || aimX > screenWidth - 50f || aimY < 50f || aimY > screenHeight - 50f
            2 -> aimX < screenWidth / 2f || aimX > screenWidth - 50f || aimY < 50f || aimY > screenHeight - 50f
            else -> false
        }
}

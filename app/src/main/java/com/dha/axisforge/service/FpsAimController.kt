package com.dha.axisforge.service

import android.os.Handler
import android.os.SystemClock
import com.dha.axisforge.model.FpsCameraConfig
import kotlin.math.hypot

internal class FpsAimController(
    private val pointerId: Long,
    private val injector: MultiTouchInjector,
    private val handler: Handler,
    private val canRecenter: () -> Boolean,
    private val isFpsMode: () -> Boolean,
    private val isFireHeld: () -> Boolean,
    private val hasActiveRadials: () -> Boolean,
    private val configProvider: () -> FpsCameraConfig,
    private val screenSizeProvider: () -> Pair<Int, Int>,
    private val densityDpiProvider: () -> Int
) {
    private val lock = Any()
    @Volatile private var adsActive = false
    private var adsDownTimeMs = 0L
    private var aimDown = false
    private var aimX = 0f
    private var aimY = 0f
    private var aimAnchorX = 0f
    private var aimAnchorY = 0f
    private var lastMouseNs = 0L
    private var lastMouseYNs = 0L

    private val idleRecenterRunnable = Runnable {
        performIdleRecenter()
    }

    fun resetAds() {
        adsActive = false
        adsDownTimeMs = 0L
    }

    fun handleAdsKey(pressed: Boolean, mode: Int) {
        when (mode) {
            0 -> { // Hold
                adsActive = pressed
                adsDownTimeMs = 0L
            }
            1 -> { // Toggle
                if (pressed) adsActive = !adsActive
                adsDownTimeMs = 0L
            }
            2 -> { // Hybrid (quick tap < 250ms = Toggle, hold >= 250ms = Hold)
                if (pressed) {
                    if (adsActive) {
                        adsActive = false
                        adsDownTimeMs = 0L
                    } else {
                        adsActive = true
                        adsDownTimeMs = SystemClock.uptimeMillis()
                    }
                } else if (adsActive && adsDownTimeMs > 0L && (SystemClock.uptimeMillis() - adsDownTimeMs) >= 250L) {
                    adsActive = false
                    adsDownTimeMs = 0L
                }
            }
        }
    }

    fun ensureAimDown() {
        synchronized(lock) {
            ensureAimDownLocked()
        }
    }

    private fun ensureAimDownLocked() {
        if (!aimDown) {
            val cfg = configProvider()
            val (sw, sh) = screenSizeProvider()
            val cx = cfg.centerX.takeIf { it > 0 }?.toFloat() ?: (sw * 0.72f)
            val cy = cfg.centerY.takeIf { it > 0 }?.toFloat() ?: (sh * 0.5f)
            aimX = cx
            aimY = cy
            aimAnchorX = cx
            aimAnchorY = cy
            aimDown = true
            injector.down(pointerId, aimX, aimY)
        }
    }

    fun liftAimPointer() {
        synchronized(lock) {
            liftAimPointerLocked()
        }
    }

    private fun liftAimPointerLocked() {
        handler.removeCallbacks(idleRecenterRunnable)
        if (aimDown) {
            aimDown = false
            injector.up(pointerId, aimX, aimY)
        }
    }

    fun cancelForPhysicalTouch() {
        synchronized(lock) {
            handler.removeCallbacks(idleRecenterRunnable)
            aimDown = false
            lastMouseNs = 0L
            lastMouseYNs = 0L
        }
    }

    fun resetAfterPhysicalTouch() {
        synchronized(lock) {
            liftAimPointerLocked()
            aimDown = false
            lastMouseNs = 0L
            lastMouseYNs = 0L
            ensureAimDownLocked()
        }
    }

    fun cancelPendingRecenter() {
        handler.removeCallbacks(idleRecenterRunnable)
    }

    fun scheduleIdleRecenter() {
        val cfg = configProvider()
        if (!cfg.enabled || !cfg.idleRecenterEnabled) return
        handler.removeCallbacks(idleRecenterRunnable)
        handler.postDelayed(idleRecenterRunnable, cfg.idleRecenterDelayMs.coerceIn(50, 5000).toLong())
    }

    fun performIdleRecenter() {
        synchronized(lock) {
            if (!canRecenter()) return
            val cfg = configProvider()
            if (!isFpsMode() || !cfg.enabled || !cfg.idleRecenterEnabled || !aimDown) return
            if (isFireHeld() || hasActiveRadials()) return
            val (sw, sh) = screenSizeProvider()
            val cx = cfg.centerX.takeIf { it > 0 }?.toFloat() ?: (sw * 0.72f)
            val cy = cfg.centerY.takeIf { it > 0 }?.toFloat() ?: (sh * 0.5f)
            if (hypot(aimX - cx, aimY - cy) <= 120f) return
            injector.up(pointerId, aimX, aimY)
            aimX = cx
            aimY = cy
            aimAnchorX = cx
            aimAnchorY = cy
            injector.down(pointerId, aimX, aimY)
        }
    }

    fun handleMouseDelta(dx: Int, dy: Int, count: Int) {
        synchronized(lock) {
            val cfg = configProvider()
            ensureAimDownLocked()
            if (cfg.idleRecenterEnabled) {
                scheduleIdleRecenter()
            }

            val (sw, sh) = screenSizeProvider()
            val nowNs = System.nanoTime()
            val prevX = aimX
            val prevY = aimY
            val result = FpsLookMath.computeStep(
                cfg = cfg,
                dx = dx,
                dy = dy,
                count = count,
                currentAimX = aimX,
                currentAimY = aimY,
                aimAnchorX = aimAnchorX,
                densityDpi = densityDpiProvider(),
                screenWidth = sw,
                screenHeight = sh,
                fireActive = isFireHeld(),
                adsActive = adsActive,
                nowNs = nowNs,
                lastMouseNs = lastMouseNs,
                lastMouseYNs = lastMouseYNs
            )
            lastMouseYNs = result.updatedLastMouseYNs
            lastMouseNs = nowNs

            if (result.outOfBounds) {
                val stepDx = result.aimX - prevX
                val stepDy = result.aimY - prevY
                val cx = cfg.centerX.takeIf { it > 0 }?.toFloat() ?: (sw * 0.72f)
                val cy = cfg.centerY.takeIf { it > 0 }?.toFloat() ?: (sh * 0.5f)
                injector.up(pointerId, prevX, prevY)
                aimX = cx
                aimY = cy
                aimAnchorX = cx
                injector.down(pointerId, cx, cy)
                aimX = (cx + stepDx).coerceIn(0f, sw.toFloat())
                aimY = (cy + stepDy).coerceIn(0f, sh.toFloat())
                injector.move(pointerId, aimX, aimY)
            } else {
                aimX = result.aimX
                aimY = result.aimY
                injector.move(pointerId, aimX, aimY)
            }
        }
    }
}

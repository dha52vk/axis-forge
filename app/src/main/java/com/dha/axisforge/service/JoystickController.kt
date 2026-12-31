package com.dha.axisforge.service

import android.os.Handler
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.JoystickConfig

internal class JoystickController(
    private val pointerId: Long,
    private val injector: MultiTouchInjector,
    private val handler: Handler,
    private val isActive: () -> Boolean,
    private val configProvider: () -> JoystickConfig,
    private val applyRandomOffset: (Float, Float, Boolean, Int) -> Pair<Float, Float>
) {
    private val lock = Any()
    private var gen = 0L
    private var upPressed = false
    private var downPressed = false
    private var leftPressed = false
    private var rightPressed = false
    @Volatile private var shiftPressed = false
    private var touchDown = false
    private var curX = 0f
    private var curY = 0f
    private var interpRunnable: Runnable? = null

    @Volatile var shiftWasdMode: Boolean = false
    @Volatile var randomEnabled: Boolean = false
    @Volatile var randomRadius: Int = 0

    fun setRandomSettings(enabled: Boolean, radiusPx: Int) {
        randomEnabled = enabled
        randomRadius = radiusPx.coerceIn(0, 80)
    }

    fun onShiftKey(pressed: Boolean) {
        shiftPressed = pressed
        if (shiftWasdMode) updateTouch()
    }

    fun clearShift() {
        shiftPressed = false
    }

    fun onKeyEvent(normalizedKey: String, pressed: Boolean): Boolean {
        val cfg = configProvider()
        val matched = synchronized(lock) {
            when (normalizedKey) {
                EvdevKeyMapper.normalize(cfg.keyUp) -> { upPressed = pressed; true }
                EvdevKeyMapper.normalize(cfg.keyDown) -> { downPressed = pressed; true }
                EvdevKeyMapper.normalize(cfg.keyLeft) -> { leftPressed = pressed; true }
                EvdevKeyMapper.normalize(cfg.keyRight) -> { rightPressed = pressed; true }
                else -> false
            }
        }
        if (matched) updateTouch()
        return matched
    }

    fun setDirection(keyName: String, pressed: Boolean) {
        onKeyEvent(EvdevKeyMapper.normalize(keyName), pressed)
    }

    fun cancelForPhysicalTouch() {
        synchronized(lock) {
            interpRunnable?.let { handler.removeCallbacks(it) }
            interpRunnable = null
            touchDown = false
        }
    }

    fun resumeIfHeld() {
        val joyHeld = synchronized(lock) {
            configProvider().enabled && (upPressed || downPressed || leftPressed || rightPressed)
        }
        if (joyHeld) updateTouch()
    }

    fun reset() {
        val liftPos: Pair<Float, Float>?
        synchronized(lock) {
            gen++
            interpRunnable?.let { handler.removeCallbacks(it) }
            interpRunnable = null
            upPressed = false
            downPressed = false
            leftPressed = false
            rightPressed = false
            liftPos = if (touchDown) {
                touchDown = false
                curX to curY
            } else {
                null
            }
        }
        liftPos?.let { (x, y) ->
            injector.up(pointerId, x, y)
        }
    }

    fun updateTouch() {
        val cfg = configProvider()
        if (!cfg.enabled) return

        var liftPos: Pair<Float, Float>? = null
        var needDownAt: Pair<Float, Float>? = null
        var immediateMoveTo: Pair<Float, Float>? = null
        var pendingRunnable: Runnable? = null
        var stepDelayMs = 0L

        synchronized(lock) {
            gen++
            val myGen = gen
            interpRunnable?.let { handler.removeCallbacks(it) }
            interpRunnable = null

            val target = JoystickMath.computeTarget(
                centerX = cfg.centerX.toFloat(),
                centerY = cfg.centerY.toFloat(),
                baseRadius = cfg.radius,
                upPressed = upPressed,
                downPressed = downPressed,
                leftPressed = leftPressed,
                rightPressed = rightPressed,
                oppositeCancellation = cfg.oppositeCancellation,
                shiftWalkActive = shiftWasdMode && shiftPressed
            )
            if (target == null) {
                if (touchDown) {
                    touchDown = false
                    liftPos = curX to curY
                }
                return@synchronized
            }

            val cx = cfg.centerX.toFloat()
            val cy = cfg.centerY.toFloat()
            val (tx, ty) = applyRandomOffset(target.targetX, target.targetY, randomEnabled, randomRadius)

            if (!touchDown) {
                touchDown = true
                curX = cx
                curY = cy
                needDownAt = cx to cy
            }

            if (cfg.delay > 0) {
                val steps = (cfg.delay / 4).coerceIn(2, 6)
                val stepIntervalMs = (cfg.delay / 3).coerceIn(4, 16).toLong()
                val startX = curX
                val startY = curY
                var step = 1
                val runnable = object : Runnable {
                    override fun run() {
                        var stuckLift: Pair<Float, Float>? = null
                        val moveTo: Pair<Float, Float>? = synchronized(lock) {
                            if (myGen != gen || !touchDown || !isActive()) return@synchronized null
                            if (!upPressed && !downPressed && !leftPressed && !rightPressed) {
                                touchDown = false
                                stuckLift = curX to curY
                                interpRunnable = null
                                return@synchronized null
                            }
                            val t = step.toFloat() / steps
                            curX = startX + (tx - startX) * t
                            curY = startY + (ty - startY) * t
                            val pos = curX to curY
                            if (step < steps) {
                                step++
                                handler.postDelayed(this, stepIntervalMs)
                            } else {
                                interpRunnable = null
                            }
                            pos
                        }
                        stuckLift?.let { (x, y) -> injector.up(pointerId, x, y) }
                        if (moveTo != null) {
                            injector.move(pointerId, moveTo.first, moveTo.second)
                        }
                    }
                }
                interpRunnable = runnable
                pendingRunnable = runnable
                stepDelayMs = stepIntervalMs
            } else {
                curX = tx
                curY = ty
                immediateMoveTo = tx to ty
            }
        }

        liftPos?.let { (x, y) -> injector.up(pointerId, x, y) }
        needDownAt?.let { (x, y) -> injector.down(pointerId, x, y) }
        immediateMoveTo?.let { (x, y) -> injector.move(pointerId, x, y) }
        pendingRunnable?.let { handler.postDelayed(it, stepDelayMs) }
    }
}

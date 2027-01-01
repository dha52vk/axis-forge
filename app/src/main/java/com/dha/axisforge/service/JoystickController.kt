package com.dha.axisforge.service

import android.os.Handler
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.JoystickConfig

internal class JoystickController(
    private val pointerId: Long,
    private val injector: MultiTouchInjector,
    private val handler: Handler,
    private val isActive: () -> Boolean,
    private val isPhysicalTouching: () -> Boolean,
    private val configProvider: () -> JoystickConfig,
    private val applyRandomOffset: (Float, Float, Boolean, Int) -> Pair<Float, Float>
) {
    private val lock = Any()
    private var gen = 0L
    private var upPressed = false
    private var downPressed = false
    private var leftPressed = false
    private var rightPressed = false
    private var lastHorizontal = 0
    private var lastVertical = 0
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
                EvdevKeyMapper.normalize(cfg.keyUp) -> {
                    upPressed = pressed
                    if (pressed) lastVertical = -1
                    true
                }
                EvdevKeyMapper.normalize(cfg.keyDown) -> {
                    downPressed = pressed
                    if (pressed) lastVertical = 1
                    true
                }
                EvdevKeyMapper.normalize(cfg.keyLeft) -> {
                    leftPressed = pressed
                    if (pressed) lastHorizontal = -1
                    true
                }
                EvdevKeyMapper.normalize(cfg.keyRight) -> {
                    rightPressed = pressed
                    if (pressed) lastHorizontal = 1
                    true
                }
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
        synchronized(lock) {
            gen++
            interpRunnable?.let { handler.removeCallbacks(it) }
            interpRunnable = null
            upPressed = false
            downPressed = false
            leftPressed = false
            rightPressed = false
            lastHorizontal = 0
            lastVertical = 0
            if (touchDown) {
                touchDown = false
                injector.up(pointerId, curX, curY)
            }
        }
    }

    fun updateTouch() {
        val cfg = configProvider()
        synchronized(lock) {
            gen++
            val myGen = gen
            interpRunnable?.let { handler.removeCallbacks(it) }
            interpRunnable = null

            if (!cfg.enabled) {
                if (touchDown) {
                    touchDown = false
                    injector.up(pointerId, curX, curY)
                }
                return
            }

            if (isPhysicalTouching()) {
                return
            }

            val target = JoystickMath.computeTarget(
                centerX = cfg.centerX.toFloat(),
                centerY = cfg.centerY.toFloat(),
                baseRadius = cfg.radius,
                upPressed = upPressed,
                downPressed = downPressed,
                leftPressed = leftPressed,
                rightPressed = rightPressed,
                oppositeCancellation = cfg.oppositeCancellation,
                shiftWalkActive = shiftWasdMode && shiftPressed,
                lastHorizontal = lastHorizontal,
                lastVertical = lastVertical
            )
            if (target == null) {
                if (touchDown) {
                    touchDown = false
                    injector.up(pointerId, curX, curY)
                }
                return
            }

            val cx = cfg.centerX.toFloat()
            val cy = cfg.centerY.toFloat()
            val (tx, ty) = applyRandomOffset(target.targetX, target.targetY, randomEnabled, randomRadius)

            if (!touchDown) {
                touchDown = true
                curX = cx
                curY = cy
                injector.down(pointerId, cx, cy)
            }

            if (cfg.delay > 0) {
                val steps = (cfg.delay / 4).coerceIn(2, 6)
                val stepIntervalMs = (cfg.delay / 3).coerceIn(4, 16).toLong()
                val startX = curX
                val startY = curY
                // Emit step 1 immediately so rapid taps/direction changes move off center right away
                curX = startX + (tx - startX) / steps
                curY = startY + (ty - startY) / steps
                injector.move(pointerId, curX, curY)
                var step = 2
                val runnable = object : Runnable {
                    override fun run() {
                        synchronized(lock) {
                            if (myGen != gen || !touchDown || !isActive() || isPhysicalTouching()) return
                            if (!upPressed && !downPressed && !leftPressed && !rightPressed) {
                                touchDown = false
                                interpRunnable = null
                                injector.up(pointerId, curX, curY)
                                return
                            }
                            val t = step.toFloat() / steps
                            curX = startX + (tx - startX) * t
                            curY = startY + (ty - startY) * t
                            injector.move(pointerId, curX, curY)
                            if (step < steps) {
                                step++
                                handler.postDelayed(this, stepIntervalMs)
                            } else {
                                interpRunnable = null
                            }
                        }
                    }
                }
                interpRunnable = runnable
                handler.postDelayed(runnable, stepIntervalMs)
            } else {
                curX = tx
                curY = ty
                injector.move(pointerId, tx, ty)
            }
        }
    }
}

package com.dha.axisforge.service

import kotlin.math.hypot

/**
 * Pure Kotlin direction vector and radius calculation for virtual WASD joystick.
 */
object JoystickMath {

    data class VectorResult(
        val vx: Float,
        val vy: Float,
        val targetX: Float,
        val targetY: Float
    )

    fun computeDirection(
        upPressed: Boolean,
        downPressed: Boolean,
        leftPressed: Boolean,
        rightPressed: Boolean,
        oppositeCancellation: Boolean,
        lastHorizontal: Int = 0,
        lastVertical: Int = 0
    ): Pair<Float, Float> {
        var vx = when {
            leftPressed && rightPressed -> if (oppositeCancellation) 0f else lastHorizontal.coerceIn(-1, 1).toFloat()
            leftPressed -> -1f
            rightPressed -> 1f
            else -> 0f
        }
        var vy = when {
            upPressed && downPressed -> if (oppositeCancellation) 0f else lastVertical.coerceIn(-1, 1).toFloat()
            upPressed -> -1f
            downPressed -> 1f
            else -> 0f
        }
        val mag = hypot(vx, vy)
        if (mag > 1f) {
            vx /= mag
            vy /= mag
        }
        return vx to vy
    }

    fun computeTarget(
        centerX: Float,
        centerY: Float,
        baseRadius: Int,
        upPressed: Boolean,
        downPressed: Boolean,
        leftPressed: Boolean,
        rightPressed: Boolean,
        oppositeCancellation: Boolean,
        shiftWalkActive: Boolean,
        lastHorizontal: Int = 0,
        lastVertical: Int = 0
    ): VectorResult? {
        val (vx, vy) = computeDirection(
            upPressed = upPressed,
            downPressed = downPressed,
            leftPressed = leftPressed,
            rightPressed = rightPressed,
            oppositeCancellation = oppositeCancellation,
            lastHorizontal = lastHorizontal,
            lastVertical = lastVertical
        )
        if (vx == 0f && vy == 0f) return null
        val walkScale = if (shiftWalkActive) 0.45f else 1.0f
        val radius = baseRadius.coerceAtLeast(20).toFloat() * walkScale
        return VectorResult(
            vx = vx,
            vy = vy,
            targetX = centerX + vx * radius,
            targetY = centerY + vy * radius
        )
    }
}

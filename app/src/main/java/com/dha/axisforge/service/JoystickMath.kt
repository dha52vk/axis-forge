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
        oppositeCancellation: Boolean
    ): Pair<Float, Float> {
        var vx = 0f
        var vy = 0f
        if (oppositeCancellation) {
            if (upPressed && !downPressed) vy = -1f
            else if (downPressed && !upPressed) vy = 1f
            if (leftPressed && !rightPressed) vx = -1f
            else if (rightPressed && !leftPressed) vx = 1f
        } else {
            if (upPressed) vy -= 1f
            if (downPressed) vy += 1f
            if (leftPressed) vx -= 1f
            if (rightPressed) vx += 1f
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
        shiftWalkActive: Boolean
    ): VectorResult? {
        val (vx, vy) = computeDirection(upPressed, downPressed, leftPressed, rightPressed, oppositeCancellation)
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

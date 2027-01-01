package com.dha.axisforge.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JoystickMathTest {

    @Test
    fun computeTarget_normalizesDiagonalAndAppliesShiftWalk() {
        val diag = JoystickMath.computeTarget(
            centerX = 300f, centerY = 700f, baseRadius = 100,
            upPressed = true, downPressed = false, leftPressed = false, rightPressed = true,
            oppositeCancellation = false, shiftWalkActive = false
        )
        assertNotNull(diag)
        assertEquals(0.7071f, diag!!.vx, 0.001f)
        assertEquals(-0.7071f, diag.vy, 0.001f)
        assertEquals(370.71f, diag.targetX, 0.05f)
        assertEquals(629.29f, diag.targetY, 0.05f)

        val walk = JoystickMath.computeTarget(
            centerX = 300f, centerY = 700f, baseRadius = 100,
            upPressed = false, downPressed = false, leftPressed = false, rightPressed = true,
            oppositeCancellation = false, shiftWalkActive = true
        )
        assertNotNull(walk)
        assertEquals(345f, walk!!.targetX, 0.001f)
        assertEquals(700f, walk.targetY, 0.001f)
    }

    @Test
    fun computeTarget_returnsNullWhenIdleOrCancelled() {
        assertNull(
            JoystickMath.computeTarget(
                centerX = 300f, centerY = 700f, baseRadius = 100,
                upPressed = false, downPressed = false, leftPressed = false, rightPressed = false,
                oppositeCancellation = false, shiftWalkActive = false
            )
        )
        assertNull(
            JoystickMath.computeTarget(
                centerX = 300f, centerY = 700f, baseRadius = 100,
                upPressed = true, downPressed = true, leftPressed = false, rightPressed = false,
                oppositeCancellation = true, shiftWalkActive = false,
                lastVertical = 1
            )
        )
    }

    @Test
    fun computeTarget_usesLastKeyPriorityWhenOppositeCancellationDisabled() {
        // Holding Left + Right with Right pressed last -> moves Right
        val rightLast = JoystickMath.computeTarget(
            centerX = 300f, centerY = 700f, baseRadius = 100,
            upPressed = false, downPressed = false, leftPressed = true, rightPressed = true,
            oppositeCancellation = false, shiftWalkActive = false,
            lastHorizontal = 1
        )
        assertNotNull(rightLast)
        assertEquals(1f, rightLast!!.vx, 0.001f)
        assertEquals(400f, rightLast.targetX, 0.001f)

        // Holding Up + Down with Up pressed last -> moves Up
        val upLast = JoystickMath.computeTarget(
            centerX = 300f, centerY = 700f, baseRadius = 100,
            upPressed = true, downPressed = true, leftPressed = false, rightPressed = false,
            oppositeCancellation = false, shiftWalkActive = false,
            lastVertical = -1
        )
        assertNotNull(upLast)
        assertEquals(-1f, upLast!!.vy, 0.001f)
        assertEquals(600f, upLast.targetY, 0.001f)
    }
}

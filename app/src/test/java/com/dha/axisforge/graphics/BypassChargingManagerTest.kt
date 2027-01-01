package com.dha.axisforge.graphics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BypassChargingManagerTest {

    @Test
    fun shouldAutoRestoreForLowBattery_triggersAtOrBelowThreshold() {
        assertTrue(BypassChargingManager.shouldAutoRestoreForLowBattery(20))
        assertTrue(BypassChargingManager.shouldAutoRestoreForLowBattery(15))
        assertTrue(BypassChargingManager.shouldAutoRestoreForLowBattery(1))
        assertFalse(BypassChargingManager.shouldAutoRestoreForLowBattery(21))
        assertFalse(BypassChargingManager.shouldAutoRestoreForLowBattery(80))
        assertFalse(BypassChargingManager.shouldAutoRestoreForLowBattery(-1))
        assertFalse(BypassChargingManager.shouldAutoRestoreForLowBattery(0))
    }

    @Test
    fun parseProbeOutput_picksHighestPrioritySupportedSwitch() {
        val probeOut = """
            /sys/class/power_supply/battery/input_suspend
            /sys/class/power_supply/battery/charging_enabled
        """.trimIndent()
        val chosen = BypassChargingManager.parseProbeOutput(probeOut)
        assertNotNull(chosen)
        assertEquals("/sys/class/power_supply/battery/charging_enabled", chosen!!.path)
        assertEquals("0", chosen.enableVal)
        assertEquals("1", chosen.restoreVal)
    }

    @Test
    fun parseActiveSwitchOutput_detectsActiveBypassSwitch() {
        val activeOut = """
            /sys/class/power_supply/battery/charging_enabled=1
            /sys/class/power_supply/battery/input_suspend=1
        """.trimIndent()
        val detected = BypassChargingManager.parseActiveSwitchOutput(activeOut)
        assertNotNull(detected)
        assertEquals("/sys/class/power_supply/battery/input_suspend", detected!!.path)

        val inactiveOut = """
            /sys/class/power_supply/battery/charging_enabled=1
            /sys/class/power_supply/battery/input_suspend=0
        """.trimIndent()
        assertNull(BypassChargingManager.parseActiveSwitchOutput(inactiveOut))
    }

    @Test
    fun computeCoolChargeLimitLevel_staysJustBelowMaxToKeepUsbPower() {
        assertEquals(15, BypassChargingManager.computeCoolChargeLimitLevel(16))
        assertEquals(2, BypassChargingManager.computeCoolChargeLimitLevel(3))
        assertEquals(2, BypassChargingManager.computeCoolChargeLimitLevel(2))
        assertEquals(1, BypassChargingManager.computeCoolChargeLimitLevel(1))
    }
}

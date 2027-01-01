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
            /sys/class/power_supply/battery/night_charging
        """.trimIndent()
        val chosen = BypassChargingManager.parseProbeOutput(probeOut)
        assertNotNull(chosen)
        assertEquals("/sys/class/power_supply/battery/night_charging", chosen!!.path)
        assertEquals("1", chosen.enableVal)
        assertEquals("0", chosen.restoreVal)
    }

    @Test
    fun parseActiveSwitchOutput_detectsActiveBypassSwitch() {
        val activeOut = """
            /sys/class/power_supply/battery/night_charging=1
            /sys/class/power_supply/battery/input_suspend=0
        """.trimIndent()
        val detected = BypassChargingManager.parseActiveSwitchOutput(activeOut)
        assertNotNull(detected)
        assertEquals("/sys/class/power_supply/battery/night_charging", detected!!.path)

        val inactiveOut = """
            /sys/class/power_supply/battery/night_charging=0
            /sys/class/power_supply/battery/input_suspend=0
        """.trimIndent()
        assertNull(BypassChargingManager.parseActiveSwitchOutput(inactiveOut))
    }
}

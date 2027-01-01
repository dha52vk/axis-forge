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
    fun computeCoolChargeLimitLevel_mapsPresetsProportionally() {
        assertEquals(11, BypassChargingManager.computeCoolChargeLimitLevel(16, BypassChargingManager.PRESET_LIGHT))
        assertEquals(14, BypassChargingManager.computeCoolChargeLimitLevel(16, BypassChargingManager.PRESET_BALANCED))
        assertEquals(15, BypassChargingManager.computeCoolChargeLimitLevel(16, BypassChargingManager.PRESET_MAX_COOL))
        assertEquals(2, BypassChargingManager.computeCoolChargeLimitLevel(3, BypassChargingManager.PRESET_MAX_COOL))
        assertEquals(2, BypassChargingManager.computeCoolChargeLimitLevel(2, BypassChargingManager.PRESET_MAX_COOL))
        assertEquals(1, BypassChargingManager.computeCoolChargeLimitLevel(1, BypassChargingManager.PRESET_LIGHT))
        assertEquals("1500000", BypassChargingManager.coolChargeCurrentUa(BypassChargingManager.PRESET_LIGHT))
        assertEquals("1000000", BypassChargingManager.coolChargeCurrentUa(BypassChargingManager.PRESET_BALANCED))
        assertEquals("500000", BypassChargingManager.coolChargeCurrentUa(BypassChargingManager.PRESET_MAX_COOL))
    }

    @Test
    fun lowBatteryWarningBucket_returnsExpectedThresholds() {
        assertEquals(Int.MAX_VALUE, BypassChargingManager.lowBatteryWarningBucket(-1))
        assertEquals(Int.MAX_VALUE, BypassChargingManager.lowBatteryWarningBucket(0))
        assertEquals(Int.MAX_VALUE, BypassChargingManager.lowBatteryWarningBucket(21))
        assertEquals(20, BypassChargingManager.lowBatteryWarningBucket(20))
        assertEquals(20, BypassChargingManager.lowBatteryWarningBucket(16))
        assertEquals(15, BypassChargingManager.lowBatteryWarningBucket(15))
        assertEquals(15, BypassChargingManager.lowBatteryWarningBucket(11))
        assertEquals(10, BypassChargingManager.lowBatteryWarningBucket(10))
        assertEquals(10, BypassChargingManager.lowBatteryWarningBucket(5))
    }
}

package com.dha.axisforge

import com.dha.axisforge.model.AutoTapConfig
import com.dha.axisforge.model.FpsCameraConfig
import com.dha.axisforge.model.JoystickConfig
import com.dha.axisforge.model.MacroConfig
import com.dha.axisforge.model.MappedKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyMapProfileTest {

    @Test
    fun jsonRoundTrip_preservesProfileFieldsAndHotkeys() {
        val original = KeyMapProfile(
            packageName = "com.dts.freefireth",
            name = "Slot 1",
            screenWidth = 2400,
            screenHeight = 1080,
            keys = listOf(MappedKey(keyCode = "BTN_LEFT", keyLabel = "M-L", x = 1800, y = 720, size = 90)),
            fpsCamera = FpsCameraConfig(
                enabled = true,
                centerX = 1200,
                centerY = 540,
                sensitivityX = 2.5f,
                sensitivityY = 1.8f,
                resistanceRatio = 80f,
                resistanceRatioY = 40f,
                adsEnabled = true,
                adsTriggerKey = "BTN_RIGHT",
                adsMode = 1,
                adsSensitivityX = 1.2f,
                adsSensitivityY = 0.9f,
                idleRecenterEnabled = true,
                idleRecenterDelayMs = 600,
                fireSensYEnabled = true,
                fireSensitivityY = 1.35f
            ),
            joystick = JoystickConfig(enabled = true, centerX = 320, centerY = 760, radius = 140),
            hideOverlayKey = "KEY_GRAVE",
            mapperToggleKey = "KEY_F1",
            mappingSwitchKey = "KEY_F2",
            slotSwitchKeys = mapOf(1 to "KEY_1", 2 to "KEY_2"),
            autoTaps = listOf(AutoTapConfig(key = "KEY_T", rate = 15, x = 500, y = 500)),
            macros = listOf(MacroConfig(key = "KEY_C", text = "tap 100 100"))
        )

        val json = original.toJsonString()
        val parsed = KeyMapProfile.fromJsonString(json)

        assertEquals(original.packageName, parsed.packageName)
        assertEquals(original.name, parsed.name)
        assertEquals(original.screenWidth, parsed.screenWidth)
        assertEquals(original.screenHeight, parsed.screenHeight)
        assertEquals(original.keys.size, parsed.keys.size)
        assertEquals(original.keys[0].keyCode, parsed.keys[0].keyCode)
        assertEquals(original.keys[0].x, parsed.keys[0].x)
        assertEquals(original.fpsCamera.sensitivityX, parsed.fpsCamera.sensitivityX, 0.001f)
        assertEquals(original.fpsCamera.resistanceRatio, parsed.fpsCamera.resistanceRatio, 0.001f)
        assertEquals(original.fpsCamera.resistanceRatioY, parsed.fpsCamera.resistanceRatioY, 0.001f)
        assertEquals(original.fpsCamera.adsEnabled, parsed.fpsCamera.adsEnabled)
        assertEquals(original.fpsCamera.adsMode, parsed.fpsCamera.adsMode)
        assertEquals(original.fpsCamera.adsSensitivityX, parsed.fpsCamera.adsSensitivityX, 0.001f)
        assertEquals(original.fpsCamera.idleRecenterEnabled, parsed.fpsCamera.idleRecenterEnabled)
        assertEquals(original.fpsCamera.idleRecenterDelayMs, parsed.fpsCamera.idleRecenterDelayMs)
        assertEquals(original.fpsCamera.fireSensYEnabled, parsed.fpsCamera.fireSensYEnabled)
        assertEquals(original.fpsCamera.fireSensitivityY, parsed.fpsCamera.fireSensitivityY, 0.001f)
        assertEquals(original.joystick.radius, parsed.joystick.radius)
        assertEquals(original.slotSwitchKeys, parsed.slotSwitchKeys)
        assertEquals(original.autoTaps.size, parsed.autoTaps.size)
        assertEquals(original.macros[0].text, parsed.macros[0].text)
    }

    @Test
    fun fromJson_legacyMinimalJsonUsesSafeDefaults() {
        val legacy = JSONObject().apply {
            put("packageName", "com.example.game")
            put("name", "Legacy")
            put("fpsCamera", JSONObject().apply {
                put("enabled", true)
                put("sensitivityX", 2.0)
            })
        }

        val parsed = KeyMapProfile.fromJson(legacy)
        assertEquals("com.example.game", parsed.packageName)
        assertTrue(parsed.fpsCamera.enabled)
        assertEquals(2.0f, parsed.fpsCamera.sensitivityX, 0.001f)
        assertFalse(parsed.fpsCamera.idleRecenterEnabled)
        assertFalse(parsed.fpsCamera.fireSensYEnabled)
        assertEquals(0, parsed.keys.size)
        assertEquals(0, parsed.slotSwitchKeys.size)
    }
}

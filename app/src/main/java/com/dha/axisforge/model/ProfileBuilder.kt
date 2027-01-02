package com.dha.axisforge.model

import android.content.Context
import com.dha.axisforge.engine.EvdevKeyMapper

object ProfileBuilder {

    fun build(
        context: Context,
        pkg: String,
        slot: Int,
        screenWidth: Int,
        screenHeight: Int
    ): KeyMapProfile {
        val kp = AppPreferences.keyPositionsPrefs(context)
        val positions = AppPreferences.loadPositions(context, pkg, slot)
        val mappedKeys = mutableListOf<MappedKey>()
        var fpsCenterX = (screenWidth * 0.72f).toInt()
        var fpsCenterY = (screenHeight * 0.5f).toInt()
        var fpsEnabled = false
        var joyCenterX = (screenWidth * 0.18f).toInt()
        var joyCenterY = (screenHeight * 0.72f).toInt()
        var joyRadius = 120
        var joyEnabled = false

        positions.forEach { pos ->
            val px = (AppPreferences.coordToRatioX(pos.x) * screenWidth).toInt().coerceIn(0, screenWidth.coerceAtLeast(1))
            val py = (AppPreferences.coordToRatioY(pos.y) * screenHeight).toInt().coerceIn(0, screenHeight.coerceAtLeast(1))
            val sizePx = if (pos.sizeRatio > 0f) (pos.sizeRatio * screenWidth).toInt().coerceAtLeast(28) else pos.size.coerceAtLeast(80)
            when (pos.key) {
                "KEY_FPS_LOOK" -> {
                    fpsEnabled = true
                    fpsCenterX = px
                    fpsCenterY = py
                }
                "KEY_WASD_JOYSTICK" -> {
                    joyEnabled = true
                    joyCenterX = px
                    joyCenterY = py
                    joyRadius = (sizePx / 2).coerceIn(40, 400)
                }
                "KEY_HIDE_OVERLAY" -> Unit
                else -> if (!pos.key.startsWith("KEY_AUTO_TAP_") &&
                    !pos.key.startsWith("KEY_MACRO_") &&
                    !pos.key.startsWith("KEY_RADIAL_") &&
                    !pos.key.startsWith("KEY_RELEASE_TAP_") &&
                    pos.key != "KEY_SWITCH_MAPPING"
                ) {
                    val actType = KeyActionType.fromOrdinal(pos.actionType)
                    val endX = if (pos.swipeEndX >= 0f) (AppPreferences.coordToRatioX(pos.swipeEndX) * screenWidth).toInt().coerceIn(0, screenWidth.coerceAtLeast(1)) else (px + 180).coerceAtMost(screenWidth)
                    val endY = if (pos.swipeEndY >= 0f) (AppPreferences.coordToRatioY(pos.swipeEndY) * screenHeight).toInt().coerceIn(0, screenHeight.coerceAtLeast(1)) else py
                    mappedKeys.add(
                        MappedKey(
                            keyCode = pos.key,
                            keyLabel = pos.key.removePrefix("KEY_").removePrefix("BTN_"),
                            x = px,
                            y = py,
                            size = sizePx,
                            actionType = actType,
                            swipeEndX = if (actType == KeyActionType.SWIPE) endX else 0,
                            swipeEndY = if (actType == KeyActionType.SWIPE) endY else 0
                        )
                    )
                }
            }
        }

        val resistOffX = kp.getBoolean(KeyPositionManager.fpsResistanceOffKey(pkg, slot), true)
        val resistX = if (resistOffX) 0f else kp.getFloat(KeyPositionManager.fpsResistanceKey(pkg, slot), 50.0f)
        val resistOffY = kp.getBoolean(KeyPositionManager.fpsResistanceOffYKey(pkg, slot), true)
        val resistY = if (resistOffY) 0f else kp.getFloat(KeyPositionManager.fpsResistanceYKey(pkg, slot), 50.0f)

        val fpsCfg = FpsCameraConfig(
            enabled = fpsEnabled,
            centerX = fpsCenterX,
            centerY = fpsCenterY,
            radius = 300,
            sensitivity = 1.0f,
            sensitivityX = kp.getFloat(KeyPositionManager.fpsSensXKey(pkg, slot), 1.0f),
            sensitivityY = kp.getFloat(KeyPositionManager.fpsSensYKey(pkg, slot), 1.0f),
            invertX = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_x", slot), false),
            invertY = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_y", slot), false),
            triggerKey = kp.getString(KeyPositionManager.fpsTriggerKey(pkg, slot), "KEY_RIGHT_MOUSE") ?: "KEY_RIGHT_MOUSE",
            resistanceRatio = resistX,
            edgeResetMode = kp.getInt(KeyPositionManager.fpsEdgeResetModeKey(pkg, slot), 0),
            mousePollingRate = AppPreferences.getMousePollingRate(context, pkg),
            resistanceRatioY = resistY,
            cursorRestoreMode = kp.getInt(KeyPositionManager.fpsCursorRestoreModeKey(pkg, slot), 0).coerceIn(0, 1),
            adsEnabled = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_ads_enabled", slot), false),
            adsTriggerKey = kp.getString(KeyPositionManager.slotKey(pkg, "fps_ads_key", slot), "BTN_RIGHT") ?: "BTN_RIGHT",
            adsMode = kp.getInt(KeyPositionManager.slotKey(pkg, "fps_ads_mode", slot), 0).coerceIn(0, 2),
            adsSensitivityX = kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_x", slot), 0.6f),
            adsSensitivityY = kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_y", slot), 0.6f),
            idleRecenterEnabled = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_idle_recenter", slot), false),
            idleRecenterDelayMs = kp.getInt(KeyPositionManager.slotKey(pkg, "fps_idle_recenter_ms", slot), 120).coerceIn(50, 5000),
            fireSensYEnabled = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_fire_y_enabled", slot), false),
            fireSensitivityY = kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_fire_sens_y", slot), 1.5f),
            displayDensityDpi = context.resources.displayMetrics.densityDpi
        )

        val joyCfg = JoystickConfig(
            enabled = joyEnabled,
            centerX = joyCenterX,
            centerY = joyCenterY,
            radius = joyRadius,
            deadZone = 0.15f,
            delay = kp.getInt(KeyPositionManager.joyDelayKey(pkg, slot), 10),
            keyUp = kp.getString(KeyPositionManager.joyKeyUp(pkg, slot), "KEY_W") ?: "KEY_W",
            keyDown = kp.getString(KeyPositionManager.joyKeyDown(pkg, slot), "KEY_S") ?: "KEY_S",
            keyLeft = kp.getString(KeyPositionManager.joyKeyLeft(pkg, slot), "KEY_A") ?: "KEY_A",
            keyRight = kp.getString(KeyPositionManager.joyKeyRight(pkg, slot), "KEY_D") ?: "KEY_D",
            oppositeCancellation = kp.getBoolean(KeyPositionManager.joyOppositeCancellationKey(pkg, slot), false),
            followFinger = true
        )

        val cursorSens = AppPreferences.getCursorSensitivity(context, pkg) / 10f
        val vmCfg = VirtualMouseConfig(
            enabled = true,
            startX = screenWidth / 2,
            startY = screenHeight / 2,
            size = AppPreferences.getCursorSizePx(context),
            color = -1,
            sensitivity = cursorSens.coerceIn(0.1f, 10f)
        )

        val autoTaps = AppPreferences.loadAutoTaps(context, pkg, slot).map {
            AutoTapConfig(
                key = it.key,
                rate = it.rate.coerceIn(1, 100),
                x = (AppPreferences.coordToRatioX(it.x) * screenWidth).toInt(),
                y = (AppPreferences.coordToRatioY(it.y) * screenHeight).toInt(),
                clickAtCursor = it.clickAtCursor
            )
        }
        val macros = AppPreferences.loadMacros(context, pkg, slot).map { MacroConfig(it.key, it.text) }
        val radials = AppPreferences.loadRadials(context, pkg, slot).map {
            RadialConfig(it.key, it.delay.coerceIn(0, 2000), (AppPreferences.coordToRatioX(it.x) * screenWidth).toInt(), (AppPreferences.coordToRatioY(it.y) * screenHeight).toInt())
        }
        val releaseTaps = AppPreferences.loadReleaseTaps(context, pkg, slot).map {
            ReleaseTapConfig(it.key, it.ms.coerceIn(1, 5000), (AppPreferences.coordToRatioX(it.x) * screenWidth).toInt(), (AppPreferences.coordToRatioY(it.y) * screenHeight).toInt())
        }

        return KeyMapProfile(
            packageName = pkg,
            name = AppPreferences.getSlotName(context, pkg, slot),
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            keys = mappedKeys,
            fpsCamera = fpsCfg,
            joystick = joyCfg,
            virtualMouse = vmCfg,
            hideOverlayKey = kp.getString(KeyPositionManager.hideOverlayKey(pkg, slot), "").orEmpty()
                .let { if (EvdevKeyMapper.normalize(it) == "BTN_LEFT") "" else it },
            mapperToggleKey = kp.getString(KeyPositionManager.mapperToggleKey(pkg, slot), "").orEmpty(),
            mappingSwitchKey = AppPreferences.getSwitchKey(context, pkg),
            resetAimKey = AppPreferences.getResetAimKey(context, pkg),
            slotSwitchKeys = AppPreferences.getAllSlotSwitchKeys(context, pkg),
            autoTaps = autoTaps,
            macros = macros,
            radials = radials,
            releaseTaps = releaseTaps
        )
    }
}

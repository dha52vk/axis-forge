package com.dha.axisforge.model

import org.json.JSONObject

enum class KeyActionType(val code: Int) {
    TAP(0),
    HOLD(1),
    SWIPE(2),
    TOGGLE(3);

    companion object {
        fun fromOrdinal(ordinal: Int): KeyActionType {
            return entries.getOrElse(ordinal) { TAP }
        }
    }
}

data class MappedKey(
    val keyCode: String = "",
    val keyLabel: String = "",
    val x: Int = 0,
    val y: Int = 0,
    val size: Int = 80,
    val actionType: KeyActionType = KeyActionType.TAP,
    val swipeEndX: Int = 0,
    val swipeEndY: Int = 0
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("keyCode", keyCode)
        put("keyLabel", keyLabel)
        put("x", x)
        put("y", y)
        put("size", size)
        put("actionType", actionType.ordinal)
        put("swipeEndX", swipeEndX)
        put("swipeEndY", swipeEndY)
    }

    companion object {
        fun fromJson(json: JSONObject): MappedKey = MappedKey(
            keyCode = json.optString("keyCode", ""),
            keyLabel = json.optString("keyLabel", ""),
            x = json.optInt("x", 0),
            y = json.optInt("y", 0),
            size = json.optInt("size", 80),
            actionType = KeyActionType.fromOrdinal(json.optInt("actionType", 0)),
            swipeEndX = json.optInt("swipeEndX", 0),
            swipeEndY = json.optInt("swipeEndY", 0)
        )
    }
}

data class FpsCameraConfig(
    val enabled: Boolean = false,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val radius: Int = 300,
    val sensitivity: Float = 1.0f,
    val sensitivityX: Float = 1.0f,
    val sensitivityY: Float = 1.0f,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val triggerKey: String = "KEY_RIGHT_MOUSE",
    val resistanceRatio: Float = 50.0f,
    val edgeResetMode: Int = 0,
    val mousePollingRate: Int = 250,
    val resistanceRatioY: Float = 0.0f,
    val cursorRestoreMode: Int = 0,
    val adsEnabled: Boolean = false,
    val adsTriggerKey: String = "BTN_RIGHT",
    val adsMode: Int = 0, // 0=Hold, 1=Toggle, 2=Hybrid
    val adsSensitivityX: Float = 0.6f,
    val adsSensitivityY: Float = 0.6f,
    val idleRecenterEnabled: Boolean = false,
    val idleRecenterDelayMs: Int = 120,
    val fireSensYEnabled: Boolean = false,
    val fireSensitivityY: Float = 1.5f,
    val displayDensityDpi: Int = 0
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("centerX", centerX)
        put("centerY", centerY)
        put("radius", radius)
        put("sensitivity", sensitivity.toDouble())
        put("sensitivityX", sensitivityX.toDouble())
        put("sensitivityY", sensitivityY.toDouble())
        put("invertX", invertX)
        put("invertY", invertY)
        put("triggerKey", triggerKey)
        put("resistanceOff", resistanceRatio <= 0f)
        put("resistanceRatio", resistanceRatio.toDouble())
        put("resistanceOffY", resistanceRatioY <= 0f)
        put("resistanceRatioY", resistanceRatioY.toDouble())
        put("edgeResetEnabled", edgeResetMode != 0)
        put("edgeResetMode", edgeResetMode)
        put("mousePollingRate", mousePollingRate)
        put("cursorRestoreMode", cursorRestoreMode)
        put("adsEnabled", adsEnabled)
        put("adsTriggerKey", adsTriggerKey)
        put("adsMode", adsMode)
        put("adsSensitivityX", adsSensitivityX.toDouble())
        put("adsSensitivityY", adsSensitivityY.toDouble())
        put("idleRecenterEnabled", idleRecenterEnabled)
        put("idleRecenterDelayMs", idleRecenterDelayMs)
        put("fireSensYEnabled", fireSensYEnabled)
        put("fireSensitivityY", fireSensitivityY.toDouble())
        put("displayDensityDpi", displayDensityDpi)
    }

    companion object {
        fun fromJson(json: JSONObject): FpsCameraConfig {
            val baseSens = json.optDouble("sensitivity", 1.0).toFloat()
            val sensX = json.optDouble("sensitivityX", baseSens.toDouble()).toFloat()
            val sensY = json.optDouble("sensitivityY", baseSens.toDouble()).toFloat()
            val resistanceOff = json.optBoolean("resistanceOff", true)
            val resistX = if (resistanceOff) 0f else json.optDouble("resistanceRatio", 50.0).toFloat()
            val resistanceOffY = json.optBoolean("resistanceOffY", true)
            val resistY = if (resistanceOffY) 0f else json.optDouble("resistanceRatioY", 50.0).toFloat()
            val legacyEdge = json.optBoolean("edgeResetEnabled", false)
            val edgeMode = json.optInt("edgeResetMode", if (legacyEdge) 1 else 0)
            return FpsCameraConfig(
                enabled = json.optBoolean("enabled", false),
                centerX = json.optInt("centerX", 0),
                centerY = json.optInt("centerY", 0),
                radius = json.optInt("radius", 300),
                sensitivity = baseSens,
                sensitivityX = sensX,
                sensitivityY = sensY,
                invertX = json.optBoolean("invertX", false),
                invertY = json.optBoolean("invertY", false),
                triggerKey = json.optString("triggerKey", "KEY_RIGHT_MOUSE"),
                resistanceRatio = resistX,
                edgeResetMode = edgeMode,
                mousePollingRate = json.optInt("mousePollingRate", 250),
                resistanceRatioY = resistY,
                cursorRestoreMode = json.optInt("cursorRestoreMode", 0).coerceIn(0, 1),
                adsEnabled = json.optBoolean("adsEnabled", false),
                adsTriggerKey = json.optString("adsTriggerKey", "BTN_RIGHT"),
                adsMode = json.optInt("adsMode", 0).coerceIn(0, 2),
                adsSensitivityX = json.optDouble("adsSensitivityX", 0.6).toFloat(),
                adsSensitivityY = json.optDouble("adsSensitivityY", 0.6).toFloat(),
                idleRecenterEnabled = json.optBoolean("idleRecenterEnabled", false),
                idleRecenterDelayMs = json.optInt("idleRecenterDelayMs", 120).coerceIn(50, 5000),
                fireSensYEnabled = json.optBoolean("fireSensYEnabled", false),
                fireSensitivityY = json.optDouble("fireSensitivityY", 1.5).toFloat(),
                displayDensityDpi = json.optInt("displayDensityDpi", 0)
            )
        }
    }
}

data class JoystickConfig(
    val enabled: Boolean = false,
    val centerX: Int = 0,
    val centerY: Int = 0,
    val radius: Int = 120,
    val deadZone: Float = 0.15f,
    val delay: Int = 10,
    val keyUp: String = "KEY_W",
    val keyDown: String = "KEY_S",
    val keyLeft: String = "KEY_A",
    val keyRight: String = "KEY_D",
    val oppositeCancellation: Boolean = false,
    val followFinger: Boolean = true
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("centerX", centerX)
        put("centerY", centerY)
        put("radius", radius)
        put("deadZone", deadZone.toDouble())
        put("delay", delay)
        put("keyUp", keyUp)
        put("keyDown", keyDown)
        put("keyLeft", keyLeft)
        put("keyRight", keyRight)
        put("oppositeCancellation", oppositeCancellation)
        put("followFinger", followFinger)
    }

    companion object {
        fun fromJson(json: JSONObject): JoystickConfig = JoystickConfig(
            enabled = json.optBoolean("enabled", false),
            centerX = json.optInt("centerX", 0),
            centerY = json.optInt("centerY", 0),
            radius = json.optInt("radius", 120),
            deadZone = json.optDouble("deadZone", 0.15).toFloat(),
            delay = json.optInt("delay", 10),
            keyUp = json.optString("keyUp", "KEY_W"),
            keyDown = json.optString("keyDown", "KEY_S"),
            keyLeft = json.optString("keyLeft", "KEY_A"),
            keyRight = json.optString("keyRight", "KEY_D"),
            oppositeCancellation = json.optBoolean("oppositeCancellation", false),
            followFinger = json.optBoolean("followFinger", true)
        )
    }
}

data class VirtualMouseConfig(
    val enabled: Boolean = true,
    val startX: Int = 100,
    val startY: Int = 100,
    val size: Int = 40,
    val color: Int = -1,
    val sensitivity: Float = 1.0f
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("startX", startX)
        put("startY", startY)
        put("size", size)
        put("color", color)
        put("sensitivity", sensitivity.toDouble())
    }

    companion object {
        fun fromJson(json: JSONObject): VirtualMouseConfig = VirtualMouseConfig(
            enabled = json.optBoolean("enabled", true),
            startX = json.optInt("startX", 100),
            startY = json.optInt("startY", 100),
            size = json.optInt("size", 40),
            color = json.optInt("color", -1),
            sensitivity = json.optDouble("sensitivity", 1.0).toFloat()
        )
    }
}

data class AutoTapConfig(
    val key: String = "",
    val rate: Int = 10,
    val x: Int = 0,
    val y: Int = 0,
    val clickAtCursor: Boolean = false
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("rate", rate)
        put("x", x)
        put("y", y)
        put("clickAtCursor", clickAtCursor)
    }

    companion object {
        fun fromJson(json: JSONObject): AutoTapConfig = AutoTapConfig(
            key = json.optString("key", ""),
            rate = json.optInt("rate", 10),
            x = json.optInt("x", 0),
            y = json.optInt("y", 0),
            clickAtCursor = json.optBoolean("clickAtCursor", false)
        )
    }
}

data class MacroConfig(
    val key: String = "",
    val text: String = ""
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("text", text)
    }

    companion object {
        fun fromJson(json: JSONObject): MacroConfig = MacroConfig(
            key = json.optString("key", ""),
            text = json.optString("text", "")
        )
    }
}

data class RadialConfig(
    val key: String = "",
    val delay: Int = 100,
    val x: Int = 0,
    val y: Int = 0
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("delay", delay)
        put("x", x)
        put("y", y)
    }

    companion object {
        fun fromJson(json: JSONObject): RadialConfig = RadialConfig(
            key = json.optString("key", ""),
            delay = json.optInt("delay", 100),
            x = json.optInt("x", 0),
            y = json.optInt("y", 0)
        )
    }
}

data class ReleaseTapConfig(
    val key: String = "",
    val ms: Int = 10,
    val x: Int = 0,
    val y: Int = 0
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("ms", ms)
        put("x", x)
        put("y", y)
    }

    companion object {
        fun fromJson(json: JSONObject): ReleaseTapConfig = ReleaseTapConfig(
            key = json.optString("key", ""),
            ms = json.optInt("ms", 10),
            x = json.optInt("x", 0),
            y = json.optInt("y", 0)
        )
    }
}

data class CrosshairConfig(
    val dotEnabled: Boolean = false,
    val lineEnabled: Boolean = false,
    val outlineEnabled: Boolean = false,
    val color: Int = -1,
    val thickness: Int = 3,
    val lineSize: Int = 10,
    val lineOffset: Int = 5,
    val outerSize: Int = 20,
    val customPosition: Boolean = false,
    val posX: Float = 0.5f,
    val posY: Float = 0.5f
) {
    val isAnyEnabled: Boolean get() = dotEnabled || lineEnabled || outlineEnabled
}

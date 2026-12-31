package com.dha.axisforge

import com.dha.axisforge.model.AutoTapConfig
import com.dha.axisforge.model.FpsCameraConfig
import com.dha.axisforge.model.JoystickConfig
import com.dha.axisforge.model.MacroConfig
import com.dha.axisforge.model.MappedKey
import com.dha.axisforge.model.RadialConfig
import com.dha.axisforge.model.ReleaseTapConfig
import com.dha.axisforge.model.VirtualMouseConfig
import org.json.JSONArray
import org.json.JSONObject

data class KeyMapProfile(
    val packageName: String = "",
    val name: String = "",
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val keys: List<MappedKey> = emptyList(),
    val fpsCamera: FpsCameraConfig = FpsCameraConfig(),
    val joystick: JoystickConfig = JoystickConfig(),
    val virtualMouse: VirtualMouseConfig = VirtualMouseConfig(),
    val hideOverlayKey: String = "",
    val mapperToggleKey: String = "",
    val mappingSwitchKey: String = "",
    val slotSwitchKeys: Map<Int, String> = emptyMap(),
    val autoTaps: List<AutoTapConfig> = emptyList(),
    val macros: List<MacroConfig> = emptyList(),
    val radials: List<RadialConfig> = emptyList(),
    val releaseTaps: List<ReleaseTapConfig> = emptyList()
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("name", name)
        put("screenWidth", screenWidth)
        put("screenHeight", screenHeight)
        put("keys", JSONArray().apply { keys.forEach { put(it.toJson()) } })
        put("fpsCamera", fpsCamera.toJson())
        put("joystick", joystick.toJson())
        put("virtualMouse", virtualMouse.toJson())
        put("hideOverlayKey", hideOverlayKey)
        put("mapperToggleKey", mapperToggleKey)
        put("mappingSwitchKey", mappingSwitchKey)
        put("slotSwitchKeys", JSONObject().apply {
            slotSwitchKeys.forEach { (slot, key) ->
                if (slot > 0 && key.isNotEmpty()) put(slot.toString(), key)
            }
        })
        put("autoTaps", JSONArray().apply { autoTaps.forEach { put(it.toJson()) } })
        put("macros", JSONArray().apply { macros.forEach { put(it.toJson()) } })
        put("radials", JSONArray().apply { radials.forEach { put(it.toJson()) } })
        put("releaseTaps", JSONArray().apply { releaseTaps.forEach { put(it.toJson()) } })
    }

    fun toJsonString(): String = toJson().toString()

    companion object {
        @JvmStatic
        fun fromJson(json: JSONObject): KeyMapProfile {
            val keysArr = json.optJSONArray("keys") ?: JSONArray()
            val keys = buildList {
                for (i in 0 until keysArr.length()) {
                    keysArr.optJSONObject(i)?.let { add(MappedKey.fromJson(it)) }
                }
            }
            val autoTapsArr = json.optJSONArray("autoTaps") ?: JSONArray()
            val autoTaps = buildList {
                for (i in 0 until autoTapsArr.length()) {
                    autoTapsArr.optJSONObject(i)?.let { add(AutoTapConfig.fromJson(it)) }
                }
            }
            val macrosArr = json.optJSONArray("macros") ?: JSONArray()
            val macros = buildList {
                for (i in 0 until macrosArr.length()) {
                    macrosArr.optJSONObject(i)?.let { add(MacroConfig.fromJson(it)) }
                }
            }
            val radialsArr = json.optJSONArray("radials") ?: JSONArray()
            val radials = buildList {
                for (i in 0 until radialsArr.length()) {
                    radialsArr.optJSONObject(i)?.let { add(RadialConfig.fromJson(it)) }
                }
            }
            val releaseArr = json.optJSONArray("releaseTaps") ?: JSONArray()
            val releaseTaps = buildList {
                for (i in 0 until releaseArr.length()) {
                    releaseArr.optJSONObject(i)?.let { add(ReleaseTapConfig.fromJson(it)) }
                }
            }
            val slotKeysObj = json.optJSONObject("slotSwitchKeys")
            val slotSwitchKeys = buildMap {
                if (slotKeysObj != null) {
                    val it = slotKeysObj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val slotNum = k.toIntOrNull()
                        val v = slotKeysObj.optString(k, "")
                        if (slotNum != null && slotNum > 0 && v.isNotEmpty()) {
                            put(slotNum, v)
                        }
                    }
                }
            }
            return KeyMapProfile(
                packageName = json.optString("packageName", ""),
                name = json.optString("name", ""),
                screenWidth = json.optInt("screenWidth", 0),
                screenHeight = json.optInt("screenHeight", 0),
                keys = keys,
                fpsCamera = json.optJSONObject("fpsCamera")?.let(FpsCameraConfig::fromJson) ?: FpsCameraConfig(),
                joystick = json.optJSONObject("joystick")?.let(JoystickConfig::fromJson) ?: JoystickConfig(),
                virtualMouse = json.optJSONObject("virtualMouse")?.let(VirtualMouseConfig::fromJson) ?: VirtualMouseConfig(),
                hideOverlayKey = json.optString("hideOverlayKey", ""),
                mapperToggleKey = json.optString("mapperToggleKey", ""),
                mappingSwitchKey = json.optString("mappingSwitchKey", ""),
                slotSwitchKeys = slotSwitchKeys,
                autoTaps = autoTaps,
                macros = macros,
                radials = radials,
                releaseTaps = releaseTaps
            )
        }

        @JvmStatic
        fun fromJsonString(raw: String): KeyMapProfile = fromJson(JSONObject(raw))
    }
}

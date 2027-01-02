package com.dha.axisforge.model

import android.content.Context
import com.dha.axisforge.engine.EvdevKeyMapper
import org.json.JSONArray
import org.json.JSONObject

object MappingSlotPrefs {

    private val JSON_ARRAY_KEYS = setOf("positions", "auto_taps", "macros", "radials", "release_taps")
    private val JSON_STRING_KEYS = setOf(
        "slot_name", "slot_switch_key", "fps_trigger", "fps_ads_key", "hide_overlay_key", "mapper_toggle_key",
        "joy_key_up", "joy_key_down", "joy_key_left", "joy_key_right"
    )
    private val JSON_FLOAT_KEYS = setOf(
        "fps_sens_x", "fps_sens_y", "fps_resistance", "fps_resistance_y",
        "fps_ads_sens_x", "fps_ads_sens_y", "fps_fire_sens_y",
        "hide_overlay_posx", "hide_overlay_posy"
    )
    private val JSON_BOOL_KEYS = setOf(
        "fps_resistance_off", "fps_resistance_off_y", "joy_opposite_cancellation",
        "fps_invert_x", "fps_invert_y", "fps_ads_enabled",
        "fps_idle_recenter", "fps_fire_y_enabled"
    )
    private val JSON_INT_KEYS = setOf(
        "fps_edge_reset_mode", "fps_cursor_restore_mode", "mouse_polling_rate", "joy_delay",
        "fps_ads_mode", "fps_idle_recenter_ms"
    )
    private val SETTINGS_BOOL_KEYS = setOf(
        "shift_wasd_mode", "show_fps", "show_mapping_name", "show_battery_temp", "show_ram", "show_cpu",
        "fps_only_crosshair", "random_mode", "bubble_hidden", "hints_visible", "pointer_location", "cursor_area_limit"
    )
    private val SETTINGS_FLOAT_KEYS = setOf("bubble_x_ratio", "bubble_y_ratio")

    private val SLOT_COPY_KEYS = listOf(
        "positions", "auto_taps", "macros", "radials", "release_taps",
        "fps_trigger", "fps_sens_x", "fps_sens_y", "fps_resistance",
        "fps_resistance_off", "fps_resistance_y", "fps_resistance_off_y",
        "fps_edge_reset_mode", "fps_cursor_restore_mode", "mouse_polling_rate", "joy_delay",
        "fps_ads_enabled", "fps_ads_key", "fps_ads_mode", "fps_ads_sens_x", "fps_ads_sens_y",
        "fps_idle_recenter", "fps_idle_recenter_ms", "fps_fire_y_enabled", "fps_fire_sens_y",
        "joy_key_up", "joy_key_down", "joy_key_left", "joy_key_right",
        "joy_opposite_cancellation", "hide_overlay_key", "hide_overlay_posx",
        "hide_overlay_posy", "mapper_toggle_key"
    )

    private val SLOT_DELETE_KEYS = SLOT_COPY_KEYS + listOf("slot_name", "slot_switch_key")

    fun getActiveSlot(context: Context, pkg: String): Int =
        AppPreferences.mappingSlotsPrefs(context).getInt("active_$pkg", 1).coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS)

    fun setActiveSlot(context: Context, pkg: String, slot: Int) {
        AppPreferences.mappingSlotsPrefs(context).edit().putInt("active_$pkg", slot.coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS)).apply()
    }

    fun getSlotCount(context: Context, pkg: String): Int =
        AppPreferences.mappingSlotsPrefs(context).getInt("count_$pkg", 1).coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS)

    fun setSlotCount(context: Context, pkg: String, count: Int) {
        AppPreferences.mappingSlotsPrefs(context).edit().putInt("count_$pkg", count.coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS)).apply()
    }

    fun getSwitchKey(context: Context, pkg: String): String =
        AppPreferences.mappingSlotsPrefs(context).getString("switch_key_$pkg", "").orEmpty()

    fun setSwitchKey(context: Context, pkg: String, key: String) {
        AppPreferences.mappingSlotsPrefs(context).edit().putString("switch_key_$pkg", key).apply()
    }

    fun getResetAimKey(context: Context, pkg: String): String =
        AppPreferences.mappingSlotsPrefs(context).getString("reset_aim_key_$pkg", "").orEmpty()

    fun setResetAimKey(context: Context, pkg: String, key: String) {
        AppPreferences.mappingSlotsPrefs(context).edit().putString("reset_aim_key_$pkg", key).apply()
    }

    fun getSlotSwitchKey(context: Context, pkg: String, slot: Int): String =
        AppPreferences.keyPositionsPrefs(context)
            .getString(KeyPositionManager.slotKey(pkg, "slot_switch_key", slot), "")
            .orEmpty()

    fun setSlotSwitchKey(context: Context, pkg: String, slot: Int, key: String) {
        val normalized = if (key.isBlank()) "" else EvdevKeyMapper.normalize(key)
        val kp = AppPreferences.keyPositionsPrefs(context)
        val ed = kp.edit()
        if (normalized.isNotEmpty()) {
            val count = getSlotCount(context, pkg)
            for (s in 1..count) {
                if (s != slot) {
                    val existing = getSlotSwitchKey(context, pkg, s)
                    if (existing.isNotEmpty() && EvdevKeyMapper.normalize(existing) == normalized) {
                        ed.remove(KeyPositionManager.slotKey(pkg, "slot_switch_key", s))
                    }
                }
            }
            ed.putString(KeyPositionManager.slotKey(pkg, "slot_switch_key", slot), normalized)
        } else {
            ed.remove(KeyPositionManager.slotKey(pkg, "slot_switch_key", slot))
        }
        ed.apply()
    }

    fun getAllSlotSwitchKeys(context: Context, pkg: String): Map<Int, String> {
        val count = getSlotCount(context, pkg)
        return buildMap {
            for (s in 1..count) {
                val k = getSlotSwitchKey(context, pkg, s)
                if (k.isNotEmpty()) put(s, k)
            }
        }
    }

    fun getSlotName(context: Context, pkg: String, slot: Int): String {
        val key = "slot_name${KeyPositionManager.slotSuffix(slot)}_$pkg"
        val raw = AppPreferences.keyPositionsPrefs(context).getString(key, null)
        return if (!raw.isNullOrBlank()) raw.take(16) else if (slot <= 1) "mapping" else "mapping $slot"
    }

    fun setSlotName(context: Context, pkg: String, slot: Int, name: String) {
        val key = "slot_name${KeyPositionManager.slotSuffix(slot)}_$pkg"
        val sanitized = name.trim().ifEmpty { "mapping" }.take(16)
        AppPreferences.keyPositionsPrefs(context).edit().putString(key, sanitized).apply()
    }

    fun createSlot(context: Context, pkg: String, name: String? = null): Int? {
        val count = getSlotCount(context, pkg)
        if (count >= AppPreferences.MAX_MAPPING_SLOTS) return null
        val newSlot = count + 1
        setSlotCount(context, pkg, newSlot)
        setSlotName(context, pkg, newSlot, name ?: "mapping $newSlot")
        return newSlot
    }

    fun duplicateSlot(context: Context, pkg: String, sourceSlot: Int): Int? {
        val count = getSlotCount(context, pkg)
        if (count >= AppPreferences.MAX_MAPPING_SLOTS) return null
        val newSlot = count + 1
        val kp = AppPreferences.keyPositionsPrefs(context)
        val editor = kp.edit()
        val all = kp.all
        SLOT_COPY_KEYS.forEach { base ->
            val srcKey = KeyPositionManager.slotKey(pkg, base, sourceSlot)
            val dstKey = KeyPositionManager.slotKey(pkg, base, newSlot)
            when (val v = all[srcKey]) {
                is String -> editor.putString(dstKey, v)
                is Int -> editor.putInt(dstKey, v)
                is Float -> editor.putFloat(dstKey, v)
                is Boolean -> editor.putBoolean(dstKey, v)
                is Long -> editor.putLong(dstKey, v)
            }
        }
        val baseName = getSlotName(context, pkg, sourceSlot)
        val copyName = "$baseName copy".take(16)
        editor.putString("slot_name${KeyPositionManager.slotSuffix(newSlot)}_$pkg", copyName)
        editor.apply()
        setSlotCount(context, pkg, newSlot)
        return newSlot
    }

    fun deleteSlot(context: Context, pkg: String, slot: Int) {
        val count = getSlotCount(context, pkg)
        if (count <= 1) return
        val kp = AppPreferences.keyPositionsPrefs(context)
        val editor = kp.edit()
        val all = kp.all
        for (i in slot until count) {
            SLOT_DELETE_KEYS.forEach { base ->
                val dstKey = KeyPositionManager.slotKey(pkg, base, i)
                val srcKey = KeyPositionManager.slotKey(pkg, base, i + 1)
                editor.remove(dstKey)
                when (val v = all[srcKey]) {
                    is String -> editor.putString(dstKey, v)
                    is Int -> editor.putInt(dstKey, v)
                    is Float -> editor.putFloat(dstKey, v)
                    is Boolean -> editor.putBoolean(dstKey, v)
                    is Long -> editor.putLong(dstKey, v)
                }
            }
        }
        SLOT_DELETE_KEYS.forEach { base ->
            editor.remove(KeyPositionManager.slotKey(pkg, base, count))
        }
        editor.apply()
        val newCount = (count - 1).coerceAtLeast(1)
        setSlotCount(context, pkg, newCount)
        if (getActiveSlot(context, pkg) > newCount) {
            setActiveSlot(context, pkg, newCount)
        }
    }

    fun keyPositionsJsonKey(slotOrder: Int): String =
        if (slotOrder <= 1) "keyPositions" else "keyPositions$slotOrder"

    fun parseKeyPositionsSlots(root: JSONObject): List<Pair<Int, JSONObject>> {
        val numbered = mutableListOf<Pair<Int, JSONObject>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val slotNum = when {
                k == "keyPositions" -> 1
                k.startsWith("keyPositions") -> k.removePrefix("keyPositions").toIntOrNull()?.takeIf { it >= 2 }
                else -> null
            } ?: continue
            val obj = normalizeSlotObject(root.opt(k)) ?: continue
            numbered.add(slotNum to obj)
        }
        if (numbered.isNotEmpty()) {
            return numbered.sortedBy { it.first }
        }
        // Fallback for older {"mappings": [...]} format
        val legacyArr = root.optJSONArray("mappings") ?: return emptyList()
        val legacy = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until legacyArr.length()) {
            legacyArr.optJSONObject(i)?.let { legacy.add((i + 1) to it) }
        }
        return legacy
    }

    private fun normalizeSlotObject(raw: Any?): JSONObject? = when (raw) {
        is JSONObject -> raw
        is JSONArray -> JSONObject().put("positions", raw)
        is String -> runCatching { JSONObject(raw) }.getOrNull()
            ?: runCatching { JSONObject().put("positions", JSONArray(raw)) }.getOrNull()
        else -> null
    }

    fun hasAnySlotData(context: Context, pkg: String): Boolean {
        val count = getSlotCount(context, pkg)
        val kp = AppPreferences.keyPositionsPrefs(context)
        val all = kp.all
        for (slot in 1..count) {
            val suffix = "${KeyPositionManager.slotSuffix(slot)}_$pkg"
            val hasSlotKey = all.keys.any { k ->
                k.endsWith(suffix) && (slot > 1 || !k.contains("_slot"))
            }
            if (hasSlotKey) return true
        }
        return false
    }

    fun exportSlotsToJson(context: Context, pkg: String, slots: List<Int>): JSONObject {
        val root = JSONObject()
        root.put("app", pkg)

        val settingsObj = JSONObject().apply {
            put("overlay_opacity", AppPreferences.getOverlayOpacity(context, pkg))
            put("random_joystick_level", AppPreferences.getRandomJoystickLevel(context, pkg))
            put("shift_wasd_mode", AppPreferences.getShiftWasdMode(context, pkg))
            put("overlay_size", AppPreferences.getOverlaySize(context, pkg))
            put("random_mode", AppPreferences.getRandomMode(context, pkg))
            put("show_fps", AppPreferences.getShowFps(context, pkg))
            put("show_mapping_name", AppPreferences.getShowMappingName(context, pkg))
        }
        val ep = AppPreferences.enginePrefs(context)
        val pkgSuffix = "_$pkg"
        ep.all.forEach { (k, v) ->
            if (k.endsWith(pkgSuffix) && v != null) {
                val base = k.removeSuffix(pkgSuffix)
                if (!settingsObj.has(base)) {
                    putAnyJson(settingsObj, base, v)
                }
            }
        }
        root.put("settings", settingsObj)

        val kp = AppPreferences.keyPositionsPrefs(context)
        val kpAll = kp.all
        slots.forEachIndexed { index, slot ->
            val slotObj = JSONObject()
            val slotSuffix = KeyPositionManager.slotSuffix(slot)
            val fullSuffix = "${slotSuffix}_$pkg"
            kpAll.forEach { (k, v) ->
                if (v == null || !k.endsWith(fullSuffix)) return@forEach
                val withoutPkg = k.removeSuffix(pkgSuffix)
                val base = if (slot <= 1) {
                    if (Regex("_slot\\d+$").containsMatchIn(withoutPkg)) return@forEach
                    withoutPkg
                } else {
                    if (!withoutPkg.endsWith(slotSuffix)) return@forEach
                    withoutPkg.removeSuffix(slotSuffix)
                }
                putAnyJson(slotObj, base, v)
            }
            if (!slotObj.has("slot_name")) slotObj.put("slot_name", getSlotName(context, pkg, slot))
            if (!slotObj.has("positions")) slotObj.put("positions", kp.getString(KeyPositionManager.positionsKey(pkg, slot), "[]"))
            if (!slotObj.has("auto_taps")) slotObj.put("auto_taps", kp.getString(KeyPositionManager.autoTapsKey(pkg, slot), "[]"))
            if (!slotObj.has("macros")) slotObj.put("macros", kp.getString(KeyPositionManager.macrosKey(pkg, slot), "[]"))
            if (!slotObj.has("radials")) slotObj.put("radials", kp.getString(KeyPositionManager.radialsKey(pkg, slot), "[]"))
            if (!slotObj.has("release_taps")) slotObj.put("release_taps", kp.getString(KeyPositionManager.releaseTapsKey(pkg, slot), "[]"))
            if (!slotObj.has("fps_trigger")) slotObj.put("fps_trigger", kp.getString(KeyPositionManager.fpsTriggerKey(pkg, slot), "KEY_RIGHT_MOUSE"))
            if (!slotObj.has("fps_sens_x")) slotObj.put("fps_sens_x", kp.getFloat(KeyPositionManager.fpsSensXKey(pkg, slot), 1.0f).toDouble())
            if (!slotObj.has("fps_sens_y")) slotObj.put("fps_sens_y", kp.getFloat(KeyPositionManager.fpsSensYKey(pkg, slot), 1.0f).toDouble())
            if (!slotObj.has("fps_resistance")) slotObj.put("fps_resistance", kp.getFloat(KeyPositionManager.fpsResistanceKey(pkg, slot), 50.0f).toDouble())
            if (!slotObj.has("fps_resistance_y")) slotObj.put("fps_resistance_y", kp.getFloat(KeyPositionManager.fpsResistanceYKey(pkg, slot), 50.0f).toDouble())
            if (!slotObj.has("fps_edge_reset_mode")) slotObj.put("fps_edge_reset_mode", kp.getInt(KeyPositionManager.fpsEdgeResetModeKey(pkg, slot), 0))
            if (!slotObj.has("fps_cursor_restore_mode")) slotObj.put("fps_cursor_restore_mode", kp.getInt(KeyPositionManager.fpsCursorRestoreModeKey(pkg, slot), 0))
            if (!slotObj.has("mouse_polling_rate")) slotObj.put("mouse_polling_rate", kp.getInt(KeyPositionManager.mousePollingRateKey(pkg, slot), 250))
            if (!slotObj.has("joy_delay")) slotObj.put("joy_delay", kp.getInt(KeyPositionManager.joyDelayKey(pkg, slot), 10))
            if (!slotObj.has("joy_key_up")) slotObj.put("joy_key_up", kp.getString(KeyPositionManager.joyKeyUp(pkg, slot), "KEY_W"))
            if (!slotObj.has("joy_key_down")) slotObj.put("joy_key_down", kp.getString(KeyPositionManager.joyKeyDown(pkg, slot), "KEY_S"))
            if (!slotObj.has("joy_key_left")) slotObj.put("joy_key_left", kp.getString(KeyPositionManager.joyKeyLeft(pkg, slot), "KEY_A"))
            if (!slotObj.has("joy_key_right")) slotObj.put("joy_key_right", kp.getString(KeyPositionManager.joyKeyRight(pkg, slot), "KEY_D"))
            if (!slotObj.has("joy_opposite_cancellation")) slotObj.put("joy_opposite_cancellation", kp.getBoolean(KeyPositionManager.joyOppositeCancellationKey(pkg, slot), false))
            if (!slotObj.has("hide_overlay_key")) slotObj.put("hide_overlay_key", kp.getString(KeyPositionManager.hideOverlayKey(pkg, slot), ""))
            if (!slotObj.has("mapper_toggle_key")) slotObj.put("mapper_toggle_key", kp.getString(KeyPositionManager.mapperToggleKey(pkg, slot), ""))
            root.put(keyPositionsJsonKey(index + 1), slotObj)
        }
        return root
    }

    private fun putAnyJson(target: JSONObject, key: String, value: Any) {
        when (value) {
            is Boolean, is Int, is Long, is String -> target.put(key, value)
            is Float -> if (value.isFinite()) target.put(key, value.toDouble())
            is Double -> if (value.isFinite()) target.put(key, value)
            else -> target.put(key, value.toString())
        }
    }

    private fun coerceJsonArrayString(value: Any?): String = when (value) {
        is JSONArray -> value.toString()
        is JSONObject -> JSONArray().put(value).toString()
        is String -> runCatching { JSONArray(value).toString() }.getOrDefault("[]")
        else -> "[]"
    }

    private fun coerceJsonBoolean(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> when (value.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }
        else -> null
    }

    private fun coerceJsonInt(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull() ?: value.trim().toFloatOrNull()?.toInt()
        else -> null
    }

    private fun coerceJsonFloat(value: Any?): Float? = when (value) {
        is Number -> value.toFloat()
        is String -> value.trim().toFloatOrNull()
        else -> null
    }

    fun importSettingsFromJson(context: Context, pkg: String, root: JSONObject) {
        val rawSettings = root.opt("settings")
        val settingsObj = when (rawSettings) {
            is JSONObject -> rawSettings
            is String -> runCatching { JSONObject(rawSettings) }.getOrNull()
            else -> null
        } ?: return
        val ed = AppPreferences.enginePrefs(context).edit()
        val keys = settingsObj.keys()
        while (keys.hasNext()) {
            val base = keys.next()
            val v = settingsObj.opt(base) ?: continue
            if (v === JSONObject.NULL) continue
            val prefKey = KeyPositionManager.settingKey(base, pkg)
            if (SETTINGS_BOOL_KEYS.contains(base) || v is Boolean) {
                coerceJsonBoolean(v)?.let { ed.putBoolean(prefKey, it) }
            } else if (SETTINGS_FLOAT_KEYS.contains(base) || v is Double || v is Float) {
                coerceJsonFloat(v)?.let { ed.putFloat(prefKey, it) }
            } else {
                coerceJsonInt(v)?.let { ed.putInt(prefKey, it) }
            }
        }
        ed.apply()
    }

    fun importSlotFromJson(context: Context, pkg: String, obj: JSONObject, targetSlot: Int) {
        val kp = AppPreferences.keyPositionsPrefs(context)
        val ed = kp.edit()
        val suffix = KeyPositionManager.slotSuffix(targetSlot)
        val name = obj.optString("slot_name", "mapping").trim().ifEmpty { "mapping" }.take(16)
        ed.putString("slot_name${suffix}_$pkg", name)

        // When fps_resistance / fps_resistance_y are present without explicit *_off flags, enable them if > 0
        val hasExplicitResOffX = obj.has("fps_resistance_off")
        val hasExplicitResOffY = obj.has("fps_resistance_off_y")
        if (!hasExplicitResOffX && obj.has("fps_resistance")) {
            val v = coerceJsonFloat(obj.opt("fps_resistance")) ?: 0f
            ed.putBoolean(KeyPositionManager.fpsResistanceOffKey(pkg, targetSlot), v <= 0f)
        }
        if (!hasExplicitResOffY && obj.has("fps_resistance_y")) {
            val v = coerceJsonFloat(obj.opt("fps_resistance_y")) ?: 0f
            ed.putBoolean(KeyPositionManager.fpsResistanceOffYKey(pkg, targetSlot), v <= 0f)
        }

        val keys = obj.keys()
        while (keys.hasNext()) {
            val base = keys.next()
            if (base == "slot" || base == "slot_name") continue
            val v = obj.opt(base) ?: continue
            if (v === JSONObject.NULL) continue
            val prefKey = KeyPositionManager.slotKey(pkg, base, targetSlot)
            when {
                JSON_ARRAY_KEYS.contains(base) -> ed.putString(prefKey, coerceJsonArrayString(v))
                JSON_STRING_KEYS.contains(base) -> ed.putString(prefKey, v.toString())
                JSON_FLOAT_KEYS.contains(base) -> coerceJsonFloat(v)?.let { ed.putFloat(prefKey, it) }
                JSON_BOOL_KEYS.contains(base) -> coerceJsonBoolean(v)?.let { ed.putBoolean(prefKey, it) }
                JSON_INT_KEYS.contains(base) -> coerceJsonInt(v)?.let { ed.putInt(prefKey, it) }
                v is Boolean -> ed.putBoolean(prefKey, v)
                v is Int -> ed.putInt(prefKey, v)
                v is Long -> ed.putLong(prefKey, v)
                v is Double || v is Float -> coerceJsonFloat(v)?.let { ed.putFloat(prefKey, it) }
                v is String -> ed.putString(prefKey, v)
            }
        }
        ed.apply()
    }
}

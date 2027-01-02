package com.dha.axisforge.model

import android.content.Context
import android.content.SharedPreferences
import com.dha.axisforge.engine.EvdevKeyMapper
import com.google.gson.Gson
import org.json.JSONArray
import org.json.JSONObject

data class GameEntry(
    val packageName: String,
    val label: String
)

data class ResolutionPreset(
    val width: Int,
    val height: Int,
    val density: Int
)

data class TextureSettings(
    val enabled: Boolean = false,
    val resolutionScalePercent: Int = 100,
    val lodLevel: Int = 0, // 0=Off, 1=Original, 2=Medium, 3=Low, 4=Light, 5=Extremely low
    val sharpPixels: Boolean = false,
    val hardDistanceSteps: Boolean = false
)

data class ColorSettings(
    val enabled: Boolean = false,
    val saturation: Int = 100, // 0..200%
    val hue: Int = 0,          // 0..360 deg
    val contrast: Int = 100    // 50..200%
)

object AppPreferences {
    const val PREF_GAMES = "games"
    const val PREF_KEY_POSITIONS = "key_positions"
    const val PREF_MAPPING_SLOTS = "mapping_slots"
    const val PREF_CURSOR_SETTINGS = "cursor_settings"
    const val PREF_CROSSHAIR_SETTINGS = "crosshair_settings"
    const val PREF_RESOLUTION_SETTINGS = "resolution_settings"
    const val PREF_UI_SETTINGS = "ui_settings"
    const val PREF_VDMAPER_SETTINGS = "axisforge_settings"
    const val PREF_SUPPORT_DIAGNOSTICS = "support_diagnostics"
    const val PREF_ROM_COMPAT = "rom_compat"

    const val MAX_MAPPING_SLOTS = 10

    const val PRIVILEGED_MODE_AUTO = "auto"
    const val PRIVILEGED_MODE_ROOT = "root"
    const val PRIVILEGED_MODE_SHIZUKU = "shizuku"

    val POLLING_RATE_VALUES = intArrayOf(60, 125, 250, 500, 1000, 0)
    val POLLING_RATE_LABELS = arrayOf("60 HZ", "125 HZ", "250 HZ", "500 HZ", "1000 HZ", "NO LIMIT")

    private val gson = Gson()

    fun gamesPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_GAMES, Context.MODE_PRIVATE)

    fun keyPositionsPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_KEY_POSITIONS, Context.MODE_PRIVATE)

    fun mappingSlotsPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_MAPPING_SLOTS, Context.MODE_PRIVATE)

    fun cursorPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_CURSOR_SETTINGS, Context.MODE_PRIVATE)

    fun crosshairPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_CROSSHAIR_SETTINGS, Context.MODE_PRIVATE)

    fun resolutionPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_RESOLUTION_SETTINGS, Context.MODE_PRIVATE)

    fun uiPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_UI_SETTINGS, Context.MODE_PRIVATE)

    fun isGameSpaceNoticeDismissed(context: Context): Boolean =
        uiPrefs(context).getBoolean("gamespace_notice_dismissed", false)

    fun setGameSpaceNoticeDismissed(context: Context, dismissed: Boolean) {
        uiPrefs(context).edit().putBoolean("gamespace_notice_dismissed", dismissed).apply()
    }

    fun enginePrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_VDMAPER_SETTINGS, Context.MODE_PRIVATE)

    fun diagnosticsPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_SUPPORT_DIAGNOSTICS, Context.MODE_PRIVATE)

    fun romCompatPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_ROM_COMPAT, Context.MODE_PRIVATE)

    // --- Games (delegated to GameLibraryPrefs) ---
    fun loadGames(context: Context): MutableList<GameEntry> = GameLibraryPrefs.loadGames(context)
    fun saveGames(context: Context, games: List<GameEntry>) = GameLibraryPrefs.saveGames(context, games)

    // --- Mapping Slots (delegated to MappingSlotPrefs) ---
    fun getActiveSlot(context: Context, pkg: String): Int = MappingSlotPrefs.getActiveSlot(context, pkg)
    fun setActiveSlot(context: Context, pkg: String, slot: Int) = MappingSlotPrefs.setActiveSlot(context, pkg, slot)
    fun getSlotCount(context: Context, pkg: String): Int = MappingSlotPrefs.getSlotCount(context, pkg)
    fun setSlotCount(context: Context, pkg: String, count: Int) = MappingSlotPrefs.setSlotCount(context, pkg, count)
    fun getSwitchKey(context: Context, pkg: String): String = MappingSlotPrefs.getSwitchKey(context, pkg)
    fun setSwitchKey(context: Context, pkg: String, key: String) = MappingSlotPrefs.setSwitchKey(context, pkg, key)
    fun getResetAimKey(context: Context, pkg: String): String = MappingSlotPrefs.getResetAimKey(context, pkg)
    fun setResetAimKey(context: Context, pkg: String, key: String) = MappingSlotPrefs.setResetAimKey(context, pkg, key)
    fun getSlotSwitchKey(context: Context, pkg: String, slot: Int): String = MappingSlotPrefs.getSlotSwitchKey(context, pkg, slot)
    fun setSlotSwitchKey(context: Context, pkg: String, slot: Int, key: String) = MappingSlotPrefs.setSlotSwitchKey(context, pkg, slot, key)
    fun getAllSlotSwitchKeys(context: Context, pkg: String): Map<Int, String> = MappingSlotPrefs.getAllSlotSwitchKeys(context, pkg)
    fun getSlotName(context: Context, pkg: String, slot: Int): String = MappingSlotPrefs.getSlotName(context, pkg, slot)
    fun setSlotName(context: Context, pkg: String, slot: Int, name: String) = MappingSlotPrefs.setSlotName(context, pkg, slot, name)
    fun createSlot(context: Context, pkg: String, name: String? = null): Int? = MappingSlotPrefs.createSlot(context, pkg, name)
    fun duplicateSlot(context: Context, pkg: String, sourceSlot: Int): Int? = MappingSlotPrefs.duplicateSlot(context, pkg, sourceSlot)
    fun deleteSlot(context: Context, pkg: String, slot: Int) = MappingSlotPrefs.deleteSlot(context, pkg, slot)

    // --- Export / Import JSON (delegated to MappingSlotPrefs) ---
    fun keyPositionsJsonKey(slotOrder: Int): String = MappingSlotPrefs.keyPositionsJsonKey(slotOrder)
    fun parseKeyPositionsSlots(root: JSONObject): List<Pair<Int, JSONObject>> = MappingSlotPrefs.parseKeyPositionsSlots(root)
    fun hasAnySlotData(context: Context, pkg: String): Boolean = MappingSlotPrefs.hasAnySlotData(context, pkg)
    fun exportSlotsToJson(context: Context, pkg: String, slots: List<Int>): JSONObject = MappingSlotPrefs.exportSlotsToJson(context, pkg, slots)
    fun importSettingsFromJson(context: Context, pkg: String, root: JSONObject) = MappingSlotPrefs.importSettingsFromJson(context, pkg, root)
    fun importSlotFromJson(context: Context, pkg: String, obj: JSONObject, targetSlot: Int) = MappingSlotPrefs.importSlotFromJson(context, pkg, obj, targetSlot)

    // --- Key Positions & Entries ---
    fun loadPositions(context: Context, pkg: String, slot: Int): MutableList<KeyPositionManager.KeyPosition> {
        val raw = keyPositionsPrefs(context).getString(KeyPositionManager.positionsKey(pkg, slot), null)
        return runCatching {
            if (raw.isNullOrBlank()) mutableListOf()
            else gson.fromJson<MutableList<KeyPositionManager.KeyPosition>>(raw, KeyPositionManager.KEY_POSITIONS_TYPE) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun savePositions(context: Context, pkg: String, slot: Int, list: List<KeyPositionManager.KeyPosition>) {
        keyPositionsPrefs(context).edit()
            .putString(KeyPositionManager.positionsKey(pkg, slot), gson.toJson(list))
            .apply()
    }

    fun loadAutoTaps(context: Context, pkg: String, slot: Int): MutableList<KeyPositionManager.AutoTapEntry> {
        val raw = keyPositionsPrefs(context).getString(KeyPositionManager.autoTapsKey(pkg, slot), null)
        return runCatching {
            if (raw.isNullOrBlank()) mutableListOf()
            else gson.fromJson<MutableList<KeyPositionManager.AutoTapEntry>>(raw, KeyPositionManager.AUTO_TAPS_TYPE) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveAutoTaps(context: Context, pkg: String, slot: Int, list: List<KeyPositionManager.AutoTapEntry>) {
        keyPositionsPrefs(context).edit()
            .putString(KeyPositionManager.autoTapsKey(pkg, slot), gson.toJson(list))
            .apply()
    }

    fun loadMacros(context: Context, pkg: String, slot: Int): MutableList<KeyPositionManager.MacroEntry> {
        val raw = keyPositionsPrefs(context).getString(KeyPositionManager.macrosKey(pkg, slot), null)
        return runCatching {
            if (raw.isNullOrBlank()) mutableListOf()
            else gson.fromJson<MutableList<KeyPositionManager.MacroEntry>>(raw, KeyPositionManager.MACROS_TYPE) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveMacros(context: Context, pkg: String, slot: Int, list: List<KeyPositionManager.MacroEntry>) {
        keyPositionsPrefs(context).edit()
            .putString(KeyPositionManager.macrosKey(pkg, slot), gson.toJson(list))
            .apply()
    }

    fun loadRadials(context: Context, pkg: String, slot: Int): MutableList<KeyPositionManager.RadialEntry> {
        val raw = keyPositionsPrefs(context).getString(KeyPositionManager.radialsKey(pkg, slot), null)
        return runCatching {
            if (raw.isNullOrBlank()) mutableListOf()
            else gson.fromJson<MutableList<KeyPositionManager.RadialEntry>>(raw, KeyPositionManager.RADIALS_TYPE) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveRadials(context: Context, pkg: String, slot: Int, list: List<KeyPositionManager.RadialEntry>) {
        keyPositionsPrefs(context).edit()
            .putString(KeyPositionManager.radialsKey(pkg, slot), gson.toJson(list))
            .apply()
    }

    fun loadReleaseTaps(context: Context, pkg: String, slot: Int): MutableList<KeyPositionManager.ReleaseTapEntry> {
        val raw = keyPositionsPrefs(context).getString(KeyPositionManager.releaseTapsKey(pkg, slot), null)
        return runCatching {
            if (raw.isNullOrBlank()) mutableListOf()
            else gson.fromJson<MutableList<KeyPositionManager.ReleaseTapEntry>>(raw, KeyPositionManager.RELEASE_TAPS_TYPE) ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveReleaseTaps(context: Context, pkg: String, slot: Int, list: List<KeyPositionManager.ReleaseTapEntry>) {
        keyPositionsPrefs(context).edit()
            .putString(KeyPositionManager.releaseTapsKey(pkg, slot), gson.toJson(list))
            .apply()
    }

    // --- Crosshair (ti.smali) ---
    fun loadCrosshair(context: Context, pkg: String): CrosshairConfig {
        val p = crosshairPrefs(context)
        fun k(base: String) = "${base}_$pkg"
        val posX = p.getFloat(k("position_x"), 0.5f).coerceIn(0f, 1f)
        val posY = p.getFloat(k("position_y"), 0.5f).coerceIn(0f, 1f)
        val ratioV2 = p.getBoolean(k("position_ratio_v2"), false)
        val fixedX = if (!ratioV2 && posX >= 0.999f && posY >= 0.999f) 0.5f else posX
        val fixedY = if (!ratioV2 && posX >= 0.999f && posY >= 0.999f) 0.5f else posY
        return CrosshairConfig(
            dotEnabled = p.getBoolean(k("dot_enabled"), false),
            lineEnabled = p.getBoolean(k("line_enabled"), false),
            outlineEnabled = p.getBoolean(k("outline_enabled"), false),
            color = p.getInt(k("color"), -1),
            thickness = p.getInt(k("thickness"), 3).coerceIn(1, 30),
            lineSize = p.getInt(k("line_size"), 10).coerceIn(1, 100),
            lineOffset = p.getInt(k("line_offset"), 5).coerceIn(0, 100),
            outerSize = p.getInt(k("outer_size"), 20).coerceIn(1, 200),
            customPosition = p.getBoolean(k("custom_position"), false),
            posX = fixedX,
            posY = fixedY
        )
    }

    fun saveCrosshair(context: Context, pkg: String, cfg: CrosshairConfig) {
        val p = crosshairPrefs(context)
        fun k(base: String) = "${base}_$pkg"
        p.edit()
            .remove(k("enabled"))
            .putBoolean(k("dot_enabled"), cfg.dotEnabled)
            .putBoolean(k("line_enabled"), cfg.lineEnabled)
            .putBoolean(k("outline_enabled"), cfg.outlineEnabled)
            .putInt(k("color"), cfg.color)
            .putInt(k("thickness"), cfg.thickness.coerceIn(1, 30))
            .putInt(k("line_size"), cfg.lineSize.coerceIn(1, 100))
            .putInt(k("line_offset"), cfg.lineOffset.coerceIn(0, 100))
            .putInt(k("outer_size"), cfg.outerSize.coerceIn(1, 200))
            .putBoolean(k("custom_position"), cfg.customPosition)
            .putFloat(k("position_x"), cfg.posX.coerceIn(0f, 1f))
            .putFloat(k("position_y"), cfg.posY.coerceIn(0f, 1f))
            .putBoolean(k("position_ratio_v2"), true)
            .apply()
    }

    // --- Cursor Settings (jf.smali & si.smali) ---
    fun getCursorSizePx(context: Context): Int =
        cursorPrefs(context).getInt("sizePx", 40).coerceIn(16, 128)

    fun setCursorSizePx(context: Context, sizePx: Int) {
        cursorPrefs(context).edit().putInt("sizePx", sizePx.coerceIn(16, 128)).apply()
    }

    fun getSelectedCursorSkin(context: Context): Int = GameLibraryPrefs.getSelectedCursorSkin(context)
    fun setSelectedCursorSkin(context: Context, index: Int) = GameLibraryPrefs.setSelectedCursorSkin(context, index)

    fun getCursorSensitivity(context: Context, pkg: String): Int =
        cursorPrefs(context).getInt("cursor_sens_$pkg", 10).coerceIn(1, 100)

    fun setCursorSensitivity(context: Context, pkg: String, sens: Int) {
        cursorPrefs(context).edit().putInt("cursor_sens_$pkg", sens.coerceIn(1, 100)).apply()
    }

    fun loadCursorLibrary(context: Context): MutableList<String> = GameLibraryPrefs.loadCursorLibrary(context)
    fun saveCursorLibrary(context: Context, paths: List<String>) = GameLibraryPrefs.saveCursorLibrary(context, paths)
    fun getSelectedCursorPath(context: Context): String? = GameLibraryPrefs.getSelectedCursorPath(context)
    fun setSelectedCursorPath(context: Context, path: String?) = GameLibraryPrefs.setSelectedCursorPath(context, path)

    // --- Floating Overlay Icon Settings (delegated to GameLibraryPrefs) ---
    fun getFloatIconSizeDp(context: Context): Int = GameLibraryPrefs.getFloatIconSizeDp(context)
    fun setFloatIconSizeDp(context: Context, sizeDp: Int) = GameLibraryPrefs.setFloatIconSizeDp(context, sizeDp)
    fun getFloatIconOpacity(context: Context): Int = GameLibraryPrefs.getFloatIconOpacity(context)
    fun setFloatIconOpacity(context: Context, opacity: Int) = GameLibraryPrefs.setFloatIconOpacity(context, opacity)
    fun getFloatIconPath(context: Context): String? = GameLibraryPrefs.getFloatIconPath(context)
    fun setFloatIconPath(context: Context, path: String?) = GameLibraryPrefs.setFloatIconPath(context, path)
    fun loadFloatIconLibrary(context: Context): MutableList<String> = GameLibraryPrefs.loadFloatIconLibrary(context)
    fun saveFloatIconLibrary(context: Context, paths: List<String>) = GameLibraryPrefs.saveFloatIconLibrary(context, paths)

    // --- Engine Settings (si.smali) ---
    fun getOverlayOpacity(context: Context, pkg: String): Int =
        enginePrefs(context).getInt(KeyPositionManager.settingKey("overlay_opacity", pkg), 50).coerceIn(0, 100)

    fun setOverlayOpacity(context: Context, pkg: String, value: Int) {
        enginePrefs(context).edit().putInt(KeyPositionManager.settingKey("overlay_opacity", pkg), value.coerceIn(0, 100)).apply()
    }

    fun getOverlaySize(context: Context, pkg: String): Int =
        enginePrefs(context).getInt(KeyPositionManager.settingKey("overlay_size", pkg), 25).coerceIn(10, 100)

    fun setOverlaySize(context: Context, pkg: String, value: Int) {
        enginePrefs(context).edit().putInt(KeyPositionManager.settingKey("overlay_size", pkg), value.coerceIn(10, 100)).apply()
    }

    fun getRandomMode(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("random_mode", pkg), false)

    fun setRandomMode(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("random_mode", pkg), enabled).apply()
    }

    fun getRandomJoystickLevel(context: Context, pkg: String): Int =
        enginePrefs(context).getInt(KeyPositionManager.settingKey("random_joystick_level", pkg), 0).coerceIn(0, 50)

    fun setRandomJoystickLevel(context: Context, pkg: String, level: Int) {
        enginePrefs(context).edit().putInt(KeyPositionManager.settingKey("random_joystick_level", pkg), level.coerceIn(0, 50)).apply()
    }

    fun getShiftWasdMode(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("shift_wasd_mode", pkg), false)

    fun setShiftWasdMode(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("shift_wasd_mode", pkg), enabled).apply()
    }

    fun getShowFps(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_fps", pkg), false)

    fun setShowFps(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_fps", pkg), enabled).apply()
    }

    fun getShowMappingName(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_mapping_name", pkg), false)

    fun setShowMappingName(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_mapping_name", pkg), enabled).apply()
    }

    fun getShowBatteryTemp(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_battery_temp", pkg), false)

    fun setShowBatteryTemp(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_battery_temp", pkg), enabled).apply()
    }

    fun getShowRam(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_ram", pkg), false)

    fun setShowRam(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_ram", pkg), enabled).apply()
    }

    fun getShowCpu(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_cpu", pkg), false)

    fun setShowCpu(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_cpu", pkg), enabled).apply()
    }

    fun getShowDebugHud(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("show_debug_hud", pkg), false)

    fun setShowDebugHud(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("show_debug_hud", pkg), enabled).apply()
    }

    fun getFpsOnlyCrosshair(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("fps_only_crosshair", pkg), false)

    fun setFpsOnlyCrosshair(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("fps_only_crosshair", pkg), enabled).apply()
    }

    fun getMousePollingRate(context: Context, pkg: String): Int {
        val ep = enginePrefs(context)
        val sharedKey = KeyPositionManager.settingKey("mouse_polling_rate", pkg)
        if (ep.contains(sharedKey)) return ep.getInt(sharedKey, 250)
        return keyPositionsPrefs(context).getInt(KeyPositionManager.mousePollingRateKey(pkg, 1), 250)
    }

    fun setMousePollingRate(context: Context, pkg: String, hz: Int) {
        enginePrefs(context).edit().putInt(KeyPositionManager.settingKey("mouse_polling_rate", pkg), hz).apply()
    }

    data class LaunchOptions(
        val disableAutoBrightness: Boolean = false,
        val enableDnd: Boolean = false,
        val clearMemory: Boolean = false,
        val disableHeadsUp: Boolean = false,
        val gamePerformanceMode: Boolean = false,
        val disableSystemAnimations: Boolean = false,
        val bypassChargingMode: Int = 0,
        val bypassCoolPreset: Int = 1
    ) {
        val isAnyEnabled: Boolean
            get() = disableAutoBrightness || enableDnd || clearMemory ||
                disableHeadsUp || gamePerformanceMode || disableSystemAnimations || bypassChargingMode > 0
    }

    fun getLaunchOptions(context: Context, pkg: String): LaunchOptions {
        val p = enginePrefs(context)
        val modeKey = KeyPositionManager.settingKey("launch_opt_bypass_charging_mode", pkg)
        val legacyKey = KeyPositionManager.settingKey("launch_opt_bypass_charging", pkg)
        val mode = if (p.contains(modeKey)) {
            p.getInt(modeKey, 0).coerceIn(0, 2)
        } else if (p.getBoolean(legacyKey, false)) {
            2
        } else {
            0
        }
        val preset = p.getInt(KeyPositionManager.settingKey("launch_opt_bypass_cool_preset", pkg), 1).coerceIn(0, 2)
        return LaunchOptions(
            disableAutoBrightness = p.getBoolean(KeyPositionManager.settingKey("launch_opt_auto_brightness", pkg), false),
            enableDnd = p.getBoolean(KeyPositionManager.settingKey("launch_opt_dnd", pkg), false),
            clearMemory = p.getBoolean(KeyPositionManager.settingKey("launch_opt_clear_memory", pkg), false),
            disableHeadsUp = p.getBoolean(KeyPositionManager.settingKey("launch_opt_heads_up", pkg), false),
            gamePerformanceMode = p.getBoolean(KeyPositionManager.settingKey("launch_opt_game_perf", pkg), false),
            disableSystemAnimations = p.getBoolean(KeyPositionManager.settingKey("launch_opt_animations", pkg), false),
            bypassChargingMode = mode,
            bypassCoolPreset = preset
        )
    }

    fun setLaunchOptions(context: Context, pkg: String, options: LaunchOptions) {
        enginePrefs(context).edit()
            .putBoolean(KeyPositionManager.settingKey("launch_opt_auto_brightness", pkg), options.disableAutoBrightness)
            .putBoolean(KeyPositionManager.settingKey("launch_opt_dnd", pkg), options.enableDnd)
            .putBoolean(KeyPositionManager.settingKey("launch_opt_clear_memory", pkg), options.clearMemory)
            .putBoolean(KeyPositionManager.settingKey("launch_opt_heads_up", pkg), options.disableHeadsUp)
            .putBoolean(KeyPositionManager.settingKey("launch_opt_game_perf", pkg), options.gamePerformanceMode)
            .putBoolean(KeyPositionManager.settingKey("launch_opt_animations", pkg), options.disableSystemAnimations)
            .putInt(KeyPositionManager.settingKey("launch_opt_bypass_charging_mode", pkg), options.bypassChargingMode.coerceIn(0, 2))
            .putInt(KeyPositionManager.settingKey("launch_opt_bypass_cool_preset", pkg), options.bypassCoolPreset.coerceIn(0, 2))
            .apply()
    }

    private fun readFloatSafe(prefs: SharedPreferences, key: String, defaultValue: Float): Float {
        return when (val raw = prefs.all[key]) {
            is Float -> raw
            is Number -> {
                val fixed = raw.toFloat()
                prefs.edit().putFloat(key, fixed).apply()
                fixed
            }
            else -> defaultValue
        }
    }

    fun getBubblePosXRatio(context: Context, pkg: String): Float =
        readFloatSafe(enginePrefs(context), KeyPositionManager.settingKey("bubble_x_ratio", pkg), -1f)

    fun setBubblePosXRatio(context: Context, pkg: String, ratio: Float) {
        enginePrefs(context).edit().putFloat(KeyPositionManager.settingKey("bubble_x_ratio", pkg), ratio.coerceIn(0f, 1f)).apply()
    }

    fun getBubblePosYRatio(context: Context, pkg: String): Float =
        readFloatSafe(enginePrefs(context), KeyPositionManager.settingKey("bubble_y_ratio", pkg), -1f)

    fun setBubblePosYRatio(context: Context, pkg: String, ratio: Float) {
        enginePrefs(context).edit().putFloat(KeyPositionManager.settingKey("bubble_y_ratio", pkg), ratio.coerceIn(0f, 1f)).apply()
    }

    fun isFloatingBubbleHidden(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("bubble_hidden", pkg), false)

    fun setFloatingBubbleHidden(context: Context, pkg: String, hidden: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("bubble_hidden", pkg), hidden).apply()
    }

    fun isHintsVisible(context: Context, pkg: String): Boolean {
        val prefs = enginePrefs(context)
        val key = KeyPositionManager.settingKey("hints_visible", pkg)
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else getOverlayOpacity(context, pkg) > 0
    }

    fun setHintsVisible(context: Context, pkg: String, visible: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("hints_visible", pkg), visible).apply()
    }

    fun getPointerLocation(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("pointer_location", pkg), false)

    fun setPointerLocation(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("pointer_location", pkg), enabled).apply()
    }

    fun getCursorAreaLimit(context: Context, pkg: String): Boolean =
        enginePrefs(context).getBoolean(KeyPositionManager.settingKey("cursor_area_limit", pkg), false)

    fun setCursorAreaLimit(context: Context, pkg: String, enabled: Boolean) {
        enginePrefs(context).edit().putBoolean(KeyPositionManager.settingKey("cursor_area_limit", pkg), enabled).apply()
    }

    // --- Graphics / Resolution Settings (delegated to GraphicsPrefs) ---
    fun getResolutionPreset(context: Context, pkg: String): ResolutionPreset? =
        GraphicsPrefs.getResolutionPreset(context, pkg)

    fun setResolutionPreset(context: Context, pkg: String, preset: ResolutionPreset?) =
        GraphicsPrefs.setResolutionPreset(context, pkg, preset)

    fun loadCustomResolutions(context: Context): MutableList<ResolutionPreset> =
        GraphicsPrefs.loadCustomResolutions(context)

    fun saveCustomResolutions(context: Context, list: List<ResolutionPreset>) =
        GraphicsPrefs.saveCustomResolutions(context, list)

    fun getTextureSettings(context: Context, pkg: String): TextureSettings =
        GraphicsPrefs.getTextureSettings(context, pkg)

    fun setTextureSettings(context: Context, pkg: String, s: TextureSettings) =
        GraphicsPrefs.setTextureSettings(context, pkg, s)

    fun getColorSettings(context: Context, pkg: String): ColorSettings =
        GraphicsPrefs.getColorSettings(context, pkg)

    fun setColorSettings(context: Context, pkg: String, s: ColorSettings) =
        GraphicsPrefs.setColorSettings(context, pkg, s)

    // --- UI Settings ---
    fun getThemeMode(context: Context): String = uiPrefs(context).getString("theme_mode", "system") ?: "system"
    fun setThemeMode(context: Context, mode: String) {
        uiPrefs(context).edit().putString("theme_mode", mode).putBoolean("dark_theme", mode == "dark").apply()
    }

    fun getOrientationMode(context: Context): String = uiPrefs(context).getString("orientation_mode", "system") ?: "system"
    fun setOrientationMode(context: Context, mode: String) {
        uiPrefs(context).edit().putString("orientation_mode", mode).apply()
    }

    fun getLanguageMode(context: Context): String = uiPrefs(context).getString("language_mode", "system") ?: "system"
    fun setLanguageMode(context: Context, mode: String) {
        uiPrefs(context).edit().putString("language_mode", mode).apply()
    }

    // --- Support Diagnostics ---
    fun isDiagnosticsEnabled(context: Context): Boolean = diagnosticsPrefs(context).getBoolean("enabled", false)
    fun setDiagnosticsEnabled(context: Context, enabled: Boolean) {
        diagnosticsPrefs(context).edit().putBoolean("enabled", enabled).apply()
    }

    // --- Coordinate conversion (supports legacy px, 0..1 ratio, and original 0..100%) ---
    fun coordToRatioX(v: Float): Float = when {
        v < 0f -> -1f
        v <= 1.0001f -> v.coerceIn(0f, 1f)
        v <= 100.0001f -> (v / 100f).coerceIn(0f, 1f)
        else -> (v / 1080f).coerceIn(0f, 1f)
    }

    fun coordToRatioY(v: Float): Float = when {
        v < 0f -> -1f
        v <= 1.0001f -> v.coerceIn(0f, 1f)
        v <= 100.0001f -> (v / 100f).coerceIn(0f, 1f)
        else -> (v / 2400f).coerceIn(0f, 1f)
    }

    fun ratioToPercent(r: Float): Float = (r.coerceIn(0.015f, 0.985f) * 100f)

    // --- Build KeyMapProfile from SharedPreferences (delegated to ProfileBuilder) ---
    fun buildProfile(
        context: Context,
        pkg: String,
        slot: Int,
        screenWidth: Int,
        screenHeight: Int
    ): KeyMapProfile = ProfileBuilder.build(context, pkg, slot, screenWidth, screenHeight)

    // --- Privileged backend mode (auto / root / shizuku) ---
    fun getPrivilegedMode(context: Context): String {
        val raw = enginePrefs(context).getString("privileged_mode", PRIVILEGED_MODE_AUTO)
        return when (raw) {
            PRIVILEGED_MODE_ROOT, PRIVILEGED_MODE_SHIZUKU, PRIVILEGED_MODE_AUTO -> raw
            else -> PRIVILEGED_MODE_AUTO
        }
    }

    fun setPrivilegedMode(context: Context, mode: String) {
        val normalized = when (mode) {
            PRIVILEGED_MODE_ROOT, PRIVILEGED_MODE_SHIZUKU -> mode
            else -> PRIVILEGED_MODE_AUTO
        }
        enginePrefs(context).edit().putString("privileged_mode", normalized).apply()
    }
}

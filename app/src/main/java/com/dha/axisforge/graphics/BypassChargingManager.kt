package com.dha.axisforge.graphics

import android.content.Context
import android.os.BatteryManager
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.service.ShizukuServiceManager
import kotlin.math.roundToInt

/**
 * Root-only charging controller with two modes:
 * - MODE_COOL_CHARGE (1): lowers charging current via thermal/FCC limit to cut heat without draining battery.
 * - MODE_BYPASS_CUTOFF (2): enables hardware bypass / charging cut-off via power_supply sysfs switches.
 * Persists the original node value before writing so charging is always restored on exit, low battery, or manual tap.
 */
object BypassChargingManager {
    const val MODE_OFF = 0
    const val MODE_COOL_CHARGE = 1
    const val MODE_BYPASS_CUTOFF = 2
    const val PRESET_LIGHT = 0
    const val PRESET_BALANCED = 1
    const val PRESET_MAX_COOL = 2
    const val LOW_BATTERY_THRESHOLD = 20

    private const val KEY_ACTIVE = "bypass_chg_active"
    private const val KEY_MODE = "bypass_chg_mode"
    private const val KEY_NODE_PATH = "bypass_chg_node"
    private const val KEY_RESTORE_VAL = "bypass_chg_restore_val"
    private const val KEY_ENABLE_VAL = "bypass_chg_enable_val"

    private const val PATH_CHARGE_CONTROL_LIMIT = "/sys/class/power_supply/battery/charge_control_limit"
    private const val PATH_CHARGE_CONTROL_LIMIT_MAX = "/sys/class/power_supply/battery/charge_control_limit_max"
    private const val PATH_CONSTANT_CHARGE_CURRENT = "/sys/class/power_supply/battery/constant_charge_current"

    data class SwitchSpec(
        val path: String,
        val enableVal: String,
        val restoreVal: String
    )

    data class BypassState(
        val active: Boolean,
        val mode: Int = MODE_OFF,
        val nodePath: String? = null,
        val restoreValue: String? = null
    )

    // Ordered from dedicated bypass/idle switches to generic charging-disable switches
    val SWITCH_SPECS: List<SwitchSpec> = listOf(
        SwitchSpec("/sys/class/power_supply/battery/batt_slate_mode", "1", "0"),
        SwitchSpec("/sys/class/power_supply/battery/store_mode", "1", "0"),
        SwitchSpec("/sys/class/power_supply/battery/op_disable_charge", "1", "0"),
        SwitchSpec("/sys/class/power_supply/battery/mmi_charging_enable", "0", "1"),
        SwitchSpec("/sys/class/power_supply/battery/charging_enabled", "0", "1"),
        SwitchSpec("/sys/class/power_supply/main/charging_enabled", "0", "1"),
        SwitchSpec("/sys/class/power_supply/charger/charging_enabled", "0", "1"),
        SwitchSpec("/sys/class/power_supply/battery/charge_disable", "1", "0"),
        SwitchSpec("/sys/class/power_supply/battery/en_power_path", "0", "1"),
        SwitchSpec("/sys/class/power_supply/battery/input_suspend", "1", "0"),
        SwitchSpec("/sys/class/power_supply/usb/input_suspend", "1", "0")
    )

    fun isRootAvailable(): Boolean =
        ShizukuServiceManager.activeBackend == ShizukuServiceManager.Backend.ROOT ||
            ShizukuServiceManager.isRootGranted()

    fun hasSavedActiveState(context: Context): Boolean =
        AppPreferences.enginePrefs(context).getBoolean(KEY_ACTIVE, false)

    fun readBatteryLevel(context: Context): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return -1
        val cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (cap in 0..100) cap else -1
    }

    fun isCharging(context: Context): Boolean {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return false
        return bm.isCharging
    }

    fun shouldAutoRestoreForLowBattery(batteryLevel: Int): Boolean =
        batteryLevel in 1..LOW_BATTERY_THRESHOLD

    fun lowBatteryWarningBucket(batteryLevel: Int): Int = when {
        batteryLevel <= 0 -> Int.MAX_VALUE
        batteryLevel <= 10 -> 10
        batteryLevel <= 15 -> 15
        batteryLevel <= 20 -> 20
        else -> Int.MAX_VALUE
    }

    fun enable(
        context: Context,
        mode: Int = MODE_BYPASS_CUTOFF,
        coolPreset: Int = PRESET_BALANCED
    ): Boolean {
        if (mode == MODE_OFF || !isRootAvailable()) return false
        if (shouldAutoRestoreForLowBattery(readBatteryLevel(context))) return false

        val spec = when (mode) {
            MODE_COOL_CHARGE -> findCoolChargeSwitch(coolPreset)
            MODE_BYPASS_CUTOFF -> findSupportedSwitch()
            else -> null
        } ?: return false

        val prefs = AppPreferences.enginePrefs(context)
        val existingNode = prefs.getString(KEY_NODE_PATH, null)
        val origVal = if (existingNode == spec.path && prefs.contains(KEY_RESTORE_VAL)) {
            prefs.getString(KEY_RESTORE_VAL, spec.restoreVal) ?: spec.restoreVal
        } else {
            val current = readNodeValue(spec.path)
            if (current != null && current != spec.enableVal) current else spec.restoreVal
        }

        // Persist backup before writing so crash/kill can still restore safely
        prefs.edit()
            .putBoolean(KEY_ACTIVE, true)
            .putInt(KEY_MODE, mode)
            .putString(KEY_NODE_PATH, spec.path)
            .putString(KEY_RESTORE_VAL, origVal)
            .putString(KEY_ENABLE_VAL, spec.enableVal)
            .commit()

        val ok = writeNodeValue(spec.path, spec.enableVal)
        if (!ok) {
            clearSavedState(context)
        }
        return ok
    }

    fun restore(context: Context): Boolean {
        if (!isRootAvailable()) return false
        val prefs = AppPreferences.enginePrefs(context)
        val savedPath = prefs.getString(KEY_NODE_PATH, null)
        val savedRestore = prefs.getString(KEY_RESTORE_VAL, null)

        val targetPath: String
        val targetVal: String
        if (!savedPath.isNullOrBlank() && !savedRestore.isNullOrBlank()) {
            targetPath = savedPath
            targetVal = savedRestore
        } else {
            val detected = querySystemActiveSwitch()
            if (detected == null) {
                clearSavedState(context)
                return true
            }
            targetPath = detected.path
            targetVal = detected.restoreVal
        }

        val ok = writeNodeValue(targetPath, targetVal)
        if (ok) {
            clearSavedState(context)
        }
        return ok
    }

    fun queryState(context: Context): BypassState {
        if (!isRootAvailable()) return BypassState(active = false)
        val prefs = AppPreferences.enginePrefs(context)
        val savedActive = prefs.getBoolean(KEY_ACTIVE, false)
        val savedMode = prefs.getInt(KEY_MODE, MODE_BYPASS_CUTOFF)
        val savedPath = prefs.getString(KEY_NODE_PATH, null)
        val savedRestore = prefs.getString(KEY_RESTORE_VAL, null)
        val savedEnable = prefs.getString(KEY_ENABLE_VAL, null)

        if (savedActive && !savedPath.isNullOrBlank()) {
            val cur = readNodeValue(savedPath)
            if (cur == null || savedEnable == null || cur == savedEnable) {
                return BypassState(
                    active = true,
                    mode = savedMode,
                    nodePath = savedPath,
                    restoreValue = savedRestore
                )
            }
            clearSavedState(context)
            return BypassState(active = false)
        }

        val detected = querySystemActiveSwitch()
        return if (detected != null) {
            BypassState(
                active = true,
                mode = MODE_BYPASS_CUTOFF,
                nodePath = detected.path,
                restoreValue = detected.restoreVal
            )
        } else {
            BypassState(active = false)
        }
    }

    internal fun parseProbeOutput(output: String): SwitchSpec? {
        val existingPaths = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return SWITCH_SPECS.firstOrNull { it.path in existingPaths }
    }

    internal fun parseActiveSwitchOutput(output: String): SwitchSpec? {
        val values = mutableMapOf<String, String>()
        output.lineSequence().forEach { line ->
            val eq = line.indexOf('=')
            if (eq > 0) {
                values[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
            }
        }
        return SWITCH_SPECS.firstOrNull { spec -> values[spec.path] == spec.enableVal }
    }

    internal fun computeCoolChargeLimitLevel(maxLevel: Int, preset: Int = PRESET_BALANCED): Int {
        if (maxLevel <= 1) return 1
        val cap = if (maxLevel >= 3) maxLevel - 1 else maxLevel
        return when (preset) {
            PRESET_LIGHT -> (maxLevel * 0.70f).roundToInt().coerceIn(1, cap)
            PRESET_MAX_COOL -> cap
            else -> (maxLevel * 0.85f).roundToInt().coerceIn(1, cap)
        }
    }

    internal fun coolChargeCurrentUa(preset: Int): String = when (preset) {
        PRESET_LIGHT -> "1500000"
        PRESET_MAX_COOL -> "500000"
        else -> "1000000"
    }

    private fun findCoolChargeSwitch(preset: Int): SwitchSpec? {
        val probe = ShizukuServiceManager.executeShell(
            "[ -w $PATH_CHARGE_CONTROL_LIMIT ] && echo LIMIT=\$(cat $PATH_CHARGE_CONTROL_LIMIT_MAX 2>/dev/null); " +
                "[ -w $PATH_CONSTANT_CHARGE_CURRENT ] && echo FCC=\$(cat $PATH_CONSTANT_CHARGE_CURRENT 2>/dev/null)"
        )
        var maxLimit: Int? = null
        var currentFcc: String? = null
        probe.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("LIMIT=")) {
                maxLimit = trimmed.removePrefix("LIMIT=").trim().toIntOrNull()
            } else if (trimmed.startsWith("FCC=")) {
                currentFcc = trimmed.removePrefix("FCC=").trim().takeIf { it.isNotEmpty() }
            }
        }
        val limitMax = maxLimit
        if (limitMax != null && limitMax > 0) {
            return SwitchSpec(
                path = PATH_CHARGE_CONTROL_LIMIT,
                enableVal = computeCoolChargeLimitLevel(limitMax, preset).toString(),
                restoreVal = "0"
            )
        }
        if (currentFcc != null) {
            return SwitchSpec(
                path = PATH_CONSTANT_CHARGE_CURRENT,
                enableVal = coolChargeCurrentUa(preset),
                restoreVal = currentFcc!!
            )
        }
        return null
    }

    private fun findSupportedSwitch(): SwitchSpec? {
        val script = SWITCH_SPECS.joinToString("; ") { spec ->
            "[ -w ${spec.path} ] && echo ${spec.path}"
        }
        val out = ShizukuServiceManager.executeShell(script)
        return parseProbeOutput(out)
    }

    private fun querySystemActiveSwitch(): SwitchSpec? {
        val script = SWITCH_SPECS.joinToString("; ") { spec ->
            "[ -r ${spec.path} ] && echo \"${spec.path}=\$(cat ${spec.path} 2>/dev/null)\""
        }
        val out = ShizukuServiceManager.executeShell(script)
        return parseActiveSwitchOutput(out)
    }

    private fun readNodeValue(path: String): String? {
        val out = ShizukuServiceManager.executeShell("cat $path 2>/dev/null").trim()
        return out.takeIf { it.isNotEmpty() && !it.startsWith("ERROR:") }
    }

    private fun writeNodeValue(path: String, value: String): Boolean {
        val out = ShizukuServiceManager.executeShell("echo $value > $path && echo VDM_BYPASS_OK")
        return out.contains("VDM_BYPASS_OK")
    }

    private fun clearSavedState(context: Context) {
        AppPreferences.enginePrefs(context).edit()
            .remove(KEY_ACTIVE)
            .remove(KEY_MODE)
            .remove(KEY_NODE_PATH)
            .remove(KEY_RESTORE_VAL)
            .remove(KEY_ENABLE_VAL)
            .commit()
    }
}

package com.dha.axisforge.graphics

import android.content.Context
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.TextureSettings
import com.dha.axisforge.service.ShizukuServiceManager
import java.util.Locale

internal fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"

object AngleTextureManager {
    private const val SENTINEL_NONE = "\u0000"

    private fun putOrDeleteGlobal(key: String, value: String): String {
        return if (value.isEmpty()) {
            "settings delete global $key >/dev/null 2>&1"
        } else {
            "settings put global $key ${shellQuote(value)} >/dev/null 2>&1"
        }
    }

    private fun isValidPackageName(pkg: String): Boolean =
        pkg.isNotBlank() && pkg.all { it.isLetterOrDigit() || it == '.' || it == '_' }

    private fun readDriverLists(): Pair<MutableList<String>, MutableList<String>> {
        val rawPkgs = ShizukuServiceManager.executeShell("settings get global angle_gl_driver_selection_pkgs")
            .trim().let { if (it == "null") "" else it }
        val rawVals = ShizukuServiceManager.executeShell("settings get global angle_gl_driver_selection_values")
            .trim().let { if (it == "null") "" else it }
        val pkgs = rawPkgs.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val vals = rawVals.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        return pkgs to vals
    }

    private fun updateDriverEntry(
        pkgs: MutableList<String>,
        vals: MutableList<String>,
        pkg: String,
        value: String?
    ) {
        val existingIdx = pkgs.indexOf(pkg)
        if (value == null) {
            if (existingIdx >= 0) {
                pkgs.removeAt(existingIdx)
                if (existingIdx < vals.size) vals.removeAt(existingIdx)
            }
        } else if (existingIdx >= 0) {
            while (vals.size <= existingIdx) vals.add("default")
            vals[existingIdx] = value
        } else {
            while (vals.size < pkgs.size) vals.add("default")
            pkgs.add(pkg)
            vals.add(value)
        }
    }

    enum class ApplyResult { OK, ANGLE_FAILED, DOWNSCALE_FAILED }

    fun apply(context: Context, pkg: String, settings: TextureSettings): Boolean =
        applyDetailed(context, pkg, settings) == ApplyResult.OK

    fun applyDetailed(context: Context, pkg: String, settings: TextureSettings): ApplyResult {
        if (!settings.enabled) {
            return if (restore(context, pkg)) ApplyResult.OK else ApplyResult.ANGLE_FAILED
        }
        if (!isValidPackageName(pkg)) return ApplyResult.ANGLE_FAILED
        val prefs = AppPreferences.resolutionPrefs(context)

        // 1. Apply ANGLE texture/filter overrides using exact 1:1 feature names and ':' separator (kn.smali)
        val lodLevel = settings.lodLevel.coerceIn(0, 4)
        val features = buildList {
            if (settings.sharpPixels) add("forceNearestFiltering")
            if (settings.hardDistanceSteps) add("forceNearestMipFiltering")
            if (lodLevel > 0) add("forceTextureLodOffset$lodLevel")
        }.joinToString(":")

        var angleOk = true
        if (features.isNotEmpty()) {
            val (pkgs, vals) = readDriverLists()
            val prevIdx = pkgs.indexOf(pkg)
            val prevDriver = if (prevIdx >= 0 && prevIdx < vals.size) vals[prevIdx] else null
            val priorFeatures = ShizukuServiceManager.executeShell("getprop debug.angle.feature_overrides_enabled").trim()
            if (!prefs.getBoolean("texture_override_active", false)) {
                prefs.edit()
                    .putBoolean("texture_override_active", true)
                    .putString("texture_override_package", pkg)
                    .putString("texture_override_prior_driver", prevDriver ?: SENTINEL_NONE)
                    .putString("texture_override_prior_features", priorFeatures)
                    .putString("texture_override_applied_features", features)
                    .commit()
            } else {
                prefs.edit()
                    .putString("texture_override_package", pkg)
                    .putString("texture_override_applied_features", features)
                    .commit()
            }

            updateDriverEntry(pkgs, vals, pkg, "angle")
            val angleCmd = buildString {
                append(putOrDeleteGlobal("angle_gl_driver_selection_pkgs", pkgs.joinToString(",")))
                append(" && ")
                append(putOrDeleteGlobal("angle_gl_driver_selection_values", vals.joinToString(",")))
                append(" && setprop debug.angle.feature_overrides_enabled ${shellQuote(features)}")
                append(" && (am refresh-settings-cache >/dev/null 2>&1 || true) && echo VDM_TEXTURE_LOD_OK")
            }
            val out = ShizukuServiceManager.executeShell(angleCmd)
            angleOk = out.lineSequence().any { it.trim() == "VDM_TEXTURE_LOD_OK" }
            if (!angleOk) {
                restoreAngleOnly(context)
            }
        } else {
            restoreAngleOnly(context)
        }

        // 2. Apply game resolution downscale with exact 1:1 fallback chain (kn.smali)
        val scalePercent = settings.resolutionScalePercent.coerceIn(30, 100)
        val scaleKey = "game_downscale_applied_$pkg"
        var downscaleOk = true
        if (scalePercent >= 100) {
            if (prefs.getBoolean(scaleKey, false)) {
                val cmd = "(cmd game reset ${shellQuote(pkg)} >/dev/null 2>&1 || cmd game downscale disable ${shellQuote(pkg)} >/dev/null 2>&1) && echo VDM_GAME_DOWNSCALE_OK"
                val out = ShizukuServiceManager.executeShell(cmd)
                downscaleOk = out.lineSequence().any { it.trim() == "VDM_GAME_DOWNSCALE_OK" }
                if (downscaleOk) prefs.edit().remove(scaleKey).commit()
            }
        } else {
            val snapped = ((scalePercent + 2) / 5 * 5).coerceIn(30, 90)
            val scaleStr = String.format(Locale.US, "%.2f", snapped / 100f)
                .trimEnd('0')
                .trimEnd('.')
            val escapedPkg = shellQuote(pkg)
            val cmd = "(cmd game set --downscale $scaleStr $escapedPkg >/dev/null 2>&1" +
                " || cmd game set --mode 2 --downscale $scaleStr $escapedPkg >/dev/null 2>&1" +
                " || cmd game downscale $scaleStr $escapedPkg >/dev/null 2>&1)" +
                " && echo VDM_GAME_DOWNSCALE_OK"
            val out = ShizukuServiceManager.executeShell(cmd)
            downscaleOk = out.lineSequence().any { it.trim() == "VDM_GAME_DOWNSCALE_OK" }
            if (downscaleOk) prefs.edit().putBoolean(scaleKey, true).commit()
        }

        return when {
            angleOk && downscaleOk -> ApplyResult.OK
            !downscaleOk -> ApplyResult.DOWNSCALE_FAILED
            else -> ApplyResult.ANGLE_FAILED
        }
    }

    fun restore(context: Context, targetPkg: String? = null): Boolean {
        val prefs = AppPreferences.resolutionPrefs(context)
        val angleOk = restoreAngleOnly(context)
        val pkg = targetPkg?.takeIf { isValidPackageName(it) }
            ?: prefs.getString("texture_override_package", "").orEmpty().takeIf { isValidPackageName(it) }
        var downscaleOk = true
        if (pkg != null) {
            val scaleKey = "game_downscale_applied_$pkg"
            if (prefs.getBoolean(scaleKey, false)) {
                val cmd = "(cmd game reset ${shellQuote(pkg)} >/dev/null 2>&1 || cmd game downscale disable ${shellQuote(pkg)} >/dev/null 2>&1) && echo VDM_GAME_DOWNSCALE_OK"
                val out = ShizukuServiceManager.executeShell(cmd)
                downscaleOk = out.lineSequence().any { it.trim() == "VDM_GAME_DOWNSCALE_OK" }
                if (downscaleOk) prefs.edit().remove(scaleKey).commit()
            }
        }
        return angleOk && downscaleOk
    }

    private fun restoreAngleOnly(context: Context): Boolean {
        val prefs = AppPreferences.resolutionPrefs(context)
        if (!prefs.getBoolean("texture_override_active", false)) return true

        val pkg = prefs.getString("texture_override_package", "").orEmpty()
        val priorDriverRaw = prefs.getString("texture_override_prior_driver", SENTINEL_NONE) ?: SENTINEL_NONE
        val priorDriver = if (priorDriverRaw == SENTINEL_NONE) null else priorDriverRaw
        val priorFeatures = prefs.getString("texture_override_prior_features", "").orEmpty()
        val appliedFeatures = prefs.getString("texture_override_applied_features", "").orEmpty()
        val currentFeatures = ShizukuServiceManager.executeShell("getprop debug.angle.feature_overrides_enabled").trim()

        val (pkgs, vals) = readDriverLists()
        if (pkg.isNotEmpty()) {
            updateDriverEntry(pkgs, vals, pkg, priorDriver)
        }

        val cmd = buildString {
            append(putOrDeleteGlobal("angle_gl_driver_selection_pkgs", pkgs.joinToString(",")))
            append(" && ")
            append(putOrDeleteGlobal("angle_gl_driver_selection_values", vals.joinToString(",")))
            if (currentFeatures == appliedFeatures) {
                append(" && setprop debug.angle.feature_overrides_enabled ${shellQuote(priorFeatures)}")
            }
            append(" && (am refresh-settings-cache >/dev/null 2>&1 || true) && echo VDM_TEXTURE_LOD_OK")
        }

        val out = ShizukuServiceManager.executeShell(cmd)
        val ok = out.lineSequence().any { it.trim() == "VDM_TEXTURE_LOD_OK" }
        if (ok) {
            prefs.edit()
                .remove("texture_override_active")
                .remove("texture_override_package")
                .remove("texture_override_prior_driver")
                .remove("texture_override_prior_features")
                .remove("texture_override_applied_features")
                .commit()
        }
        return ok
    }
}

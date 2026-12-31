package com.dha.axisforge.graphics

import android.content.Context
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.ColorSettings
import com.dha.axisforge.service.ShizukuServiceManager
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * SurfaceFlinger 1015 Color Matrix calculator matching s5.smali 1:1.
 */
object DisplayColorManager {
    fun apply(context: Context, settings: ColorSettings): Boolean {
        if (!settings.enabled || (settings.saturation == 100 && settings.hue == 0 && settings.contrast == 100)) {
            return reset(context, force = true)
        }

        val s = settings.saturation / 100f
        val inv = 1f - s
        val rW = 0.213f
        val gW = 0.715f
        val bW = 0.072f
        val sat = floatArrayOf(
            inv * rW + s, inv * gW, inv * bW, 0f,
            inv * rW, inv * gW + s, inv * bW, 0f,
            inv * rW, inv * gW, inv * bW + s, 0f,
            0f, 0f, 0f, 1f
        )

        val rad = Math.toRadians(settings.hue.toDouble())
        val c = cos(rad).toFloat()
        val sn = sin(rad).toFloat()
        val hue = floatArrayOf(
            0.213f + 0.787f * c - 0.213f * sn, 0.715f - 0.715f * c - 0.715f * sn, 0.072f - 0.072f * c + 0.928f * sn, 0f,
            0.213f - 0.213f * c + 0.143f * sn, 0.715f + 0.285f * c + 0.14f * sn, 0.072f - 0.072f * c - 0.283f * sn, 0f,
            0.213f - 0.213f * c - 0.787f * sn, 0.715f - 0.715f * c + 0.715f * sn, 0.072f + 0.928f * c + 0.072f * sn, 0f,
            0f, 0f, 0f, 1f
        )

        val k = settings.contrast / 100f
        val t = (1f - k) / 2f
        val contrast = floatArrayOf(
            k, 0f, 0f, t,
            0f, k, 0f, t,
            0f, 0f, k, t,
            0f, 0f, 0f, 1f
        )

        val combined = mul4x4(contrast, mul4x4(hue, sat))
        // Transpose to column-major for SurfaceFlinger 1015
        val transposed = FloatArray(16)
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                transposed[row * 4 + col] = combined[col * 4 + row]
            }
        }
        val args = transposed.joinToString(" ") { String.format(Locale.US, "f %.6f", it) }
        val out = ShizukuServiceManager.executeShell("service call SurfaceFlinger 1015 i32 1 $args && echo VDM_DISPLAY_COLOR_OK")
        val ok = out.contains("VDM_DISPLAY_COLOR_OK")
        if (ok) {
            AppPreferences.resolutionPrefs(context).edit().putBoolean("display_color_active", true).apply()
        }
        return ok
    }

    fun reset(context: Context, force: Boolean = false): Boolean {
        val prefs = AppPreferences.resolutionPrefs(context)
        if (!force && !prefs.getBoolean("display_color_active", false)) return true
        val out = ShizukuServiceManager.executeShell("service call SurfaceFlinger 1015 i32 0 && echo VDM_DISPLAY_COLOR_RESET")
        val ok = out.contains("VDM_DISPLAY_COLOR_RESET")
        if (ok) {
            prefs.edit().remove("display_color_active").commit()
        }
        return ok
    }

    private fun mul4x4(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0 until 4) {
            for (c in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += a[r * 4 + k] * b[k * 4 + c]
                }
                out[r * 4 + c] = sum
            }
        }
        return out
    }
}

package com.dha.axisforge.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Domain preference facade for resolution presets, custom resolutions,
 * texture downscaling/ANGLE settings, and display color settings.
 */
object GraphicsPrefs {

    fun getResolutionPreset(context: Context, pkg: String): ResolutionPreset? {
        val raw = AppPreferences.resolutionPrefs(context).getString("res_$pkg", null) ?: return null
        val parts = raw.split("x", "@")
        if (parts.size != 3) return null
        val w = parts[0].toIntOrNull() ?: return null
        val h = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return ResolutionPreset(w, h, d)
    }

    fun setResolutionPreset(context: Context, pkg: String, preset: ResolutionPreset?) {
        val ed = AppPreferences.resolutionPrefs(context).edit()
        if (preset == null) ed.remove("res_$pkg")
        else ed.putString("res_$pkg", "${preset.width}x${preset.height}@${preset.density}")
        ed.apply()
    }

    fun loadCustomResolutions(context: Context): MutableList<ResolutionPreset> {
        val raw = AppPreferences.resolutionPrefs(context).getString("custom_list", "[]") ?: "[]"
        val out = mutableListOf<ResolutionPreset>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    out.add(ResolutionPreset(it.getInt("w"), it.getInt("h"), it.getInt("d")))
                }
            }
        }
        return out
    }

    fun saveCustomResolutions(context: Context, list: List<ResolutionPreset>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("w", it.width)
                put("h", it.height)
                put("d", it.density)
            })
        }
        AppPreferences.resolutionPrefs(context).edit().putString("custom_list", arr.toString()).apply()
    }

    fun getTextureSettings(context: Context, pkg: String): TextureSettings {
        val p = AppPreferences.resolutionPrefs(context)
        return TextureSettings(
            enabled = p.getBoolean("tex_enabled_$pkg", false),
            resolutionScalePercent = p.getInt("tex_scale_$pkg", 100).coerceIn(10, 100),
            lodLevel = p.getInt("tex_lod_$pkg", 0).coerceIn(0, 4),
            sharpPixels = p.getBoolean("tex_sharp_$pkg", false),
            hardDistanceSteps = p.getBoolean("tex_hard_$pkg", false)
        )
    }

    fun setTextureSettings(context: Context, pkg: String, s: TextureSettings) {
        AppPreferences.resolutionPrefs(context).edit()
            .putBoolean("tex_enabled_$pkg", s.enabled)
            .putInt("tex_scale_$pkg", s.resolutionScalePercent.coerceIn(10, 100))
            .putInt("tex_lod_$pkg", s.lodLevel.coerceIn(0, 4))
            .putBoolean("tex_sharp_$pkg", s.sharpPixels)
            .putBoolean("tex_hard_$pkg", s.hardDistanceSteps)
            .apply()
    }

    fun getColorSettings(context: Context, pkg: String): ColorSettings {
        val p = AppPreferences.resolutionPrefs(context)
        return ColorSettings(
            enabled = p.getBoolean("color_enabled_$pkg", false),
            saturation = p.getInt("color_sat_$pkg", 100).coerceIn(0, 200),
            hue = p.getInt("color_hue_$pkg", 0).coerceIn(0, 360),
            contrast = p.getInt("color_contrast_$pkg", 100).coerceIn(50, 150)
        )
    }

    fun setColorSettings(context: Context, pkg: String, s: ColorSettings) {
        AppPreferences.resolutionPrefs(context).edit()
            .putBoolean("color_enabled_$pkg", s.enabled)
            .putInt("color_sat_$pkg", s.saturation.coerceIn(0, 200))
            .putInt("color_hue_$pkg", s.hue.coerceIn(0, 360))
            .putInt("color_contrast_$pkg", s.contrast.coerceIn(50, 150))
            .apply()
    }
}

package com.dha.axisforge.graphics

import com.dha.axisforge.model.ResolutionPreset
import com.dha.axisforge.service.ShizukuServiceManager

object ResolutionDpiManager {
    private val PHYSICAL_SIZE_REGEX = Regex("""Physical size:\s*(\d+)x(\d+)""")
    private val OVERRIDE_SIZE_REGEX = Regex("""Override size:\s*(\d+)x(\d+)""")
    private val OVERRIDE_DENSITY_REGEX = Regex("""Override density:\s*(\d+)""")

    data class OverrideState(
        val isOverridden: Boolean,
        val sizeLabel: String? = null,
        val density: Int? = null
    )

    fun queryOverrideState(): OverrideState {
        val out = ShizukuServiceManager.executeShell("wm size && wm density")
        val sizeMatch = OVERRIDE_SIZE_REGEX.find(out)
        val densityMatch = OVERRIDE_DENSITY_REGEX.find(out)
        val sizeLabel = sizeMatch?.let { "${it.groupValues[1]}x${it.groupValues[2]}" }
        val density = densityMatch?.groupValues?.get(1)?.toIntOrNull()
        return OverrideState(
            isOverridden = sizeLabel != null || density != null,
            sizeLabel = sizeLabel,
            density = density
        )
    }

    fun apply(preset: ResolutionPreset): Boolean {
        val longSide = maxOf(preset.width, preset.height)
        val shortSide = minOf(preset.width, preset.height)
        val physOut = ShizukuServiceManager.executeShell("wm size")
        val match = PHYSICAL_SIZE_REGEX.find(physOut)
        val physW = match?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val physH = match?.groupValues?.get(2)?.toIntOrNull() ?: 0

        // `wm size WxH` always expects dimensions in the display panel's native physical orientation.
        // Passing landscape WxH (e.g. 1600x900) to a portrait physical phone panel (e.g. 1080x2400)
        // squishes landscape onto portrait and breaks rotation; match the physical orientation instead.
        val (targetW, targetH) = when {
            physW > 0 && physH > 0 && physW < physH -> shortSide to longSide
            physW > 0 && physH > 0 && physW > physH -> longSide to shortSide
            else -> preset.width to preset.height
        }

        val out = ShizukuServiceManager.executeShell(
            "wm size ${targetW}x${targetH} && wm density ${preset.density} && echo VDM_RES_OK"
        )
        return out.contains("VDM_RES_OK")
    }

    fun reset(): Boolean {
        val out = ShizukuServiceManager.executeShell(
            "wm size reset && wm density reset && echo VDM_RES_RESET"
        )
        return out.contains("VDM_RES_RESET")
    }
}

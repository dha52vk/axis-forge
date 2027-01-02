package com.dha.axisforge.graphics

import android.os.SystemClock
import com.dha.axisforge.service.ShizukuServiceManager
import java.util.Locale
import kotlin.math.roundToInt

/**
 * SurfaceFlinger latency FPS counter matching jd.smali & j7.smali 1:1.
 */
class FpsMonitor {
    private var cachedLayer: String = ""
    private var cachedLayerElapsedMs: Long = 0L
    private var cachedPkg: String = ""
    private var prevMaxTsNs: Long = 0L
    private var prevElapsedMs: Long = 0L
    private var stagnantLayerCount: Int = 0
    private var prevGfxTotalFrames: Long = -1L
    private var prevGfxElapsedMs: Long = 0L

    private val gfxFramesRegex = Regex("Total frames rendered:\\s*(\\d+)")
    private val layerMetaRegex = Regex("\\s+(?:parentId|relativeParentId|z)=.*$")

    private data class LayerCandidate(
        val name: String,
        val raw: String,
        val maxTs: Long,
        val count: Int
    )

    fun reset() {
        cachedLayer = ""
        cachedLayerElapsedMs = 0L
        cachedPkg = ""
        prevMaxTsNs = 0L
        prevElapsedMs = 0L
        stagnantLayerCount = 0
        prevGfxTotalFrames = -1L
        prevGfxElapsedMs = 0L
    }

    private fun extractSurfaceFlingerLayerName(rawLine: String): String {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("RequestedLayerState{") && trimmed.endsWith("}")) {
            trimmed
                .removePrefix("RequestedLayerState{")
                .removeSuffix("}")
                .replace(layerMetaRegex, "")
                .trim()
        } else {
            trimmed
        }
    }

    fun sampleFps(targetPackage: String): Int {
        val cleanPkg = targetPackage.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        if (cleanPkg != cachedPkg) {
            reset()
            cachedPkg = cleanPkg
        }
        val nowMs = SystemClock.elapsedRealtime()
        var raw = ""

        if (cachedLayer.isNotEmpty() && nowMs - cachedLayerElapsedMs < 30_000L) {
            val out = ShizukuServiceManager.executeShell("dumpsys SurfaceFlinger --latency ${shellQuote(cachedLayer)}")
            if (parseTimestamps(out).isNotEmpty()) {
                raw = out
            } else {
                cachedLayer = ""
                stagnantLayerCount = 0
            }
        }

        if (raw.isEmpty() && cleanPkg.isNotEmpty()) {
            val best = findActiveLayer(cleanPkg)
            if (best != null) {
                if (best.name != cachedLayer) {
                    prevMaxTsNs = 0L
                    prevElapsedMs = 0L
                }
                cachedLayer = best.name
                cachedLayerElapsedMs = nowMs
                raw = best.raw
            }
        }

        if (raw.isEmpty()) {
            raw = ShizukuServiceManager.executeShell("dumpsys SurfaceFlinger --latency")
        }

        val sampleMs = SystemClock.elapsedRealtime()
        val timestamps = parseTimestamps(raw)
        if (timestamps.isEmpty()) {
            prevElapsedMs = sampleMs
            return if (cleanPkg.isNotEmpty()) sampleFpsFromGfxInfo(cleanPkg) else 0
        }

        val maxTs = timestamps.last()
        val fps = if (prevMaxTsNs > 0L && maxTs > prevMaxTsNs && prevElapsedMs > 0L) {
            val newer = timestamps.filter { it > prevMaxTsNs }
            if (newer.size >= 2) {
                val spanNs = (newer.last() - newer.first()).coerceAtLeast(1L)
                ((newer.size - 1) * 1e9f / spanNs).roundToInt()
            } else {
                val spanMs = (sampleMs - prevElapsedMs).coerceAtLeast(1L)
                (newer.size * 1000f / spanMs).roundToInt()
            }
        } else if (prevMaxTsNs > 0L && maxTs == prevMaxTsNs && (sampleMs - prevElapsedMs) < 1500L) {
            val recent = timestamps.filter { it >= maxTs - 1_000_000_000L }
            if (recent.size >= 2) {
                val spanNs = (recent.last() - recent.first()).coerceAtLeast(1L)
                ((recent.size - 1) * 1e9f / spanNs).roundToInt()
            } else {
                0
            }
        } else {
            val recent = timestamps.filter { it >= maxTs - 1_000_000_000L }
            if (recent.size >= 2) {
                val spanNs = (recent.last() - recent.first()).coerceAtLeast(1L)
                ((recent.size - 1) * 1e9f / spanNs).roundToInt()
            } else {
                recent.size
            }
        }

        if (prevMaxTsNs > 0L && maxTs == prevMaxTsNs) {
            stagnantLayerCount++
            if (stagnantLayerCount >= 2) {
                cachedLayer = ""
                stagnantLayerCount = 0
            }
        } else {
            stagnantLayerCount = 0
        }

        prevMaxTsNs = maxTs
        prevElapsedMs = sampleMs
        return fps.coerceIn(0, 999)
    }

    private fun scoreLayerName(layer: String): Int {
        val lower = layer.lowercase(Locale.ROOT)
        var score = if (lower.contains("surfaceview")) 1300 else 100
        if (lower.contains("blast")) score += 800
        if (lower.contains("bufferqueue") || lower.contains("buffer queue")) score += 550
        if (lower.contains("vulkan") || lower.contains("surfacecontrol")) score += 450
        if (lower.contains("textureview") || lower.contains("texture view")) score += 400
        if (lower.contains("background")) score -= 2000
        if (lower.contains("inputsink") || lower.contains("input sink")) score -= 2000
        if (lower.contains("splash") || lower.contains("starting") || lower.contains("snapshot")) score -= 1800
        if (lower.contains("dim layer") || lower.contains("dimlayer") || lower.contains("wallpaper")) score -= 1500
        return score
    }

    private fun findActiveLayer(pkg: String): LayerCandidate? {
        val list = ShizukuServiceManager.executeShell("dumpsys SurfaceFlinger --list")
        if (list.isBlank()) return null
        val ranked = list.lineSequence()
            .map { extractSurfaceFlingerLayerName(it) }
            .filter { it.isNotEmpty() && it.contains(pkg, ignoreCase = true) }
            .distinct()
            .sortedByDescending { scoreLayerName(it) }
            .take(8)
            .toList()
        if (ranked.isEmpty()) return null

        val valid = mutableListOf<LayerCandidate>()
        for (layer in ranked) {
            val raw = ShizukuServiceManager.executeShell("dumpsys SurfaceFlinger --latency ${shellQuote(layer)}")
            val ts = parseTimestamps(raw)
            if (ts.isNotEmpty()) {
                valid.add(LayerCandidate(layer, raw, ts.last(), ts.size))
            }
        }
        if (valid.isEmpty()) return null

        val globalMaxTs = valid.maxOf { it.maxTs }
        val recent = valid.filter { globalMaxTs - it.maxTs <= 500_000_000L }
        return recent.firstOrNull { it.count >= 2 }
            ?: recent.firstOrNull()
            ?: valid.maxByOrNull { it.maxTs }
    }

    private fun parseTimestamps(raw: String): List<Long> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.lineSequence().drop(1).toList()
        val present = mutableListOf<Long>()
        val ready = mutableListOf<Long>()
        for (line in lines) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size >= 3) {
                val p = cols[1].toLongOrNull()
                if (p != null && p > 0L && p != Long.MAX_VALUE) {
                    present.add(p)
                }
                val r = cols[2].toLongOrNull()
                if (r != null && r > 0L && r != Long.MAX_VALUE) {
                    ready.add(r)
                }
            }
        }
        val chosen = if (present.size >= 2 || ready.size < 2) present else ready
        return chosen.distinct().sorted()
    }

    private fun sampleFpsFromGfxInfo(pkg: String): Int {
        val out = ShizukuServiceManager.executeShell("dumpsys gfxinfo ${shellQuote(pkg)}")
        val match = gfxFramesRegex.find(out) ?: return 0
        val totalFrames = match.groupValues[1].toLongOrNull() ?: return 0
        val nowMs = SystemClock.elapsedRealtime()
        val fps = if (prevGfxTotalFrames >= 0L && totalFrames >= prevGfxTotalFrames && prevGfxElapsedMs > 0L) {
            val dtMs = (nowMs - prevGfxElapsedMs).coerceAtLeast(1L)
            ((totalFrames - prevGfxTotalFrames) * 1000f / dtMs).roundToInt()
        } else {
            0
        }
        prevGfxTotalFrames = totalFrames
        prevGfxElapsedMs = nowMs
        return fps.coerceIn(0, 999)
    }
}

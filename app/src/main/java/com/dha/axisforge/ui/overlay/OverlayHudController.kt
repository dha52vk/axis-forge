package com.dha.axisforge.ui.overlay

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.graphics.FpsMonitor
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.service.ShizukuServiceManager
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal class OverlayHudController(
    private val serviceContext: Context,
    private val mainHandler: Handler,
    private val palette: OverlayThemePalette,
    private val host: Host
) {
    interface Host {
        val targetPackage: String
        val activeSlot: Int
        val inGame: Boolean
        fun localizedContext(): Context
        fun ensureHudOverlay(): FrameLayout?
        fun getHudOverlay(): FrameLayout?
    }

    private val fpsExecutor = Executors.newSingleThreadExecutor()
    private val fpsMonitor = FpsMonitor()
    private val fpsCheckInFlight = AtomicBoolean(false)
    private val debugHudInFlight = AtomicBoolean(false)
    private val touchWarningInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private var hudStatusBar: LinearLayout? = null
    private var fpsBadge: TextView? = null
    private var mappingNameBadge: TextView? = null
    private var tempBadge: TextView? = null
    private var ramBadge: TextView? = null
    private var cpuBadge: TextView? = null
    private var debugHudBar: LinearLayout? = null
    private var debugHudText: TextView? = null
    private var debugHudActive = false
    private var fpsMonitoring = false
    private var prevCpuTotal: Long = 0L
    private var prevCpuIdle: Long = 0L
    private var toastView: TextView? = null
    private var touchWarningView: LinearLayout? = null
    private var touchWarningVisible = false

    private val dp get() = palette::dp

    private val fpsRunnable = object : Runnable {
        override fun run() {
            if (!fpsMonitoring || !host.inGame) return
            val needFps = fpsBadge != null
            val needTemp = tempBadge != null
            val needRam = ramBadge != null
            val needCpu = cpuBadge != null
            if (!needFps && !needTemp && !needRam && !needCpu) return
            if (fpsCheckInFlight.compareAndSet(false, true)) {
                val pkg = host.targetPackage
                fpsExecutor.execute {
                    val fps = if (needFps) runCatching { fpsMonitor.sampleFps(pkg) }.getOrDefault(0) else 0
                    val tempC = if (needTemp) {
                        runCatching {
                            val intent = serviceContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
                            if (tenths > 0) tenths / 10f else -1f
                        }.getOrDefault(-1f)
                    } else -1f
                    val freeRamGb = if (needRam) {
                        runCatching {
                            val am = serviceContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                            val mi = ActivityManager.MemoryInfo()
                            am.getMemoryInfo(mi)
                            mi.availMem / (1024f * 1024f * 1024f)
                        }.getOrDefault(-1f)
                    } else -1f
                    val cpuPct = if (needCpu) sampleCpuPercent() else null
                    fpsCheckInFlight.set(false)
                    mainHandler.post {
                        if (needTemp && tempC > 0f) {
                            tempBadge?.apply {
                                text = String.format(Locale.US, "%.0f°C", tempC)
                                setTextColor(
                                    when {
                                        tempC < 38f -> 0xFF7FB87A.toInt()
                                        tempC <= 42f -> 0xFFD9923B.toInt()
                                        else -> 0xFFD95C48.toInt()
                                    }
                                )
                            }
                        }
                        if (needRam && freeRamGb >= 0f) {
                            ramBadge?.apply {
                                text = String.format(Locale.US, "%.1fG", freeRamGb)
                                setTextColor(
                                    when {
                                        freeRamGb >= 1.5f -> 0xFF7FB87A.toInt()
                                        freeRamGb >= 0.8f -> 0xFFD9923B.toInt()
                                        else -> 0xFFD95C48.toInt()
                                    }
                                )
                            }
                        }
                        if (needCpu && cpuPct != null) {
                            cpuBadge?.apply {
                                text = "$cpuPct%"
                                setTextColor(
                                    when {
                                        cpuPct < 60 -> 0xFF7FB87A.toInt()
                                        cpuPct < 85 -> 0xFFD9923B.toInt()
                                        else -> 0xFFD95C48.toInt()
                                    }
                                )
                            }
                        }
                        if (needFps) {
                            fpsBadge?.apply {
                                text = "$fps FPS"
                                setTextColor(
                                    when {
                                        fps >= 50 -> 0xFF7FB87A.toInt()
                                        fps >= 30 -> 0xFFD9923B.toInt()
                                        else -> 0xFFD95C48.toInt()
                                    }
                                )
                            }
                        }
                    }
                }
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val debugHudRunnable = object : Runnable {
        override fun run() {
            if (!debugHudActive || !host.inGame) return
            val tv = debugHudText ?: return
            val svc = ShizukuServiceManager.service
            if (svc != null && debugHudInFlight.compareAndSet(false, true)) {
                fpsExecutor.execute {
                    val snap = runCatching { svc.getSupportDiagnosticsSnapshot() }.getOrNull().orEmpty()
                    debugHudInFlight.set(false)
                    val liveLine = snap.lineSequence().firstOrNull { it.startsWith("LIVE|") } ?: return@execute
                    val map = liveLine.removePrefix("LIVE|").split('|').mapNotNull { kv ->
                        val idx = kv.indexOf('=')
                        if (idx > 0) kv.substring(0, idx) to kv.substring(idx + 1) else null
                    }.toMap()
                    val slots = map["slots"]?.toIntOrNull() ?: 0
                    val held = map["held"]?.toIntOrNull() ?: 0
                    val macrosCnt = map["macros"]?.toIntOrNull() ?: 0
                    val fpsOn = map["fps"] == "1"
                    val phys = map["phys"] == "1"
                    val paused = map["paused"] == "1"
                    val touchLabel = when {
                        paused -> "PAUSED"
                        phys -> "PHYS"
                        else -> "OK"
                    }
                    val textColor = when {
                        phys -> palette.accentDanger
                        slots > 0 -> palette.accentPrimary
                        else -> palette.textSecondary
                    }
                    val line = "SLOT:$slots | HELD:$held | MACRO:$macrosCnt | FPS:${if (fpsOn) "ON" else "OFF"} | TOUCH:$touchLabel"
                    mainHandler.post {
                        if (!debugHudActive || debugHudText !== tv) return@post
                        tv.text = line
                        tv.setTextColor(textColor)
                    }
                }
            }
            mainHandler.postDelayed(this, 250L)
        }
    }

    private fun sampleCpuPercent(): Int? {
        val raw = runCatching { ShizukuServiceManager.executeShell("head -n 1 /proc/stat") }.getOrNull().orEmpty().trim()
        if (!raw.startsWith("cpu")) return null
        val parts = raw.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return null
        val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
        val total = parts.sum()
        val prevT = prevCpuTotal
        val prevI = prevCpuIdle
        prevCpuTotal = total
        prevCpuIdle = idle
        if (prevT <= 0L || total <= prevT) return null
        val dTotal = total - prevT
        val dIdle = (idle - prevI).coerceAtLeast(0L)
        return (((dTotal - dIdle) * 100L) / dTotal).toInt().coerceIn(0, 100)
    }

    fun resetMonitoring() {
        fpsMonitoring = false
        fpsMonitor.reset()
        mainHandler.removeCallbacks(fpsRunnable)
    }

    fun clearOverlays() {
        hudStatusBar = null
        fpsBadge = null
        mappingNameBadge = null
        tempBadge = null
        ramBadge = null
        cpuBadge = null
        debugHudBar = null
        debugHudText = null
        debugHudActive = false
        mainHandler.removeCallbacks(debugHudRunnable)
        prevCpuTotal = 0L
        prevCpuIdle = 0L
        toastView = null
        touchWarningView = null
        touchWarningVisible = false
    }

    fun onInGameVisibilityChanged(inGame: Boolean) {
        hudStatusBar?.visibility = if (inGame) View.VISIBLE else View.GONE
        if (!inGame) hideTouchWarningImmediate()
    }

    fun updateTouchWarning(show: Boolean, suppress: Boolean) {
        if (!suppress) {
            if (show) {
                showTouchWarning()
            } else if (touchWarningVisible) {
                animateHideTouchWarning()
            }
        } else if (touchWarningVisible) {
            hideTouchWarningImmediate()
        }
    }

    fun shutdown() {
        fpsMonitoring = false
        mainHandler.removeCallbacks(fpsRunnable)
        mainHandler.removeCallbacks(debugHudRunnable)
        fpsExecutor.shutdownNow()
    }

    fun setupHudStatusOverlay() {
        val hudOverlay = host.getHudOverlay()
        hudStatusBar?.let { hudOverlay?.removeView(it) }
        val pkg = host.targetPackage
        val showMapping = AppPreferences.getShowMappingName(serviceContext, pkg)
        val showTemp = AppPreferences.getShowBatteryTemp(serviceContext, pkg)
        val showRam = AppPreferences.getShowRam(serviceContext, pkg)
        val showCpu = AppPreferences.getShowCpu(serviceContext, pkg)
        val showFps = AppPreferences.getShowFps(serviceContext, pkg)
        val anyDynamic = showTemp || showRam || showCpu || showFps
        fpsMonitoring = anyDynamic
        mainHandler.removeCallbacks(fpsRunnable)
        prevCpuTotal = 0L
        prevCpuIdle = 0L
        if (!host.inGame || (!showMapping && !anyDynamic)) {
            hudStatusBar = null
            fpsBadge = null
            mappingNameBadge = null
            tempBadge = null
            ramBadge = null
            cpuBadge = null
            setupDebugHudOverlay()
            return
        }
        val bar = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
        }
        var itemCount = 0
        fun addHudDividerIfNeeded() {
            if (itemCount > 0) {
                bar.addView(
                    View(serviceContext).apply {
                        setBackgroundColor(palette.strokeSubtle)
                        layoutParams = LinearLayout.LayoutParams(dp(1), dp(14))
                    }
                )
            }
            itemCount++
        }
        fun makeMetricBadge(initialText: String, desc: String, initialColor: Int): TextView = TextView(serviceContext).apply {
            text = initialText
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            contentDescription = desc
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            setTextColor(initialColor)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }

        if (showMapping) {
            addHudDividerIfNeeded()
            val tvMap = TextView(serviceContext).apply {
                text = AppPreferences.getSlotName(serviceContext, pkg, host.activeSlot)
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(160)
                contentDescription = text
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                setTextColor(palette.textPrimary)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }
            mappingNameBadge = tvMap
            bar.addView(tvMap)
        } else {
            mappingNameBadge = null
        }
        if (showTemp) {
            addHudDividerIfNeeded()
            val tvTemp = makeMetricBadge("--°C", "Temp", palette.textMuted)
            tempBadge = tvTemp
            bar.addView(tvTemp)
        } else {
            tempBadge = null
        }
        if (showRam) {
            addHudDividerIfNeeded()
            val tvRam = makeMetricBadge("--G", "RAM", palette.textMuted)
            ramBadge = tvRam
            bar.addView(tvRam)
        } else {
            ramBadge = null
        }
        if (showCpu) {
            addHudDividerIfNeeded()
            val tvCpu = makeMetricBadge("--%", "CPU", palette.textMuted)
            cpuBadge = tvCpu
            bar.addView(tvCpu)
        } else {
            cpuBadge = null
        }
        if (showFps) {
            addHudDividerIfNeeded()
            val tvFps = makeMetricBadge("0 FPS", "FPS", palette.accentDanger)
            fpsBadge = tvFps
            bar.addView(tvFps)
        } else {
            fpsBadge = null
        }
        hudStatusBar = bar
        host.ensureHudOverlay()?.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = dp(12)
                bottomMargin = dp(12)
            }
        )
        if (anyDynamic) {
            mainHandler.post(fpsRunnable)
        }
        setupDebugHudOverlay()
    }

    private fun setupDebugHudOverlay() {
        val hudOverlay = host.getHudOverlay()
        debugHudBar?.let { hudOverlay?.removeView(it) }
        mainHandler.removeCallbacks(debugHudRunnable)
        val showDebug = AppPreferences.getShowDebugHud(serviceContext, host.targetPackage)
        debugHudActive = host.inGame && showDebug
        if (!debugHudActive) {
            debugHudBar = null
            debugHudText = null
            return
        }
        val bar = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
        }
        val tv = TextView(serviceContext).apply {
            text = "SLOT:0 | HELD:0 | MACRO:0 | FPS:OFF | TOUCH:OK"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            setTextColor(palette.textSecondary)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(tv)
        debugHudBar = bar
        debugHudText = tv
        val bottomOffset = if (hudStatusBar != null) dp(44) else dp(12)
        host.ensureHudOverlay()?.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply {
                leftMargin = dp(12)
                bottomMargin = bottomOffset
            }
        )
        mainHandler.post(debugHudRunnable)
    }

    fun showOverlayToast(message: String) {
        if (!host.inGame) return
        toastView?.let { host.getHudOverlay()?.removeView(it) }
        val tv = TextView(serviceContext).apply {
            text = message
            textSize = 13f
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            elevation = dp(8).toFloat()
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
        }
        toastView = tv
        host.ensureHudOverlay()?.addView(
            tv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = dp(120) }
        )
        mainHandler.postDelayed({
            if (toastView === tv) {
                host.getHudOverlay()?.removeView(tv)
                toastView = null
            }
        }, 2000L)
    }

    private fun ensureTouchWarningView(): LinearLayout? {
        if (!host.inGame) return null
        touchWarningView?.let { return it }
        val loc = host.localizedContext()
        val container = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            background = palette.makeCardBg(palette.bgSurface, 0, palette.accentDanger, 1)
            visibility = View.GONE
            alpha = 0f
            translationY = -dp(12).toFloat()
        }
        container.addView(
            View(serviceContext).apply {
                setBackgroundColor(palette.accentDanger)
                layoutParams = LinearLayout.LayoutParams(dp(4), LinearLayout.LayoutParams.MATCH_PARENT)
            }
        )
        container.addView(
            ImageView(serviceContext).apply {
                setImageResource(R.drawable.ic_af_warning)
                setColorFilter(palette.accentDanger)
                contentDescription = loc.getString(R.string.touch_warning_title)
                isClickable = false
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    leftMargin = dp(12)
                    rightMargin = dp(12)
                }
            }
        )
        container.addView(
            View(serviceContext).apply {
                setBackgroundColor(palette.strokeSubtle)
                layoutParams = LinearLayout.LayoutParams(dp(1), dp(24))
            }
        )
        val textCol = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = false
            setPadding(dp(12), dp(8), dp(16), dp(8))
        }
        textCol.addView(
            TextView(serviceContext).apply {
                text = loc.getString(R.string.touch_warning_title)
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.textPrimary)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        textCol.addView(
            TextView(serviceContext).apply {
                text = loc.getString(R.string.touch_warning_subtitle)
                textSize = 12f
                typeface = Typeface.SANS_SERIF
                setTextColor(palette.textMuted)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
        )
        container.addView(textCol)
        touchWarningView = container
        host.ensureHudOverlay()?.addView(
            container,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(16)
                leftMargin = dp(16)
                rightMargin = dp(16)
            }
        )
        return container
    }

    private fun showTouchWarning() {
        val view = ensureTouchWarningView() ?: return
        if (!touchWarningVisible) {
            touchWarningVisible = true
            view.animate().cancel()
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = -dp(12).toFloat()
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140L)
                .setInterpolator(touchWarningInterpolator)
                .withEndAction(null)
                .start()
        }
    }

    private fun animateHideTouchWarning() {
        val view = touchWarningView ?: run {
            touchWarningVisible = false
            return
        }
        touchWarningVisible = false
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .translationY(-dp(8).toFloat())
            .setDuration(140L)
            .setInterpolator(touchWarningInterpolator)
            .withEndAction {
                if (!touchWarningVisible) {
                    view.visibility = View.GONE
                }
            }
            .start()
    }

    private fun hideTouchWarningImmediate() {
        touchWarningVisible = false
        touchWarningView?.let { v ->
            v.animate().cancel()
            v.visibility = View.GONE
            v.alpha = 0f
        }
    }
}

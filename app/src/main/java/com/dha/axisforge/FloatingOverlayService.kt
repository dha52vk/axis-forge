package com.dha.axisforge

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.view.InputDevice
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.engine.MacroBlock
import com.dha.axisforge.engine.MacroEngine
import com.dha.axisforge.engine.MacroScriptCodec
import com.dha.axisforge.graphics.AngleTextureManager
import com.dha.axisforge.graphics.DisplayColorManager
import com.dha.axisforge.graphics.LaunchOptionsManager
import com.dha.axisforge.graphics.FpsMonitor
import com.dha.axisforge.graphics.ResolutionDpiManager
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.CrosshairConfig
import com.dha.axisforge.service.ShizukuServiceManager
import com.dha.axisforge.ui.overlay.OverlayKeyView
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot

class FloatingOverlayService : Service() {

    companion object {
        const val EXTRA_TARGET_PACKAGE = "target_package"
        const val EXTRA_GAME_PACKAGE = "game_package"
        const val ACTION_SHOW_FLOATING_BUBBLE = "com.dha.axisforge.ACTION_SHOW_FLOATING_BUBBLE"
        const val ACTION_STOP_APP = "com.dha.axisforge.ACTION_STOP_APP"
        private const val CHANNEL_ID = "axisforge_overlay"
        private const val NOTIF_ID = 101
        private const val TAG = "AxisForgeOverlay"
        private const val FG_POLL_INTERVAL_MS = 650L
        private const val BUBBLE_AUTO_TUCK_MS = 3000L
    }

    // Hallmark Darkroom dynamic overlay tokens: Dark (amber) & Light (fibre paper)
    private fun isLightOverlayTheme(): Boolean = when (AppPreferences.getThemeMode(this)) {
        "light" -> true
        "dark" -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO
    }

    private val BG_SURFACE: Int get() = if (isLightOverlayTheme()) 0xF5F3EFE6.toInt() else 0xF51A1816.toInt()
    private val BG_ELEVATED: Int get() = if (isLightOverlayTheme()) 0xFFEAE4D8.toInt() else 0xFF221F1C.toInt()
    private val BG_SECONDARY: Int get() = if (isLightOverlayTheme()) 0xFFE2DBCD.toInt() else 0xFF2B2723.toInt()
    private val STROKE_SUBTLE: Int get() = if (isLightOverlayTheme()) 0xFFC8BFB0.toInt() else 0xFF3E3934.toInt()
    private val ACCENT_PRIMARY: Int get() = if (isLightOverlayTheme()) 0xFFB8441E.toInt() else 0xFFD9923B.toInt()
    private val ACCENT_INK: Int get() = if (isLightOverlayTheme()) 0xFFF3EFE6.toInt() else 0xFF1A1816.toInt()
    private val ACCENT_FORGE: Int get() = if (isLightOverlayTheme()) 0xFFB8441E.toInt() else 0xFFD9923B.toInt()
    private val ACCENT_DANGER: Int get() = if (isLightOverlayTheme()) 0xFFB83227.toInt() else 0xFFD95C48.toInt()
    private val TEXT_PRIMARY: Int get() = if (isLightOverlayTheme()) 0xFF1E1B18.toInt() else 0xFFEBE6DC.toInt()
    private val TEXT_SECONDARY: Int get() = if (isLightOverlayTheme()) 0xFF4A443D.toInt() else 0xFFC7C0B4.toInt()
    private val TEXT_MUTED: Int get() = if (isLightOverlayTheme()) 0xFF70685E.toInt() else 0xFF968E82.toInt()

    private lateinit var windowManager: WindowManager
    private lateinit var displayManager: DisplayManager
    private lateinit var inputManager: InputManager
    private val knownPeripherals = mutableMapOf<Int, String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val fpsExecutor = Executors.newSingleThreadExecutor()
    private val fpsMonitor = FpsMonitor()
    private val fgCheckInFlight = AtomicBoolean(false)
    private val fpsCheckInFlight = AtomicBoolean(false)

    private var targetPackage: String = ""
    private var activeSlot: Int = 1
    private var screenWidth: Int = 1080
    private var screenHeight: Int = 2400

    private var inGame = false
    private var screenInteractive = true
    private var colorApplied = false
    private var launchOptionsApplied = false

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var menuView: View? = null
    private var hudOverlay: FrameLayout? = null
    private var hintsOverlay: FrameLayout? = null
    private var editorOverlay: FrameLayout? = null
    private var editorGuideLayer: SwipeLineOverlayView? = null
    private var macroPickerOverlay: View? = null
    private var cursorView: FrameLayout? = null
    private var cursorIcon: ImageView? = null
    private var cursorParams: WindowManager.LayoutParams? = null
    private var lastCursorX = -1f
    private var lastCursorY = -1f
    private var lastCursorVisible = false
    private var lastFpsModeActive = false
    private var cursorChoreoRunning = false
    private var crosshairView: View? = null
    private var hudStatusBar: LinearLayout? = null
    private var fpsBadge: TextView? = null
    private var mappingNameBadge: TextView? = null
    private var tempBadge: TextView? = null
    private var ramBadge: TextView? = null
    private var cpuBadge: TextView? = null
    private var prevCpuTotal: Long = 0L
    private var prevCpuIdle: Long = 0L
    private var toastView: TextView? = null
    private var touchWarningView: LinearLayout? = null
    private var touchWarningVisible = false
    private val touchWarningInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var activeDialog: AlertDialog? = null
    private var keyCaptureDialog: AlertDialog? = null

    private var editMode = false
    private var hintsVisible = true
    private var overlayHidden = false
    private var bubbleTucked = false
    private val bubbleAutoTuckRunnable = Runnable { tuckFloatingBubble() }
    private var lastEditorBgTapMs = 0L
    private var lastEditorBgTapX = 0f
    private var lastEditorBgTapY = 0f
    private var editorPaletteX = -1
    private var editorPaletteY = -1
    private var editorPaletteCollapsed = true
    private var fpsMonitoring = false
    private var selectedWidgetTag: String? = null
    private var topWindowSeq = 0L
    private var cursorWindowSeq = -1L
    private var cursorElevateScheduled = false

    private val elevateCursorRunnable = Runnable {
        cursorElevateScheduled = false
        ensureCursorOnTop()
    }

    private val cursorFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!cursorChoreoRunning) return
            if (inGame) {
                val svc = ShizukuServiceManager.service
                if (svc != null && svc.isActive) {
                    runCatching {
                        val vmPacked = svc.takeVirtualMouseStatePacked()
                        val fpsMode = (vmPacked and 1L) != 0L
                        val y = ((vmPacked ushr 1) and 0x7fffffffL).toInt()
                        val x = ((vmPacked ushr 32) and 0x7fffffffL).toInt()
                        val cursorShouldShow = !fpsMode || menuView != null || editMode
                        updateCursorPosition(x, y, cursorShouldShow)
                        if (lastFpsModeActive != fpsMode) {
                            lastFpsModeActive = fpsMode
                            updateCrosshairVisibility()
                        }
                    }
                }
            }
            if (cursorChoreoRunning) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val positions = mutableListOf<KeyPositionManager.KeyPosition>()
    private val autoTaps = mutableListOf<KeyPositionManager.AutoTapEntry>()
    private val macros = mutableListOf<KeyPositionManager.MacroEntry>()
    private val radials = mutableListOf<KeyPositionManager.RadialEntry>()
    private val releaseTaps = mutableListOf<KeyPositionManager.ReleaseTapEntry>()

    private val hotReloadRunnable = Runnable {
        if (!inGame) return@Runnable
        bgExecutor.execute {
            if (inGame) startEngine()
        }
    }

    private fun isMouseOrKeyboard(dev: InputDevice): Boolean {
        if (dev.isVirtual) return false
        if (Build.VERSION.SDK_INT >= 29 && !dev.isExternal) return false
        val src = dev.sources
        val isTouchscreen = (src and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN
        val isMouse = (src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE && !isTouchscreen
        val isKbd = (src and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD &&
            dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        val name = dev.name.lowercase()
        val ignored = name.contains("gpio") || name.contains("pwrkey") || name.contains("kpd") ||
            name.contains("headset") || name.contains("fingerprint") || name.contains("uinput") ||
            name.contains("virtual")
        return (isMouse || isKbd) && !ignored
    }

    private fun scheduleHotReload() {
        if (!inGame) return
        mainHandler.removeCallbacks(hotReloadRunnable)
        mainHandler.postDelayed(hotReloadRunnable, 400L)
    }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            val dev = inputManager.getInputDevice(deviceId) ?: return
            if (!isMouseOrKeyboard(dev)) return
            knownPeripherals[deviceId] = dev.name
            if (inGame) {
                showOverlayToast(getString(R.string.input_device_toast_added, dev.name))
                scheduleHotReload()
            }
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            val removedName = knownPeripherals.remove(deviceId) ?: return
            if (inGame) {
                showOverlayToast("Disconnected: $removedName")
                scheduleHotReload()
            }
        }

        override fun onInputDeviceChanged(deviceId: Int) {
            if (inGame && knownPeripherals.containsKey(deviceId)) {
                scheduleHotReload()
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            mainHandler.post { checkScreenSizeChanged() }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    setInGame(false)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    screenInteractive = true
                    mainHandler.removeCallbacks(foregroundCheckRunnable)
                    mainHandler.post(foregroundCheckRunnable)
                }
            }
        }
    }

    private val foregroundCheckRunnable = object : Runnable {
        override fun run() {
            if (targetPackage.isEmpty()) {
                mainHandler.postDelayed(this, FG_POLL_INTERVAL_MS)
                return
            }
            if (!screenInteractive) {
                setInGame(false)
                mainHandler.postDelayed(this, FG_POLL_INTERVAL_MS)
                return
            }
            val svc = ShizukuServiceManager.service
            if (svc != null && fgCheckInFlight.compareAndSet(false, true)) {
                bgExecutor.execute {
                    val fgPkg = runCatching { svc.getForegroundPackage() }.getOrDefault("")
                    fgCheckInFlight.set(false)
                    mainHandler.post {
                        if (!screenInteractive) {
                            setInGame(false)
                        } else if (fgPkg.isNotEmpty()) {
                            setInGame(fgPkg == targetPackage)
                        }
                    }
                }
            }
            mainHandler.postDelayed(this, FG_POLL_INTERVAL_MS)
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (inGame) {
                val svc = ShizukuServiceManager.service
                if (svc != null && svc.isActive) {
                    runCatching {
                        val ctrlPacked = svc.takeControlEventsPacked()
                        if ((ctrlPacked and 1L) != 0L) {
                            overlayHidden = !overlayHidden
                            AppPreferences.setFloatingBubbleHidden(this@FloatingOverlayService, targetPackage, overlayHidden)
                            applyOverlayVisibility()
                        }
                        if ((ctrlPacked and 4L) != 0L) {
                            val target = (ctrlPacked ushr 32).toInt()
                            switchSlot(if (target > 0) target else nextSlot())
                        }
                        val touchBlocked = (ctrlPacked and 8L) != 0L
                        if (!editMode && menuView == null) {
                            if (touchBlocked) {
                                showTouchWarning()
                            } else if (touchWarningVisible) {
                                animateHideTouchWarning()
                            }
                        } else if (touchWarningVisible) {
                            hideTouchWarningImmediate()
                        }
                    }
                }
            }
            mainHandler.postDelayed(this, 100L)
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

    private val fpsRunnable = object : Runnable {
        override fun run() {
            if (!fpsMonitoring || !inGame) return
            val needFps = fpsBadge != null
            val needTemp = tempBadge != null
            val needRam = ramBadge != null
            val needCpu = cpuBadge != null
            if (!needFps && !needTemp && !needRam && !needCpu) return
            if (fpsCheckInFlight.compareAndSet(false, true)) {
                fpsExecutor.execute {
                    val fps = if (needFps) runCatching { fpsMonitor.sampleFps(targetPackage) }.getOrDefault(0) else 0
                    val tempC = if (needTemp) {
                        runCatching {
                            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
                            if (tenths > 0) tenths / 10f else -1f
                        }.getOrDefault(-1f)
                    } else -1f
                    val freeRamGb = if (needRam) {
                        runCatching {
                            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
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
                                text = String.format(java.util.Locale.US, "%.0f°C", tempC)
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
                                text = String.format(java.util.Locale.US, "%.1fG", freeRamGb)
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

    private val shizukuConnListener: (Boolean) -> Unit = { connected ->
        if (connected) {
            mainHandler.post {
                if (targetPackage.isNotEmpty()) {
                    mainHandler.removeCallbacks(foregroundCheckRunnable)
                    mainHandler.post(foregroundCheckRunnable)
                    if (inGame) {
                        startEngine()
                    }
                }
            }
        }
    }

    private fun dialogContext(): Context =
        android.view.ContextThemeWrapper(localizedContext(), android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun localizedContext(): Context {
        val code = AppPreferences.getLanguageMode(this).let { if (it == "in") "id" else it }
        if (code.isBlank() || code == "system") return this
        val cfg = Configuration(resources.configuration)
        cfg.setLocale(java.util.Locale.forLanguageTag(code))
        return createConfigurationContext(cfg)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        updateDisplayMetrics()
        startForegroundNotification()
        displayManager.registerDisplayListener(displayListener, mainHandler)
        inputManager.inputDeviceIds.forEach { id ->
            val dev = inputManager.getInputDevice(id) ?: return@forEach
            if (isMouseOrKeyboard(dev)) knownPeripherals[id] = dev.name
        }
        inputManager.registerInputDeviceListener(inputDeviceListener, mainHandler)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        ShizukuServiceManager.addConnectionListener(shizukuConnListener)
        ShizukuServiceManager.bind(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        checkScreenSizeChanged()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_APP) {
            val appCtx = applicationContext
            Thread {
                runCatching { DisplayColorManager.reset(appCtx) }
                runCatching { AngleTextureManager.restore(appCtx) }
                runCatching { ResolutionDpiManager.reset() }
                runCatching { ShizukuServiceManager.unbind(appCtx) }
            }.apply { isDaemon = true }.start()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SHOW_FLOATING_BUBBLE) {
            overlayHidden = false
            AppPreferences.setFloatingBubbleHidden(this, targetPackage, false)
            applyOverlayVisibility()
            return START_STICKY
        }
        val pkg = intent?.getStringExtra(EXTRA_GAME_PACKAGE)
            ?: intent?.getStringExtra(EXTRA_TARGET_PACKAGE)
        val pkgChanged = !pkg.isNullOrEmpty() && pkg != targetPackage
        if (!pkg.isNullOrEmpty()) targetPackage = pkg
        if (pkgChanged && inGame) {
            setInGame(false)
        }
        updateDisplayMetrics()
        activeSlot = AppPreferences.getActiveSlot(this, targetPackage)
        overlayHidden = AppPreferences.isFloatingBubbleHidden(this, targetPackage)
        hintsVisible = AppPreferences.isHintsVisible(this, targetPackage) &&
            AppPreferences.getOverlayOpacity(this, targetPackage) > 0
        loadSlotData()

        // Ensure overlays stay hidden until foreground monitor confirms target game is active
        mainHandler.removeCallbacks(foregroundCheckRunnable)
        mainHandler.post(foregroundCheckRunnable)
        mainHandler.removeCallbacks(pollRunnable)
        mainHandler.post(pollRunnable)
        startCursorChoreographer()
        return START_STICKY
    }

    private fun startCursorChoreographer() {
        if (cursorChoreoRunning) return
        cursorChoreoRunning = true
        Choreographer.getInstance().postFrameCallback(cursorFrameCallback)
    }

    private fun stopCursorChoreographer() {
        cursorChoreoRunning = false
        runCatching { Choreographer.getInstance().removeFrameCallback(cursorFrameCallback) }
    }

    override fun onDestroy() {
        ShizukuServiceManager.removeConnectionListener(shizukuConnListener)
        runCatching { displayManager.unregisterDisplayListener(displayListener) }
        runCatching { inputManager.unregisterInputDeviceListener(inputDeviceListener) }
        runCatching { unregisterReceiver(screenReceiver) }
        stopCursorChoreographer()
        mainHandler.removeCallbacksAndMessages(null)
        dismissActiveDialog()
        if (editMode) {
            saveSlotData()
            editMode = false
        }
        fpsMonitoring = false
        removeAllOverlayViews()
        restoreDisplayColorIfNeeded(detached = true)
        restoreLaunchOptionsIfNeeded(detached = true)
        runCatching { ShizukuServiceManager.service?.stopService() }
        bgExecutor.shutdownNow()
        fpsExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val loc = localizedContext()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "AxisForge Engine", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(ch)
        val showIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_SHOW_FLOATING_BUBBLE
        }
        val showPendingIntent = PendingIntent.getService(
            this,
            0,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, FloatingOverlayService::class.java).apply {
            action = ACTION_STOP_APP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("AxisForge")
            .setContentText(loc.getString(R.string.notif_tap_to_stop))
            .setContentIntent(stopPendingIntent)
            .addAction(0, loc.getString(R.string.notif_show_bubble), showPendingIntent)
            .addAction(0, loc.getString(R.string.notif_stop_app), stopPendingIntent)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateDisplayMetrics() {
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenWidth = bounds.width().coerceAtLeast(1)
            screenHeight = bounds.height().coerceAtLeast(1)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels.coerceAtLeast(1)
            screenHeight = metrics.heightPixels.coerceAtLeast(1)
        }
    }

    private fun checkScreenSizeChanged() {
        val prevW = screenWidth
        val prevH = screenHeight
        updateDisplayMetrics()
        if (screenWidth != prevW || screenHeight != prevH) {
            Log.d(TAG, "Screen resized: ${prevW}x${prevH} -> ${screenWidth}x${screenHeight}")
            onScreenSizeChanged()
        }
    }

    private fun onScreenSizeChanged() {
        val bp = bubbleParams
        val bv = bubbleView
        if (bp != null && bv != null) {
            val sz = bp.width.coerceAtLeast(dp(44))
            val maxX = (screenWidth - sz).coerceAtLeast(0)
            val maxY = (screenHeight - sz).coerceAtLeast(0)
            val rx = AppPreferences.getBubblePosXRatio(this, targetPackage)
            val ry = AppPreferences.getBubblePosYRatio(this, targetPackage)
            bp.x = if (rx >= 0f) (rx * maxX).toInt().coerceIn(0, maxX) else bp.x.coerceIn(0, maxX)
            bp.y = if (ry >= 0f) (ry * maxY).toInt().coerceIn(0, maxY) else bp.y.coerceIn(0, maxY)
            bubbleTucked = false
            bv.alpha = AppPreferences.getFloatIconOpacity(this) / 100f
            runCatching { windowManager.updateViewLayout(bv, bp) }
            scheduleBubbleAutoTuck()
        }
        runCatching { ShizukuServiceManager.service?.updateScreenSize(screenWidth, screenHeight) }
        pushProfileToEngine()
        if (inGame) {
            if (editMode) {
                rebuildEditorViews()
            } else {
                updateHintsOverlay()
            }
            setupCrosshairOverlay()
        }
    }

    private fun setInGame(nowInGame: Boolean) {
        if (inGame == nowInGame) return
        inGame = nowInGame
        Log.d(TAG, "setInGame($nowInGame) target=$targetPackage size=${screenWidth}x${screenHeight}")
        if (nowInGame) {
            fpsMonitor.reset()
            updateDisplayMetrics()
            loadSlotData()
            val col = AppPreferences.getColorSettings(this, targetPackage)
            if (col.enabled) {
                colorApplied = true
                bgExecutor.execute {
                    if (ShizukuServiceManager.awaitService(this, 2000L) != null) {
                        runCatching { DisplayColorManager.apply(this, col) }
                    }
                }
            }
            val launchOpts = AppPreferences.getLaunchOptions(this, targetPackage)
            if (launchOpts.isAnyEnabled) {
                launchOptionsApplied = true
                bgExecutor.execute {
                    if (ShizukuServiceManager.awaitService(this, 2000L) != null) {
                        runCatching { LaunchOptionsManager.apply(this, targetPackage, launchOpts) }
                    }
                }
            }
            setupFloatingBubble()
            setupCrosshairOverlay()
            setupHudStatusOverlay()
            hintsVisible = AppPreferences.isHintsVisible(this, targetPackage) &&
                AppPreferences.getOverlayOpacity(this, targetPackage) > 0
            updateHintsOverlay()
            setupCursorOverlay()
            overlayHidden = AppPreferences.isFloatingBubbleHidden(this, targetPackage)
            applyOverlayVisibility()
            startEngine()
            runCatching {
                ShizukuServiceManager.service?.setTypingMode(false)
                ShizukuServiceManager.service?.setInputDisabled(false)
                ShizukuServiceManager.service?.setMapperPaused(false)
            }
        } else {
            if (editMode) {
                toggleEditMode(false, save = true)
            }
            dismissActiveDialog()
            removeAllOverlayViews()
            fpsMonitoring = false
            fpsMonitor.reset()
            mainHandler.removeCallbacks(fpsRunnable)
            runCatching { ShizukuServiceManager.service?.stopService() }
            restoreDisplayColorIfNeeded()
        restoreLaunchOptionsIfNeeded()
        }
    }

    private fun restoreDisplayColorIfNeeded(detached: Boolean = false) {
        if (!colorApplied) return
        colorApplied = false
        val appCtx = applicationContext
        if (detached) {
            Thread({ runCatching { DisplayColorManager.reset(appCtx) } }, "AF-ColorRestore").apply {
                isDaemon = true
                start()
            }
        } else {
            bgExecutor.execute {
                runCatching { DisplayColorManager.reset(appCtx) }
            }
        }
    }

    private fun restoreLaunchOptionsIfNeeded(detached: Boolean = false) {
        val shouldRestore = launchOptionsApplied || LaunchOptionsManager.hasPendingRestore(this)
        if (!shouldRestore) return
        launchOptionsApplied = false
        val appCtx = applicationContext
        if (detached) {
            Thread({ runCatching { LaunchOptionsManager.restore(appCtx) } }, "AF-LaunchRestore").apply {
                isDaemon = true
                start()
            }
        } else {
            bgExecutor.execute {
                runCatching { LaunchOptionsManager.restore(appCtx) }
            }
        }
    }

    private fun removeAllOverlayViews() {
        removeViewSafe(bubbleView); bubbleView = null; bubbleParams = null
        removeViewSafe(menuView); menuView = null
        removeViewSafe(hudOverlay); hudOverlay = null
        hintsOverlay = null
        removeViewSafe(editorOverlay); editorOverlay = null
        editorGuideLayer = null
        removeViewSafe(macroPickerOverlay); macroPickerOverlay = null
        removeViewSafe(cursorView); cursorView = null; cursorIcon = null; cursorParams = null
        lastCursorX = -1f
        lastCursorY = -1f
        lastCursorVisible = false
        crosshairView = null
        hudStatusBar = null
        fpsBadge = null
        mappingNameBadge = null
        tempBadge = null
        ramBadge = null
        cpuBadge = null
        prevCpuTotal = 0L
        prevCpuIdle = 0L
        toastView = null
        touchWarningView = null
        touchWarningVisible = false
        topWindowSeq = 0L
        cursorWindowSeq = -1L
        cursorElevateScheduled = false
        mainHandler.removeCallbacks(elevateCursorRunnable)
        mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        bubbleTucked = false
    }

    private fun dismissKeyCaptureDialog() {
        runCatching { keyCaptureDialog?.dismiss() }
        keyCaptureDialog = null
    }

    private fun dismissActiveDialog() {
        dismissKeyCaptureDialog()
        runCatching { activeDialog?.dismiss() }
        activeDialog = null
    }

    private fun hideSoftKeyboard(view: View?) {
        val token = view?.windowToken ?: return
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    private fun restoreKeyboardMapping() {
        bgExecutor.execute {
            runCatching {
                ShizukuServiceManager.service?.setTypingMode(false)
            }
        }
    }

    private fun showManagedDialog(dlg: AlertDialog) {
        dismissActiveDialog()
        dlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dlg.setOnDismissListener {
            hideSoftKeyboard(dlg.currentFocus ?: dlg.window?.decorView)
            if (activeDialog === dlg) activeDialog = null
            restoreKeyboardMapping()
            mainHandler.postDelayed({
                if (inGame && activeDialog == null && keyCaptureDialog == null) {
                    restoreKeyboardMapping()
                }
            }, 200L)
        }
        activeDialog = dlg
        dlg.show()
        mainHandler.post { ensureCursorOnTop(force = true) }
        mainHandler.postDelayed({
            if (activeDialog === dlg) ensureCursorOnTop(force = true)
        }, 80L)
    }

    private fun loadSlotData() {
        positions.clear()
        positions.addAll(AppPreferences.loadPositions(this, targetPackage, activeSlot))
        autoTaps.clear()
        autoTaps.addAll(AppPreferences.loadAutoTaps(this, targetPackage, activeSlot))
        macros.clear()
        macros.addAll(AppPreferences.loadMacros(this, targetPackage, activeSlot))
        radials.clear()
        radials.addAll(AppPreferences.loadRadials(this, targetPackage, activeSlot))
        releaseTaps.clear()
        releaseTaps.addAll(AppPreferences.loadReleaseTaps(this, targetPackage, activeSlot))
    }

    private fun saveSlotData() {
        AppPreferences.savePositions(this, targetPackage, activeSlot, positions)
        AppPreferences.saveAutoTaps(this, targetPackage, activeSlot, autoTaps)
        AppPreferences.saveMacros(this, targetPackage, activeSlot, macros)
        AppPreferences.saveRadials(this, targetPackage, activeSlot, radials)
        AppPreferences.saveReleaseTaps(this, targetPackage, activeSlot, releaseTaps)
        val svc = ShizukuServiceManager.service
        if (svc != null && svc.isActive) {
            pushProfileToEngine()
        } else if (inGame) {
            startEngine()
        }
    }

    private fun startEngine() {
        val svc = ShizukuServiceManager.service ?: return
        runCatching {
            val profile = AppPreferences.buildProfile(this, targetPackage, activeSlot, screenWidth, screenHeight)
            svc.setRandomClickSettings(AppPreferences.getRandomMode(this, targetPackage), 12)
            val joyRand = AppPreferences.getRandomJoystickLevel(this, targetPackage)
            svc.setRandomJoystickSettings(joyRand > 0, joyRand)
            svc.setShiftWasdMode(AppPreferences.getShiftWasdMode(this, targetPackage))
            svc.setCursorAreaMode(if (AppPreferences.getCursorAreaLimit(this, targetPackage)) 1 else 0)
            svc.setMouseSensitivity(AppPreferences.getCursorSensitivity(this, targetPackage))
            svc.setPollingRate(profile.fpsCamera.mousePollingRate)
            svc.startService(profile.toJsonString(), screenWidth, screenHeight)
        }.onFailure {
            Log.w(TAG, "startEngine failed: ${it.message}")
        }
    }

    private fun pushProfileToEngine() {
        val svc = ShizukuServiceManager.service ?: return
        runCatching {
            val profile = AppPreferences.buildProfile(this, targetPackage, activeSlot, screenWidth, screenHeight)
            svc.updateProfile(profile.toJsonString())
        }
    }

    private fun nextSlot(): Int {
        val count = AppPreferences.getSlotCount(this, targetPackage)
        return if (activeSlot >= count) 1 else activeSlot + 1
    }

    private fun switchSlot(slot: Int) {
        val count = AppPreferences.getSlotCount(this, targetPackage)
        val target = slot.coerceIn(1, count)
        if (target == activeSlot) return
        activeSlot = target
        AppPreferences.setActiveSlot(this, targetPackage, activeSlot)
        runCatching { ShizukuServiceManager.service?.prepareMappingSwitch() }
        loadSlotData()
        pushProfileToEngine()
        runCatching { ShizukuServiceManager.service?.resetAimAfterMappingSwitch() }
        if (editMode) {
            selectedWidgetTag = null
            rebuildEditorViews()
        } else {
            updateHintsOverlay()
        }
        setupHudStatusOverlay()
        showOverlayToast(getString(R.string.mapping_switched, AppPreferences.getSlotName(this, targetPackage, activeSlot)))
    }

    // --- Floating Bubble & Quick Menu ---

    @SuppressLint("ClickableViewAccessibility")
    private fun setupFloatingBubble() {
        removeViewSafe(bubbleView)
        if (!inGame) {
            bubbleView = null
            bubbleParams = null
            return
        }
        val size = dp(AppPreferences.getFloatIconSizeDp(this))
        val maxX = (screenWidth - size).coerceAtLeast(0)
        val maxY = (screenHeight - size).coerceAtLeast(0)
        val savedXRatio = AppPreferences.getBubblePosXRatio(this, targetPackage)
        val savedYRatio = AppPreferences.getBubblePosYRatio(this, targetPackage)
        val params = baseOverlayParams(size, size, notFocusable = true).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedXRatio >= 0f) (savedXRatio * maxX).toInt().coerceIn(0, maxX) else dp(16).coerceIn(0, maxX)
            y = if (savedYRatio >= 0f) (savedYRatio * maxY).toInt().coerceIn(0, maxY) else (screenHeight / 3).coerceIn(0, maxY)
            title = "AF-Logo"
        }
        val baseAlpha = AppPreferences.getFloatIconOpacity(this) / 100f
        val customIconPath = AppPreferences.getFloatIconPath(this)
        val customBmp = customIconPath?.takeIf { java.io.File(it).exists() }?.let {
            runCatching { BitmapFactory.decodeFile(it) }.getOrNull()
        }
        val bubble = ImageView(this).apply {
            if (customBmp != null) {
                setImageBitmap(customBmp)
            } else {
                setImageResource(R.mipmap.app_icon_nobg)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.menu_title)
            elevation = dp(6).toFloat()
            alpha = baseAlpha
            setBackgroundColor(Color.TRANSPARENT)
        }
        var initX = 0; var initY = 0; var downX = 0f; var downY = 0f; var moved = false
        bubble.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    untuckFloatingBubble(reschedule = false)
                    initX = params.x; initY = params.y
                    downX = ev.rawX; downY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = (initX + dx).coerceIn(0, (screenWidth - size).coerceAtLeast(0))
                    params.y = (initY + dy).coerceIn(0, (screenHeight - size).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(bubble, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleMenu()
                    } else {
                        val curMaxX = (screenWidth - size).coerceAtLeast(1)
                        val curMaxY = (screenHeight - size).coerceAtLeast(1)
                        AppPreferences.setBubblePosXRatio(this@FloatingOverlayService, targetPackage, params.x.toFloat() / curMaxX)
                        AppPreferences.setBubblePosYRatio(this@FloatingOverlayService, targetPackage, params.y.toFloat() / curMaxY)
                        scheduleBubbleAutoTuck()
                    }
                    true
                }
                else -> false
            }
        }
        bubbleParams = params
        bubbleView = bubble
        bubbleTucked = false
        addViewSafe(bubble, params)
        scheduleBubbleAutoTuck()
    }

    private fun scheduleBubbleAutoTuck() {
        mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        if (inGame && !overlayHidden && !editMode && menuView == null && bubbleView != null) {
            mainHandler.postDelayed(bubbleAutoTuckRunnable, BUBBLE_AUTO_TUCK_MS)
        }
    }

    private fun tuckFloatingBubble() {
        if (!inGame || overlayHidden || editMode || menuView != null) return
        val bv = bubbleView ?: return
        val bp = bubbleParams ?: return
        val size = bp.width.coerceAtLeast(dp(44))
        val snapLeft = (bp.x + size / 2) < (screenWidth / 2)
        bp.x = if (snapLeft) -(size / 2) else (screenWidth - size / 2)
        val baseAlpha = AppPreferences.getFloatIconOpacity(this) / 100f
        bubbleTucked = true
        bv.alpha = (baseAlpha * 0.55f).coerceAtLeast(0.15f)
        runCatching { windowManager.updateViewLayout(bv, bp) }
    }

    private fun untuckFloatingBubble(reschedule: Boolean = true) {
        mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        val bv = bubbleView
        val bp = bubbleParams
        if (bubbleTucked && bv != null && bp != null) {
            val size = bp.width.coerceAtLeast(dp(44))
            val maxX = (screenWidth - size).coerceAtLeast(0)
            bp.x = bp.x.coerceIn(0, maxX)
            bubbleTucked = false
            bv.alpha = AppPreferences.getFloatIconOpacity(this) / 100f
            runCatching { windowManager.updateViewLayout(bv, bp) }
        }
        if (reschedule) scheduleBubbleAutoTuck()
    }

    private fun makeCardBg(
        fillColor: Int,
        @Suppress("UNUSED_PARAMETER") radiusDp: Int = 0,
        strokeColor: Int = STROKE_SUBTLE,
        strokeDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = 0f
        if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
    }

    private fun makePillButton(
        ctx: Context,
        label: String,
        bgColor: Int = BG_ELEVATED,
        heightDp: Int = 44,
        radiusDp: Int = 0,
        strokeColor: Int = STROKE_SUBTLE,
        onClick: () -> Unit
    ): Button = Button(ctx).apply {
        text = label
        setTextColor(if (bgColor == ACCENT_PRIMARY) ACCENT_INK else TEXT_PRIMARY)
        textSize = 13f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        isAllCaps = false
        includeFontPadding = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(heightDp)
        minimumHeight = dp(heightDp)
        setPadding(dp(12), 0, dp(12), 0)
        background = makeCardBg(bgColor, radiusDp, strokeColor, if (bgColor == ACCENT_PRIMARY || bgColor == ACCENT_DANGER) 0 else 1)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    private class DarkroomToggleRow(
        val view: LinearLayout,
        initial: Boolean,
        private val onRender: (Boolean) -> Unit,
        private val onChanged: ((Boolean) -> Unit)?
    ) {
        var isChecked: Boolean = initial
            set(value) {
                if (field == value) return
                field = value
                onRender(value)
                onChanged?.invoke(value)
            }
    }

    private fun makeDarkroomToggleRow(
        ctx: Context,
        label: String,
        initial: Boolean,
        onChanged: ((Boolean) -> Unit)? = null
    ): DarkroomToggleRow {
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        }
        val labelTv = TextView(ctx).apply {
            text = label
            textSize = 13f
            typeface = mediumType
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        val checkBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        }
        val checkIcon = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_check)
            setColorFilter(ACCENT_INK)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        checkBox.addView(checkIcon)
        row.addView(labelTv)
        row.addView(checkBox)

        fun render(checked: Boolean) {
            row.background = makeCardBg(
                if (checked) 0x1FD9923B.toInt() else BG_ELEVATED,
                0,
                if (checked) ACCENT_FORGE else STROKE_SUBTLE,
                1
            )
            labelTv.setTextColor(TEXT_PRIMARY)
            checkBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(if (checked) ACCENT_PRIMARY else BG_SURFACE)
                setStroke(
                    if (checked) dp(1) else (1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(2),
                    if (checked) ACCENT_PRIMARY else TEXT_MUTED
                )
            }
            checkIcon.visibility = if (checked) View.VISIBLE else View.GONE
        }

        val holder = DarkroomToggleRow(row, initial, ::render, onChanged)
        render(initial)
        row.setOnClickListener { holder.isChecked = !holder.isChecked }
        return holder
    }

    private fun makeSectionHeader(ctx: Context, title: String): TextView = TextView(ctx).apply {
        text = title
        textSize = 12f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(TEXT_MUTED)
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun makeStyledInput(
        ctx: Context,
        value: String,
        hintText: String,
        inputTypeFlags: Int = InputType.TYPE_CLASS_TEXT
    ): EditText = EditText(ctx).apply {
        setText(value)
        hint = hintText
        setTextColor(TEXT_PRIMARY)
        setHintTextColor(TEXT_MUTED)
        textSize = 14f
        inputType = inputTypeFlags
        minHeight = dp(44)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    private fun toggleMenu() {
        if (menuView != null) {
            removeViewSafe(menuView)
            menuView = null
            scheduleBubbleAutoTuck()
            return
        }
        if (!inGame) return
        untuckFloatingBubble(reschedule = false)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            elevation = 0f
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        // Header row: active slot + AxisForge subtitle | Close button
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = AppPreferences.getSlotName(this@FloatingOverlayService, targetPackage, activeSlot)
            setTextColor(TEXT_PRIMARY)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(TextView(this).apply {
            text = "AxisForge"
            setTextColor(TEXT_MUTED)
            textSize = 11f
        })
        val closeBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = getString(R.string.cancel)
            background = null
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { toggleMenu() }
        }
        header.addView(titleCol)
        header.addView(closeBtn)
        panel.addView(header)
        panel.addView(
            View(this).apply {
                setBackgroundColor(STROKE_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply { bottomMargin = dp(12) }
            }
        )

        // Primary action: full-width Edit button
        val editBtn = makePillButton(this, getString(R.string.btn_edit), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            toggleMenu()
            toggleEditMode(true)
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { bottomMargin = dp(8) }
        }
        panel.addView(editBtn)

        // 2-column grid for secondary & destructive actions
        val grid = GridLayout(this).apply {
            columnCount = 2
            useDefaultMargins = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val gap = dp(8)
        fun addGridBtn(label: String, row: Int, col: Int, bg: Int = BG_ELEVATED, stroke: Int = STROKE_SUBTLE, onClick: () -> Unit) {
            val btn = makePillButton(this, label, bg, heightDp = 40, radiusDp = 0, strokeColor = stroke, onClick = onClick).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, dp(8), 0)
            }
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(row),
                GridLayout.spec(col, 1f)
            ).apply {
                width = 0
                height = dp(40)
                setMargins(if (col == 0) 0 else gap / 2, if (row == 0) 0 else gap, if (col == 1) 0 else gap / 2, 0)
            }
            btn.layoutParams = lp
            grid.addView(btn)
        }

        addGridBtn(getString(R.string.btn_setting), 0, 0) { toggleMenu(); showEngineSettingsDialog() }
        addGridBtn(getString(R.string.btn_crosshair), 0, 1) { toggleMenu(); showCrosshairDialog() }
        addGridBtn(getString(R.string.menu_switch_mapping), 1, 0) {
            toggleMenu()
            showMappingListDialog()
        }
        addGridBtn(
            getString(if (hintsVisible) R.string.overlay_hints_on else R.string.overlay_hints_off),
            1, 1,
            bg = if (hintsVisible) 0x26D9923B.toInt() else BG_ELEVATED,
            stroke = if (hintsVisible) ACCENT_FORGE else STROKE_SUBTLE
        ) {
            toggleMenu()
            hintsVisible = !hintsVisible
            AppPreferences.setHintsVisible(this@FloatingOverlayService, targetPackage, hintsVisible)
            if (hintsVisible && AppPreferences.getOverlayOpacity(this@FloatingOverlayService, targetPackage) <= 0) {
                AppPreferences.setOverlayOpacity(this@FloatingOverlayService, targetPackage, 50)
            }
            updateHintsOverlay()
            showOverlayToast(getString(if (hintsVisible) R.string.overlay_hints_on else R.string.overlay_hints_off))
        }
        addGridBtn(getString(R.string.overlay_hide_button), 2, 0, bg = BG_SECONDARY) {
            toggleMenu()
            overlayHidden = true
            AppPreferences.setFloatingBubbleHidden(this@FloatingOverlayService, targetPackage, true)
            applyOverlayVisibility()
            showOverlayToast(getString(R.string.overlay_hidden_toast))
        }
        val exitBtn = makePillButton(
            this,
            getString(R.string.exit_app),
            bgColor = 0x1FD95C48.toInt(),
            heightDp = 40,
            radiusDp = 0,
            strokeColor = ACCENT_DANGER
        ) { stopSelf() }.apply {
            setTextColor(ACCENT_DANGER)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(2),
                GridLayout.spec(1, 1f)
            ).apply {
                width = 0
                height = dp(40)
                setMargins(gap / 2, gap, 0, 0)
            }
        }
        grid.addView(exitBtn)
        panel.addView(grid)

        val menuW = dp(272).coerceAtMost((screenWidth - dp(32)).coerceAtLeast(dp(220)))
        val params = baseOverlayParams(
            menuW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            notFocusable = true
        ).apply {
            gravity = Gravity.CENTER
            title = "AF-Menu"
        }
        menuView = panel
        addViewSafe(panel, params)
    }

    // --- Hints Overlay (separate window from Editor) ---

    private fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int = when {
        pos.sizeRatio > 0f -> (pos.sizeRatio * screenWidth).toInt().coerceIn(dp(24), 600)
        pos.size > 0 -> pos.size.coerceIn(dp(24), 600)
        else -> defaultPx
    }

    private fun ensureHudOverlay(): FrameLayout? {
        if (!inGame) return null
        val existing = hudOverlay
        if (existing != null) return existing
        val root = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
        }
        val params = baseOverlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            notFocusable = true,
            notTouchable = true
        ).apply {
            title = "AF-HUD"
        }
        hudOverlay = root
        addViewSafe(root, params)
        return root
    }

    private fun updateHintsOverlay() {
        hintsOverlay?.let { hudOverlay?.removeView(it) }
        hintsOverlay = null
        if (!inGame || editMode || !hintsVisible) return

        val opacityPct = AppPreferences.getOverlayOpacity(this, targetPackage)
        if (opacityPct <= 0) return

        val root = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
        }
        val opacity = (opacityPct / 100f).coerceIn(0f, 1.0f)
        val scale = (AppPreferences.getOverlaySize(this, targetPackage) / 25f).coerceIn(0.5f, 2.5f)
        root.alpha = opacity

        positions.forEach { pos ->
            if (pos.key == "KEY_SWITCH_MAPPING") return@forEach
            val defaultSz = if (pos.key == "KEY_WASD_JOYSTICK") dp(130) else dp(44)
            val baseSz = resolveWidgetSizePx(pos, defaultSz)
            val sz = (baseSz * scale).toInt().coerceIn(dp(20), 600)
            val kv = OverlayKeyView(this).apply {
                keyId = pos.key
                hintMode = true
                showDelete = false
                resizable = false
                keyLabel = when (pos.key) {
                    "KEY_WASD_JOYSTICK" -> "WASD"
                    "KEY_FPS_LOOK" -> "Look"
                    "KEY_HIDE_OVERLAY" -> "Hide"
                    "KEY_SWITCH_MAPPING" -> "Swap"
                    else -> EvdevKeyMapper.toShortLabel(pos.key)
                }
                if (pos.key == "KEY_WASD_JOYSTICK") {
                    wasdLabels = currentWasdLabels()
                }
            }
            val lp = FrameLayout.LayoutParams(sz, sz).apply {
                leftMargin = (AppPreferences.coordToRatioX(pos.x) * screenWidth - sz / 2f).toInt()
                topMargin = (AppPreferences.coordToRatioY(pos.y) * screenHeight - sz / 2f).toInt()
            }
            root.addView(kv, lp)
        }

        hintsOverlay = root
        ensureHudOverlay()?.addView(
            root,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    // --- Visual Keymap Editor ---

    private fun toggleEditMode(enable: Boolean, save: Boolean = true) {
        if (editMode == enable) return
        editMode = enable
        selectedWidgetTag = null
        runCatching { ShizukuServiceManager.service?.setMapperPaused(enable) }

        if (!enable) {
            hideSoftKeyboard(editorOverlay)
            dismissActiveDialog()
            removeViewSafe(editorOverlay)
            editorOverlay = null
            if (save) {
                saveSlotData()
            } else {
                loadSlotData()
            }
            if (inGame) {
                bubbleView?.visibility = if (overlayHidden) View.GONE else View.VISIBLE
                scheduleBubbleAutoTuck()
                updateHintsOverlay()
                restoreKeyboardMapping()
                runCatching {
                    ShizukuServiceManager.service?.setInputDisabled(false)
                    ShizukuServiceManager.service?.setMapperPaused(false)
                }
            }
            return
        }

        // Entering Edit Mode
        editorPaletteX = -1
        editorPaletteY = -1
        editorPaletteCollapsed = true
        updateDisplayMetrics()
        removeViewSafe(menuView); menuView = null
        removeViewSafe(hintsOverlay); hintsOverlay = null
        removeViewSafe(editorOverlay); editorOverlay = null
        editorGuideLayer = null
        removeViewSafe(macroPickerOverlay); macroPickerOverlay = null
        bubbleView?.visibility = View.GONE

        val root = FrameLayout(this).apply {
            setBackgroundColor(0x55000000)
            clipChildren = false
        }
        editorOverlay = root
        val params = baseOverlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            notFocusable = true,
            notTouchable = false
        ).apply {
            title = "AF-Editor"
        }
        addViewSafe(root, params)
        rebuildEditorViews()
        cursorIcon?.visibility = if (!overlayHidden) View.VISIBLE else View.GONE
        mainHandler.post { ensureCursorOnTop(force = true) }
    }

    private fun currentWasdLabels(): Array<String> {
        val kp = AppPreferences.keyPositionsPrefs(this)
        val u = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyUp(targetPackage, activeSlot), "KEY_W") ?: "KEY_W")
        val d = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyDown(targetPackage, activeSlot), "KEY_S") ?: "KEY_S")
        val l = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyLeft(targetPackage, activeSlot), "KEY_A") ?: "KEY_A")
        val r = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyRight(targetPackage, activeSlot), "KEY_D") ?: "KEY_D")
        return arrayOf(u, d, l, r)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun rebuildEditorViews() {
        val root = editorOverlay ?: return
        root.removeAllViews()

        // Swipe connector lines & alignment guides layer
        val lineLayer = SwipeLineOverlayView(this, positions, screenWidth, screenHeight)
        editorGuideLayer = lineLayer
        root.addView(lineLayer, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Tapping empty background deselects active key; double-tapping adds a new tap key
        root.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> true
                MotionEvent.ACTION_UP -> {
                    val now = SystemClock.uptimeMillis()
                    if ((now - lastEditorBgTapMs) <= 350L &&
                        hypot(ev.x - lastEditorBgTapX, ev.y - lastEditorBgTapY) <= dp(32)
                    ) {
                        lastEditorBgTapMs = 0L
                        val xPct = AppPreferences.ratioToPercent(ev.x / screenWidth.coerceAtLeast(1))
                        val yPct = AppPreferences.ratioToPercent(ev.y / screenHeight.coerceAtLeast(1))
                        val newPos = KeyPositionManager.KeyPosition("KEY_SPACE", xPct, yPct, dp(52))
                        positions.add(newPos)
                        val newIdx = positions.lastIndex
                        selectedWidgetTag = "pos_$newIdx"
                        rebuildEditorViews()
                        showKeyCaptureDialog(localizedContext().getString(R.string.menu_tap)) { k ->
                            newPos.key = k
                            rebuildEditorViews()
                        }
                    } else {
                        lastEditorBgTapMs = now
                        lastEditorBgTapX = ev.x
                        lastEditorBgTapY = ev.y
                        if (selectedWidgetTag != null) {
                            selectedWidgetTag = null
                            rebuildEditorViews()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        // Render mapped positions (skip legacy KEY_SWITCH_MAPPING now managed in overlay settings)
        positions.toList().forEachIndexed { idx, pos ->
            if (pos.key == "KEY_SWITCH_MAPPING") return@forEachIndexed
            val tag = "pos_$idx"
            val isSelected = (selectedWidgetTag == tag)
            val label = when (pos.key) {
                "KEY_WASD_JOYSTICK" -> "WASD"
                "KEY_FPS_LOOK" -> "Look"
                "KEY_HIDE_OVERLAY" -> "Hide\n[${EvdevKeyMapper.toShortLabel(AppPreferences.keyPositionsPrefs(this).getString(KeyPositionManager.hideOverlayKey(targetPackage, activeSlot), "").orEmpty())}]"
                "KEY_SWITCH_MAPPING" -> "Swap\n[${EvdevKeyMapper.toShortLabel(AppPreferences.getSwitchKey(this, targetPackage))}]"
                else -> {
                    val modeTag = when (pos.actionType) {
                        1 -> "\n(Hold)"
                        2 -> "\n(Swipe)"
                        3 -> "\n(Toggle)"
                        else -> ""
                    }
                    "${EvdevKeyMapper.toShortLabel(pos.key)}$modeTag"
                }
            }
            val defaultSz = if (pos.key == "KEY_WASD_JOYSTICK") dp(130) else dp(52)
            val sizePx = resolveWidgetSizePx(pos, defaultSz)
            val kv = OverlayKeyView(this).apply {
                keyId = pos.key
                keyLabel = label
                showDelete = isSelected
                isSelectedKey = isSelected
                resizable = isSelected
                if (pos.key == "KEY_WASD_JOYSTICK") {
                    wasdLabels = currentWasdLabels()
                }
            }
            val lp = FrameLayout.LayoutParams(sizePx, sizePx).apply {
                leftMargin = (AppPreferences.coordToRatioX(pos.x) * screenWidth - sizePx / 2f).toInt()
                    .coerceIn(0, (screenWidth - sizePx).coerceAtLeast(0))
                topMargin = (AppPreferences.coordToRatioY(pos.y) * screenHeight - sizePx / 2f).toInt()
                    .coerceIn(0, (screenHeight - sizePx).coerceAtLeast(0))
            }
            attachDraggableKey(
                kv, lp,
                onMove = { cx, cy ->
                    pos.x = AppPreferences.ratioToPercent(cx / screenWidth)
                    pos.y = AppPreferences.ratioToPercent(cy / screenHeight)
                    lineLayer.invalidate()
                },
                onResize = { newSize ->
                    pos.size = 0
                    pos.sizeRatio = newSize.toFloat() / screenWidth.coerceAtLeast(1)
                },
                onDelete = {
                    val removed = positions.removeAt(idx)
                    if (removed.key == "KEY_HIDE_OVERLAY") {
                        AppPreferences.keyPositionsPrefs(this).edit()
                            .putString(KeyPositionManager.hideOverlayKey(targetPackage, activeSlot), "")
                            .apply()
                        pushProfileToEngine()
                    } else if (removed.key == "KEY_SWITCH_MAPPING") {
                        AppPreferences.setSwitchKey(this, targetPackage, "")
                        pushProfileToEngine()
                    }
                    selectedWidgetTag = null
                    rebuildEditorViews()
                },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    when (pos.key) {
                        "KEY_FPS_LOOK" -> showFpsConfigDialog(pos)
                        "KEY_WASD_JOYSTICK" -> showJoystickConfigDialog(pos)
                        "KEY_HIDE_OVERLAY" -> showKeyCaptureDialog("Hide overlay key", allowLeftClick = false) { newKey ->
                            AppPreferences.keyPositionsPrefs(this).edit()
                                .putString(KeyPositionManager.hideOverlayKey(targetPackage, activeSlot), newKey)
                                .apply()
                            rebuildEditorViews()
                        }
                        "KEY_SWITCH_MAPPING" -> showKeyCaptureDialog("Switch mapping key", allowLeftClick = false) { newKey ->
                            AppPreferences.setSwitchKey(this, targetPackage, newKey)
                            rebuildEditorViews()
                        }
                        else -> showMappedKeyDialog(pos, idx)
                    }
                }
            )
            root.addView(kv, lp)

            // Secondary draggable node for SWIPE mode
            if (pos.actionType == 2) {
                if (pos.swipeEndX < 0f || pos.swipeEndY < 0f) {
                    val rx = AppPreferences.coordToRatioX(pos.x)
                    val ry = AppPreferences.coordToRatioY(pos.y)
                    pos.swipeEndX = AppPreferences.ratioToPercent((rx + 0.14f).coerceAtMost(0.95f))
                    pos.swipeEndY = AppPreferences.ratioToPercent(ry)
                }
                val endSz = dp(38)
                val endNode = OverlayKeyView(this).apply {
                    keyLabel = "END"
                    showDelete = false
                    resizable = false
                }
                val endLp = FrameLayout.LayoutParams(endSz, endSz).apply {
                    leftMargin = (AppPreferences.coordToRatioX(pos.swipeEndX) * screenWidth - endSz / 2f).toInt()
                        .coerceIn(0, (screenWidth - endSz).coerceAtLeast(0))
                    topMargin = (AppPreferences.coordToRatioY(pos.swipeEndY) * screenHeight - endSz / 2f).toInt()
                        .coerceIn(0, (screenHeight - endSz).coerceAtLeast(0))
                }
                attachDraggableKey(
                    endNode, endLp,
                    onMove = { cx, cy ->
                        pos.swipeEndX = AppPreferences.ratioToPercent(cx / screenWidth)
                        pos.swipeEndY = AppPreferences.ratioToPercent(cy / screenHeight)
                        lineLayer.invalidate()
                    },
                    onResize = {},
                    onDelete = {},
                    onTap = {}
                )
                root.addView(endNode, endLp)
            }
        }

        autoTaps.toList().forEachIndexed { idx, at ->
            val tag = "at_$idx"
            addSpecialWidget(
                root, tag, "Auto tap\n[${EvdevKeyMapper.toShortLabel(at.key)}]", at.x, at.y,
                onMove = { cx, cy ->
                    at.x = AppPreferences.ratioToPercent(cx / screenWidth)
                    at.y = AppPreferences.ratioToPercent(cy / screenHeight)
                },
                onDelete = { autoTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = { selectedWidgetTag = tag; rebuildEditorViews(); showAutoTapDialog(at, idx) }
            )
        }
        macros.toList().forEachIndexed { idx, m ->
            val tag = "macro_$idx"
            addSpecialWidget(
                root, tag, "Macro\n[${EvdevKeyMapper.toShortLabel(m.key)}]", m.x, m.y,
                onMove = { cx, cy ->
                    m.x = AppPreferences.ratioToPercent(cx / screenWidth)
                    m.y = AppPreferences.ratioToPercent(cy / screenHeight)
                },
                onDelete = { macros.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = { selectedWidgetTag = tag; rebuildEditorViews(); showMacroEditorDialog(m, idx) }
            )
        }
        radials.toList().forEachIndexed { idx, r ->
            val tag = "radial_$idx"
            addSpecialWidget(
                root, tag, "Radial\n[${EvdevKeyMapper.toShortLabel(r.key)}]", r.x, r.y,
                onMove = { cx, cy ->
                    r.x = AppPreferences.ratioToPercent(cx / screenWidth)
                    r.y = AppPreferences.ratioToPercent(cy / screenHeight)
                },
                onDelete = { radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    showDelayEntryDialog("Radial", r.key, r.delay,
                        onSave = { k, d -> r.key = k; r.delay = d; rebuildEditorViews() },
                        onDelete = { radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
            )
        }
        releaseTaps.toList().forEachIndexed { idx, rt ->
            val tag = "rt_$idx"
            addSpecialWidget(
                root, tag, "Release tap\n[${EvdevKeyMapper.toShortLabel(rt.key)}]", rt.x, rt.y,
                onMove = { cx, cy ->
                    rt.x = AppPreferences.ratioToPercent(cx / screenWidth)
                    rt.y = AppPreferences.ratioToPercent(cy / screenHeight)
                },
                onDelete = { releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    showDelayEntryDialog("Release tap", rt.key, rt.ms,
                        onSave = { k, d -> rt.key = k; rt.ms = d; rebuildEditorViews() },
                        onDelete = { releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
            )
        }

        // Draggable, collapsible, localized floating key palette window (2-column descriptive cards)
        val loc = localizedContext()
        val paletteW = dp(296).coerceAtMost((screenWidth - dp(24)).coerceAtLeast(dp(220)))
        val palette = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            elevation = 0f
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        // Compute initial/clamped position
        val initX = if (editorPaletteX >= 0) {
            editorPaletteX.coerceIn(0, (screenWidth - paletteW).coerceAtLeast(0))
        } else {
            ((screenWidth - paletteW) / 2).coerceAtLeast(0)
        }
        val initY = if (editorPaletteY >= 0) {
            editorPaletteY.coerceIn(0, (screenHeight - dp(96)).coerceAtLeast(0))
        } else {
            dp(12)
        }
        val paletteLp = FrameLayout.LayoutParams(
            paletteW,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = initX
            topMargin = initY
        }

        // Draggable header bar: grip + localized title on left, collapse button on right
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            )
        }
        val dragHandle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            contentDescription = loc.getString(R.string.palette_title)
            addView(ToolIconView(this@FloatingOverlayService, "grip", TEXT_MUTED).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
            })
            addView(TextView(this@FloatingOverlayService).apply {
                text = loc.getString(R.string.palette_title)
                setTextColor(TEXT_PRIMARY)
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        var dragDownX = 0f; var dragDownY = 0f; var dragStartL = 0; var dragStartT = 0
        dragHandle.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragDownX = ev.rawX; dragDownY = ev.rawY
                    dragStartL = paletteLp.leftMargin; dragStartT = paletteLp.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxL = (screenWidth - palette.width.coerceAtLeast(paletteW)).coerceAtLeast(0)
                    val maxT = (screenHeight - palette.height.coerceAtLeast(dp(80))).coerceAtLeast(0)
                    paletteLp.leftMargin = (dragStartL + (ev.rawX - dragDownX).toInt()).coerceIn(0, maxL)
                    paletteLp.topMargin = (dragStartT + (ev.rawY - dragDownY).toInt()).coerceIn(0, maxT)
                    editorPaletteX = paletteLp.leftMargin
                    editorPaletteY = paletteLp.topMargin
                    palette.layoutParams = paletteLp
                    true
                }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }
        val activeSlotName = AppPreferences.getSlotName(this, targetPackage, activeSlot)
        val switchMapBtn = TextView(this).apply {
            text = activeSlotName
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ACCENT_PRIMARY)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            setPadding(dp(8), 0, dp(8), 0)
            contentDescription = loc.getString(R.string.menu_switch_mapping)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                marginEnd = dp(6)
            }
            maxWidth = dp(116)
            setOnClickListener { showMappingListDialog() }
        }
        val collapseBtn = ImageView(this).apply {
            setImageResource(if (editorPaletteCollapsed) R.drawable.ic_af_plus else R.drawable.ic_af_minus)
            setColorFilter(TEXT_PRIMARY)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = if (editorPaletteCollapsed) loc.getString(R.string.expand_tabs) else loc.getString(R.string.collapse_tabs)
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                editorPaletteCollapsed = !editorPaletteCollapsed
                rebuildEditorViews()
            }
        }
        header.addView(dragHandle)
        header.addView(switchMapBtn)
        header.addView(collapseBtn)
        palette.addView(header)

        // Collapsible 2-column descriptive card grid wrapped in height-capped ScrollView
        if (!editorPaletteCollapsed) {
            val maxGridH = (screenHeight * 0.56f).toInt().coerceAtLeast(dp(180))
            val gridScroll = object : ScrollView(this) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val cappedSpec = MeasureSpec.makeMeasureSpec(maxGridH, MeasureSpec.AT_MOST)
                    super.onMeasure(widthMeasureSpec, cappedSpec)
                }
            }.apply {
                isVerticalScrollBarEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val grid = GridLayout(this).apply {
                columnCount = 2
                useDefaultMargins = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val gap = dp(8)
            fun addTile(
                iconKind: String,
                titleRes: Int,
                descRes: Int,
                @Suppress("UNUSED_PARAMETER") accentColor: Int,
                row: Int,
                col: Int,
                colSpan: Int = 1,
                onClick: () -> Unit
            ) {
                val titleText = loc.getString(titleRes)
                val descText = loc.getString(descRes)
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    contentDescription = "$titleText — $descText"
                    background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    addView(ToolIconView(this@FloatingOverlayService, iconKind, TEXT_PRIMARY).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
                    })
                    addView(LinearLayout(this@FloatingOverlayService).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(this@FloatingOverlayService).apply {
                            text = titleText
                            textSize = 12f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(TEXT_PRIMARY)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            includeFontPadding = false
                        })
                        addView(TextView(this@FloatingOverlayService).apply {
                            text = descText
                            textSize = 11f
                            setTextColor(TEXT_MUTED)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            includeFontPadding = false
                        })
                    })
                    setOnClickListener { onClick() }
                }
                tile.layoutParams = GridLayout.LayoutParams(
                    GridLayout.spec(row),
                    GridLayout.spec(col, colSpan, colSpan.toFloat())
                ).apply {
                    width = 0
                    height = dp(52)
                    setMargins(
                        if (col == 0) 0 else gap / 2,
                        if (row == 0) 0 else gap,
                        if (col + colSpan >= 2) 0 else gap / 2,
                        0
                    )
                }
                grid.addView(tile)
            }

            addTile("tap", R.string.menu_tap, R.string.palette_desc_tap, Color.WHITE, 0, 0) {
                positions.add(KeyPositionManager.KeyPosition("KEY_SPACE", 50f, 50f, dp(52)))
                selectedWidgetTag = "pos_${positions.lastIndex}"
                rebuildEditorViews()
            }
            addTile("wasd", R.string.menu_wasd, R.string.palette_desc_wasd, 0xFF4CAF50.toInt(), 0, 1) {
                val existingIdx = positions.indexOfFirst { it.key == "KEY_WASD_JOYSTICK" }
                if (existingIdx < 0) {
                    positions.add(KeyPositionManager.KeyPosition("KEY_WASD_JOYSTICK", 20f, 72f, dp(130)))
                    selectedWidgetTag = "pos_${positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            addTile("fps", R.string.menu_fps_view, R.string.palette_desc_fps, 0xFFFF9800.toInt(), 1, 0) {
                val existingIdx = positions.indexOfFirst { it.key == "KEY_FPS_LOOK" }
                if (existingIdx < 0) {
                    positions.add(KeyPositionManager.KeyPosition("KEY_FPS_LOOK", 72f, 50f, dp(56)))
                    selectedWidgetTag = "pos_${positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            addTile("auto", R.string.menu_auto_tap, R.string.palette_desc_auto, 0xFF2196F3.toInt(), 1, 1) {
                autoTaps.add(KeyPositionManager.AutoTapEntry("KEY_E", 10, 60f, 60f, false))
                selectedWidgetTag = "at_${autoTaps.lastIndex}"
                rebuildEditorViews()
            }
            addTile("macro", R.string.menu_macro, R.string.palette_desc_macro, 0xFFEF5350.toInt(), 2, 0) {
                val entry = KeyPositionManager.MacroEntry("KEY_Q", "", 45f, 40f)
                macros.add(entry)
                val newIdx = macros.lastIndex
                selectedWidgetTag = "macro_$newIdx"
                rebuildEditorViews()
                showMacroEditorDialog(entry, newIdx)
            }
            addTile("radial", R.string.menu_radial, R.string.palette_desc_radial, 0xFF94A3B8.toInt(), 2, 1) {
                radials.add(KeyPositionManager.RadialEntry("KEY_R", 100, 80f, 70f))
                selectedWidgetTag = "radial_${radials.lastIndex}"
                rebuildEditorViews()
            }
            addTile("release", R.string.menu_release_tap, R.string.palette_desc_release, 0xFF00BCD4.toInt(), 3, 0) {
                releaseTaps.add(KeyPositionManager.ReleaseTapEntry("KEY_F", 100, 55f, 65f))
                selectedWidgetTag = "rt_${releaseTaps.lastIndex}"
                rebuildEditorViews()
            }
            addTile("hide", R.string.menu_hide_overlay, R.string.palette_desc_hide, 0xFFBA68C8.toInt(), 3, 1) {
                val existingIdx = positions.indexOfFirst { it.key == "KEY_HIDE_OVERLAY" }
                if (existingIdx < 0) {
                    positions.add(KeyPositionManager.KeyPosition("KEY_HIDE_OVERLAY", 25f, 25f, dp(52)))
                    selectedWidgetTag = "pos_${positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            gridScroll.addView(grid)
            palette.addView(gridScroll)
        }

        // Pinned footer: Cancel & Save
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        footer.addView(
            makePillButton(this, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
                toggleEditMode(false, save = false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
            }
        )
        footer.addView(
            makePillButton(this, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
                toggleEditMode(false, save = true)
            }.apply {
                setTextColor(ACCENT_INK)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
            }
        )
        palette.addView(footer)

        root.addView(palette, paletteLp)
    }

    private fun addSpecialWidget(
        root: FrameLayout,
        tag: String,
        label: String,
        coordX: Float,
        coordY: Float,
        onMove: (Float, Float) -> Unit,
        onDelete: () -> Unit,
        onTap: () -> Unit
    ) {
        val sz = dp(60)
        val isSelected = (selectedWidgetTag == tag)
        val kv = OverlayKeyView(this).apply {
            keyLabel = label
            showDelete = isSelected
            isSelectedKey = isSelected
            resizable = false
        }
        val lp = FrameLayout.LayoutParams(sz, sz).apply {
            leftMargin = (AppPreferences.coordToRatioX(coordX) * screenWidth - sz / 2f).toInt()
                .coerceIn(0, (screenWidth - sz).coerceAtLeast(0))
            topMargin = (AppPreferences.coordToRatioY(coordY) * screenHeight - sz / 2f).toInt()
                .coerceIn(0, (screenHeight - sz).coerceAtLeast(0))
        }
        attachDraggableKey(kv, lp, onMove = onMove, onResize = {}, onDelete = onDelete, onTap = onTap)
        root.addView(kv, lp)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDraggableKey(
        view: OverlayKeyView,
        lp: FrameLayout.LayoutParams,
        onMove: (Float, Float) -> Unit,
        onResize: (Int) -> Unit,
        onDelete: () -> Unit,
        onTap: () -> Unit
    ) {
        var downX = 0f; var downY = 0f; var startL = 0; var startT = 0; var startW = 0
        var resizing = false; var moved = false; var downInDelete = false
        val disarmDeleteRunnable = Runnable { view.deleteArmed = false }
        view.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downInDelete = view.isInDeleteBadge(ev.x, ev.y)
                    resizing = !downInDelete && view.isInResizeCorner(ev.x, ev.y)
                    downX = ev.rawX; downY = ev.rawY
                    startL = lp.leftMargin; startT = lp.topMargin; startW = lp.width
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) {
                        moved = true
                        if (downInDelete) {
                            downInDelete = false
                            mainHandler.removeCallbacks(disarmDeleteRunnable)
                            view.deleteArmed = false
                        }
                    }
                    if (downInDelete) return@setOnTouchListener true
                    if (resizing) {
                        val nw = (startW + maxOf(dx, dy)).coerceIn(dp(32), 600)
                        lp.width = nw; lp.height = nw
                        view.layoutParams = lp
                        onResize(nw)
                    } else {
                        val rawLeft = (startL + dx).coerceIn(0, (screenWidth - lp.width).coerceAtLeast(0))
                        val rawTop = (startT + dy).coerceIn(0, (screenHeight - lp.height).coerceAtLeast(0))
                        var cx = rawLeft + lp.width / 2f
                        var cy = rawTop + lp.height / 2f
                        val snapThresh = dp(8).toFloat()
                        var snapX: Float? = null
                        var snapY: Float? = null
                        var bestDistX = snapThresh + 1f
                        var bestDistY = snapThresh + 1f

                        fun testCandidateX(candX: Float) {
                            val d = abs(cx - candX)
                            if (d <= snapThresh && d < bestDistX) {
                                bestDistX = d
                                snapX = candX
                            }
                        }
                        fun testCandidateY(candY: Float) {
                            val d = abs(cy - candY)
                            if (d <= snapThresh && d < bestDistY) {
                                bestDistY = d
                                snapY = candY
                            }
                        }

                        // Screen center guides
                        testCandidateX(screenWidth / 2f)
                        testCandidateY(screenHeight / 2f)

                        // Sibling widget center guides
                        editorOverlay?.let { container ->
                            for (i in 0 until container.childCount) {
                                val child = container.getChildAt(i)
                                if (child is OverlayKeyView && child !== view && child.width > 0 && child.height > 0) {
                                    testCandidateX(child.left + child.width / 2f)
                                    testCandidateY(child.top + child.height / 2f)
                                }
                            }
                        }

                        snapX?.let { cx = it }
                        snapY?.let { cy = it }
                        lp.leftMargin = (cx - lp.width / 2f).toInt().coerceIn(0, (screenWidth - lp.width).coerceAtLeast(0))
                        lp.topMargin = (cy - lp.height / 2f).toInt().coerceIn(0, (screenHeight - lp.height).coerceAtLeast(0))
                        view.layoutParams = lp
                        editorGuideLayer?.let { gl ->
                            gl.guideX = snapX
                            gl.guideY = snapY
                            gl.invalidate()
                        }
                        onMove(lp.leftMargin + lp.width / 2f, lp.topMargin + lp.height / 2f)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    editorGuideLayer?.let { gl ->
                        if (gl.guideX != null || gl.guideY != null) {
                            gl.guideX = null
                            gl.guideY = null
                            gl.invalidate()
                        }
                    }
                    if (downInDelete) {
                        downInDelete = false
                        if (!moved && view.isInDeleteBadge(ev.x, ev.y)) {
                            if (view.deleteArmed) {
                                mainHandler.removeCallbacks(disarmDeleteRunnable)
                                view.deleteArmed = false
                                onDelete()
                            } else {
                                view.deleteArmed = true
                                mainHandler.removeCallbacks(disarmDeleteRunnable)
                                mainHandler.postDelayed(disarmDeleteRunnable, 2500L)
                            }
                        }
                        return@setOnTouchListener true
                    }
                    if (!moved && !resizing) onTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    editorGuideLayer?.let { gl ->
                        if (gl.guideX != null || gl.guideY != null) {
                            gl.guideX = null
                            gl.guideY = null
                            gl.invalidate()
                        }
                    }
                    downInDelete = false
                    true
                }
                else -> false
            }
        }
    }

    // --- Dialogs ---

    private fun showMappingListDialog() {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Borderless typographic header with bottom hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            )
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_switch_mapping)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(
            View(ctx).apply {
                setBackgroundColor(STROKE_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply { bottomMargin = dp(12) }
            }
        )

        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        val count = AppPreferences.getSlotCount(this, targetPackage)
        for (slot in 1..count) {
            val slotName = AppPreferences.getSlotName(this, targetPackage, slot)
            val isActive = (slot == activeSlot)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val selectBtn = makePillButton(
                ctx,
                "$slot. $slotName",
                if (isActive) 0x26D9923B.toInt() else BG_ELEVATED,
                heightDp = 44,
                radiusDp = 0,
                strokeColor = if (isActive) ACCENT_FORGE else STROKE_SUBTLE
            ) {
                dismissActiveDialog()
                switchSlot(slot)
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(if (isActive) TEXT_PRIMARY else TEXT_MUTED)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            }
            row.addView(selectBtn)
            val slotHotkey = AppPreferences.getSlotSwitchKey(this, targetPackage, slot)
            val hasHotkey = slotHotkey.isNotEmpty()
            val hotkeyBtn = TextView(ctx).apply {
                text = if (hasHotkey) {
                    EvdevKeyMapper.toShortLabel(slotHotkey)
                } else {
                    loc.getString(R.string.mapping_hotkey_unset)
                }
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (hasHotkey) ACCENT_PRIMARY else TEXT_MUTED)
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                setPadding(dp(8), 0, dp(8), 0)
                minWidth = dp(56)
                contentDescription = loc.getString(R.string.mapping_hotkey_title, slotName)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(44)
                ).apply {
                    leftMargin = dp(8)
                }
                setOnClickListener {
                    val onClearAction: (() -> Unit)? = if (hasHotkey) {
                        {
                            AppPreferences.setSlotSwitchKey(this@FloatingOverlayService, targetPackage, slot, "")
                            pushProfileToEngine()
                            showOverlayToast(loc.getString(R.string.mapping_hotkey_cleared, slotName))
                            showMappingListDialog()
                        }
                    } else null
                    showKeyCaptureDialog(
                        title = loc.getString(R.string.mapping_hotkey_title, slotName),
                        allowLeftClick = false,
                        onClear = onClearAction
                    ) { newKey ->
                        AppPreferences.setSlotSwitchKey(this@FloatingOverlayService, targetPackage, slot, newKey)
                        pushProfileToEngine()
                        showMappingListDialog()
                    }
                }
                setOnLongClickListener {
                    if (hasHotkey) {
                        AppPreferences.setSlotSwitchKey(this@FloatingOverlayService, targetPackage, slot, "")
                        pushProfileToEngine()
                        showOverlayToast(loc.getString(R.string.mapping_hotkey_cleared, slotName))
                        showMappingListDialog()
                    }
                    true
                }
            }
            row.addView(hotkeyBtn)
            val renameBtn = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_af_edit)
                setColorFilter(TEXT_MUTED)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                contentDescription = loc.getString(R.string.mapping_rename)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                    leftMargin = dp(8)
                }
                setOnClickListener {
                    val input = makeStyledInput(ctx, slotName, loc.getString(R.string.mapping_name_hint)).apply {
                        maxLines = 1
                        isSingleLine = true
                    }
                    val container = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(4))
                        addView(input)
                    }
                    val renameDlg = AlertDialog.Builder(ctx)
                        .setTitle(loc.getString(R.string.mapping_rename))
                        .setView(container)
                        .setPositiveButton(loc.getString(R.string.save)) { _, _ ->
                            val newName = input.text.toString().trim()
                            if (newName.isNotEmpty()) {
                                AppPreferences.setSlotName(this@FloatingOverlayService, targetPackage, slot, newName)
                                if (slot == activeSlot) {
                                    pushProfileToEngine()
                                    setupHudStatusOverlay()
                                }
                                showOverlayToast(loc.getString(R.string.mapping_renamed, newName))
                            }
                            showMappingListDialog()
                        }
                        .setNegativeButton(loc.getString(R.string.cancel)) { _, _ ->
                            showMappingListDialog()
                        }
                        .create()
                    showManagedDialog(renameDlg)
                }
            }
            row.addView(renameBtn)
            if (count > 1) {
                val deleteBtn = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_af_trash)
                    setColorFilter(ACCENT_DANGER)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = makeCardBg(0x1FD95C48.toInt(), 0, 0x4DD95C48.toInt(), 1)
                    contentDescription = loc.getString(R.string.remove)
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                        leftMargin = dp(8)
                    }
                    setOnClickListener {
                        val confirmDlg = AlertDialog.Builder(ctx)
                            .setTitle(loc.getString(R.string.remove))
                            .setMessage(loc.getString(R.string.mapping_delete_confirm, slotName))
                            .setPositiveButton(loc.getString(R.string.remove)) { _, _ ->
                                AppPreferences.deleteSlot(this@FloatingOverlayService, targetPackage, slot)
                                activeSlot = AppPreferences.getActiveSlot(this@FloatingOverlayService, targetPackage)
                                loadSlotData()
                                pushProfileToEngine()
                                if (editMode) {
                                    selectedWidgetTag = null
                                    rebuildEditorViews()
                                } else {
                                    updateHintsOverlay()
                                }
                                setupHudStatusOverlay()
                                showOverlayToast(loc.getString(R.string.mapping_deleted, slotName))
                                showMappingListDialog()
                            }
                            .setNegativeButton(loc.getString(R.string.cancel)) { _, _ ->
                                showMappingListDialog()
                            }
                            .create()
                        showManagedDialog(confirmDlg)
                    }
                }
                row.addView(deleteBtn)
            }
            layout.addView(row)
        }
        if (count < AppPreferences.MAX_MAPPING_SLOTS) {
            layout.addView(
                View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(1)
                    ).apply { topMargin = dp(4); bottomMargin = dp(12) }
                }
            )
            val actionRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val addBtn = makePillButton(
                ctx,
                loc.getString(R.string.mapping_new),
                ACCENT_PRIMARY,
                heightDp = 40,
                radiusDp = 0
            ) {
                val newSlot = AppPreferences.createSlot(this@FloatingOverlayService, targetPackage)
                if (newSlot != null) {
                    switchSlot(newSlot)
                    showMappingListDialog()
                } else {
                    showOverlayToast(loc.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS))
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                    rightMargin = dp(4)
                }
            }
            val dupBtn = makePillButton(
                ctx,
                loc.getString(R.string.mapping_duplicate),
                BG_ELEVATED,
                heightDp = 40,
                radiusDp = 0
            ) {
                val dupSlot = AppPreferences.duplicateSlot(this@FloatingOverlayService, targetPackage, activeSlot)
                if (dupSlot == null) {
                    showOverlayToast(loc.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS))
                } else {
                    switchSlot(dupSlot)
                    val dupName = AppPreferences.getSlotName(this@FloatingOverlayService, targetPackage, dupSlot)
                    showOverlayToast(loc.getString(R.string.mapping_duplicated, dupName))
                    showMappingListDialog()
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                    leftMargin = dp(4)
                }
            }
            actionRow.addView(addBtn)
            actionRow.addView(dupBtn)
            layout.addView(actionRow)
        }
        scroll.addView(layout)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        showManagedDialog(dlg)
    }

    /**
     * Safe 2-tap delete control placed in widget dialog headers (away from Save/Cancel).
     * First tap arms a 3-second danger confirmation state ("Delete?" / "Xóa?"); second tap deletes.
     */
    private fun makeSafeHeaderDeleteButton(
        ctx: Context,
        loc: Context,
        onConfirmedDelete: () -> Unit
    ): View {
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var armed = false
        val container = FrameLayout(ctx).apply {
            isClickable = true
            isFocusable = true
            contentDescription = loc.getString(R.string.remove)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(32)
            ).apply { marginStart = dp(8) }
        }
        val icon = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_trash)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
        }
        val confirmTv = TextView(ctx).apply {
            text = loc.getString(R.string.widget_confirm_delete)
            setTextColor(ACCENT_DANGER)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D95C48.toInt(), 0, ACCENT_DANGER, 1)
            setPadding(dp(10), 0, dp(10), 0)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                dp(32),
                Gravity.CENTER
            )
        }
        container.addView(icon)
        container.addView(confirmTv)

        val resetRunnable = Runnable {
            armed = false
            icon.visibility = View.VISIBLE
            confirmTv.visibility = View.GONE
        }
        container.setOnClickListener {
            if (!armed) {
                armed = true
                icon.visibility = View.GONE
                confirmTv.visibility = View.VISIBLE
                mainHandler.removeCallbacks(resetRunnable)
                mainHandler.postDelayed(resetRunnable, 3000L)
            } else {
                mainHandler.removeCallbacks(resetRunnable)
                onConfirmedDelete()
            }
        }
        return container
    }

    private fun showMappedKeyDialog(pos: KeyPositionManager.KeyPosition, idx: Int) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = pos.key
        var chosenSize = resolveWidgetSizePx(pos, dp(52)).coerceIn(dp(28), 300)
        var selectedActionType = pos.actionType.coerceIn(0, 3)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Borderless header + safe 2-tap Delete + Close + 1dp hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_tap)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            if (idx in positions.indices) positions.removeAt(idx)
            selectedWidgetTag = null
            dlg.dismiss()
            rebuildEditorViews()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(12) }
        })

        // Key binding row
        val keyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(10) }
        }
        keyRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_key_binding)
            setTextColor(TEXT_PRIMARY)
            textSize = 13f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val keyCap = TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(chosenKey)
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(84)
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener {
                showKeyCaptureDialog(loc.getString(R.string.widget_key_binding)) { k ->
                    chosenKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        }
        keyRow.addView(keyCap)
        root.addView(keyRow)

        // Action mode segmented bar
        root.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_action_mode)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(4) }
        })
        val modeStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(12) }
        }
        val modeLabels = listOf("Tap", "Hold", "Swipe", "Toggle")
        val modeBtns = mutableListOf<TextView>()
        fun refreshModes() {
            modeBtns.forEachIndexed { i, tv ->
                val active = i == selectedActionType
                tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
        }
        modeLabels.forEachIndexed { mIdx, label ->
            if (mIdx > 0) {
                modeStrip.addView(View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    selectedActionType = mIdx
                    refreshModes()
                }
            }
            modeBtns.add(tv)
            modeStrip.addView(tv)
        }
        refreshModes()
        root.addView(modeStrip)

        // Size slider row
        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_size_label)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(sizeValTv)
        })
        root.addView(SeekBar(ctx).apply {
            max = (300 - dp(28)).coerceAtLeast(1)
            progress = (chosenSize - dp(28)).coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(28) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        // Footer: Cancel | Save
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            pos.key = chosenKey
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / screenWidth.coerceAtLeast(1)
            pos.actionType = selectedActionType
            if (pos.actionType == 2 && (pos.swipeEndX < 0f || pos.swipeEndY < 0f)) {
                val rx = AppPreferences.coordToRatioX(pos.x)
                val ry = AppPreferences.coordToRatioY(pos.y)
                pos.swipeEndX = AppPreferences.ratioToPercent((rx + 0.14f).coerceAtMost(0.95f))
                pos.swipeEndY = AppPreferences.ratioToPercent(ry)
            }
            dlg.dismiss()
            rebuildEditorViews()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }

    private fun showKeyCaptureDialog(
        title: String,
        allowLeftClick: Boolean = true,
        onClear: (() -> Unit)? = null,
        onCaptured: (String) -> Unit
    ) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val svc = ShizukuServiceManager.service
        runCatching { svc?.beginRawKeyCapture() }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var completed = false
        fun cancelCapture() {
            completed = true
            runCatching { svc?.cancelRawKeyCapture() }
            dlg.dismiss()
        }

        // Borderless typographic header + close icon + 1dp hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = title
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { cancelCapture() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val container = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tv = TextView(ctx).apply {
            text = loc.getString(R.string.press_any_key)
            setTextColor(TEXT_SECONDARY)
            textSize = 13f
            gravity = Gravity.CENTER
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        container.addView(tv)

        val grid = GridLayout(ctx).apply {
            columnCount = 4
            useDefaultMargins = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(grid)
        scroll.addView(container)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        if (onClear != null) {
            footer.addView(makePillButton(ctx, loc.getString(R.string.remove), BG_ELEVATED, heightDp = 40, radiusDp = 0, strokeColor = ACCENT_DANGER) {
                completed = true
                runCatching { svc?.cancelRawKeyCapture() }
                dlg.dismiss()
                onClear()
            }.apply {
                setTextColor(ACCENT_DANGER)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
            })
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            cancelCapture()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                if (onClear != null) marginStart = dp(4)
            }
        })
        root.addView(footer)

        fun finishWith(key: String) {
            if (completed) return
            completed = true
            runCatching { svc?.cancelRawKeyCapture() }
            dlg.dismiss()
            onCaptured(key)
        }

        EvdevKeyMapper.EDITOR_PICKER_KEYS.forEach { (label, keyName) ->
            grid.addView(Button(ctx).apply {
                text = label
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                isAllCaps = false
                includeFontPadding = false
                setTextColor(TEXT_PRIMARY)
                stateListAnimator = null
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                layoutParams = GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f)
                ).apply {
                    width = 0
                    height = dp(40)
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
                setPadding(0, 0, 0, 0)
                setOnClickListener { finishWith(keyName) }
            })
        }

        dlg.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                val mapped = EvdevKeyMapper.androidKeyCodeToKeyName(keyCode)
                if (mapped != null) {
                    finishWith(mapped)
                    return@setOnKeyListener true
                }
            }
            false
        }

        val pollCapture = object : Runnable {
            override fun run() {
                if (completed || !dlg.isShowing) return
                val captured = runCatching { svc?.takeCapturedRawKey() }.getOrNull()
                if (!captured.isNullOrEmpty()) {
                    if (!allowLeftClick && EvdevKeyMapper.normalize(captured) == "BTN_LEFT") {
                        runCatching { svc?.beginRawKeyCapture() }
                        mainHandler.postDelayed(this, 80L)
                        return
                    }
                    finishWith(captured)
                } else {
                    mainHandler.postDelayed(this, 80L)
                }
            }
        }
        dismissKeyCaptureDialog()
        dlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dlg.setOnDismissListener {
            if (keyCaptureDialog === dlg) keyCaptureDialog = null
            if (!completed) {
                completed = true
                runCatching { svc?.cancelRawKeyCapture() }
            }
        }
        keyCaptureDialog = dlg
        dlg.show()
        mainHandler.post { ensureCursorOnTop(force = true) }
        mainHandler.postDelayed({
            if (keyCaptureDialog === dlg) ensureCursorOnTop(force = true)
        }, 80L)
        mainHandler.postDelayed(pollCapture, 80L)
    }

    private fun showFpsConfigDialog(pos: KeyPositionManager.KeyPosition) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val kp = AppPreferences.keyPositionsPrefs(this)
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val decimalType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

        var triggerKey = kp.getString(KeyPositionManager.fpsTriggerKey(targetPackage, activeSlot), "KEY_RIGHT_MOUSE") ?: "KEY_RIGHT_MOUSE"
        var chosenSize = resolveWidgetSizePx(pos, dp(56)).coerceIn(dp(32), 240)
        var invX = kp.getBoolean(KeyPositionManager.slotKey(targetPackage, "fps_invert_x", activeSlot), false)
        var invY = kp.getBoolean(KeyPositionManager.slotKey(targetPackage, "fps_invert_y", activeSlot), false)
        var adsEnabled = kp.getBoolean(KeyPositionManager.slotKey(targetPackage, "fps_ads_enabled", activeSlot), false)
        var adsKey = kp.getString(KeyPositionManager.slotKey(targetPackage, "fps_ads_key", activeSlot), "BTN_RIGHT") ?: "BTN_RIGHT"
        var adsMode = kp.getInt(KeyPositionManager.slotKey(targetPackage, "fps_ads_mode", activeSlot), 0).coerceIn(0, 2)
        var resXOn = !kp.getBoolean(KeyPositionManager.fpsResistanceOffKey(targetPackage, activeSlot), false)
        var resYOn = !kp.getBoolean(KeyPositionManager.fpsResistanceOffYKey(targetPackage, activeSlot), true)
        var idleRecenter = kp.getBoolean(KeyPositionManager.slotKey(targetPackage, "fps_idle_recenter", activeSlot), false)
        val initialIdleMs = kp.getInt(KeyPositionManager.slotKey(targetPackage, "fps_idle_recenter_ms", activeSlot), 120).coerceIn(50, 5000)
        var fireYEnabled = kp.getBoolean(KeyPositionManager.slotKey(targetPackage, "fps_fire_y_enabled", activeSlot), false)
        var fpsOnlyCrosshair = AppPreferences.getFpsOnlyCrosshair(this, targetPackage)
        var edgeMode = kp.getInt(KeyPositionManager.fpsEdgeResetModeKey(targetPackage, activeSlot), 0).coerceIn(0, 2)
        var restoreMode = kp.getInt(KeyPositionManager.fpsCursorRestoreModeKey(targetPackage, activeSlot), 0).coerceIn(0, 1)
        var applyAllMappings = false

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun makeSegmentedBar(labels: List<String>, initialIdx: Int, heightDp: Int = 36, onSelected: (Int) -> Unit): LinearLayout {
            var selected = initialIdx.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
            val strip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp))
                    .apply { topMargin = dp(4); bottomMargin = dp(4) }
            }
            val btns = mutableListOf<TextView>()
            fun refresh() {
                btns.forEachIndexed { i, tv ->
                    val active = i == selected
                    tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                    tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
                }
            }
            labels.forEachIndexed { idx, label ->
                if (idx > 0) {
                    strip.addView(View(ctx).apply {
                        setBackgroundColor(STROKE_SUBTLE)
                        layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                    })
                }
                val tv = TextView(ctx).apply {
                    text = label
                    textSize = 12f
                    typeface = mediumType
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(4), 0, dp(4), 0)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener {
                        selected = idx
                        refresh()
                        onSelected(idx)
                    }
                }
                btns.add(tv)
                strip.addView(tv)
            }
            refresh()
            return strip
        }

        val tabAim = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabResistance = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabBehavior = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabs = listOf(tabAim, tabResistance, tabBehavior)

        // Borderless typographic header + inline 3-tab selector + close button + 1dp hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_fps_view)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_tab_aim),
                    loc.getString(R.string.fps_tab_resistance),
                    loc.getString(R.string.fps_tab_behavior)
                ),
                0,
                heightDp = 32
            ) { idx ->
                tabs.forEachIndexed { i, v -> v.visibility = if (i == idx) View.VISIBLE else View.GONE }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
            }
        )
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            positions.remove(pos)
            selectedWidgetTag = null
            dlg.dismiss()
            rebuildEditorViews()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        // === TAB 1: AIM (Trigger, Size, Sensitivity, Invert, ADS, Dual-State Fire Y) ===
        val triggerSizeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
        }
        triggerSizeRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_trigger_label)
            setTextColor(TEXT_PRIMARY)
            textSize = 13f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(8) }
        })
        val triggerKeyCap = TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(triggerKey)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(76)
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(ACCENT_PRIMARY)
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                .apply { marginEnd = dp(12) }
            setOnClickListener {
                showKeyCaptureDialog(loc.getString(R.string.fps_trigger_key_title)) { k ->
                    triggerKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        }
        triggerSizeRow.addView(triggerKeyCap)
        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(4) }
        }
        val seekSize = SeekBar(ctx).apply {
            max = (240 - dp(32)).coerceAtLeast(1)
            progress = (chosenSize - dp(32)).coerceIn(0, max)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(32) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        triggerSizeRow.addView(seekSize)
        triggerSizeRow.addView(sizeValTv)
        tabAim.addView(triggerSizeRow)

        val etX = makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.fpsSensXKey(targetPackage, activeSlot), 1.0f).toString(),
            "Sens X",
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        val etY = makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.fpsSensYKey(targetPackage, activeSlot), 1.0f).toString(),
            "Sens Y",
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        tabAim.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                addView(TextView(ctx).apply { text = "Sens X"; textSize = 12f; setTextColor(TEXT_MUTED) })
                addView(etX)
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
                addView(TextView(ctx).apply { text = "Sens Y"; textSize = 12f; setTextColor(TEXT_MUTED) })
                addView(etY)
            })
        })

        val invertStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { topMargin = dp(8); bottomMargin = dp(4) }
        }
        fun makeInvertToggle(label: String, getVal: () -> Boolean, onToggle: () -> Unit): TextView {
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
            fun refresh() {
                val active = getVal()
                tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
            tv.setOnClickListener { onToggle(); refresh() }
            refresh()
            return tv
        }
        invertStrip.addView(makeInvertToggle(loc.getString(R.string.fps_invert_x), { invX }) { invX = !invX })
        invertStrip.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        invertStrip.addView(makeInvertToggle(loc.getString(R.string.fps_invert_y), { invY }) { invY = !invY })
        tabAim.addView(invertStrip)

        // Collapsible ADS panel
        lateinit var adsPanel: LinearLayout
        val swAds = makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_ads_enable), adsEnabled) { checked ->
            adsEnabled = checked
            adsPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabAim.addView(swAds.view)

        adsPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (adsEnabled) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4); bottomMargin = dp(4) }
        }
        val adsKeyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
        }
        adsKeyRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_ads_key)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        adsKeyRow.addView(TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(adsKey)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(84)
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(ACCENT_PRIMARY)
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener {
                showKeyCaptureDialog(loc.getString(R.string.fps_ads_key)) { k ->
                    adsKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        })
        adsPanel.addView(adsKeyRow)
        adsPanel.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_ads_mode_hold),
                    loc.getString(R.string.fps_ads_mode_toggle),
                    loc.getString(R.string.fps_ads_mode_hybrid)
                ),
                adsMode
            ) { adsMode = it }
        )
        val etAdsX = makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(targetPackage, "fps_ads_sens_x", activeSlot), 0.6f).toString(),
            loc.getString(R.string.fps_ads_sens_x),
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        val etAdsY = makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(targetPackage, "fps_ads_sens_y", activeSlot), 0.6f).toString(),
            loc.getString(R.string.fps_ads_sens_y),
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        adsPanel.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                addView(TextView(ctx).apply { text = loc.getString(R.string.fps_ads_sens_x); textSize = 12f; setTextColor(TEXT_MUTED) })
                addView(etAdsX)
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
                addView(TextView(ctx).apply { text = loc.getString(R.string.fps_ads_sens_y); textSize = 12f; setTextColor(TEXT_MUTED) })
                addView(etAdsY)
            })
        })
        tabAim.addView(adsPanel)

        // Collapsible Dual-State Y (Fire Y boost)
        lateinit var fireYPanel: LinearLayout
        val swFireY = makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_fire_y_enable), fireYEnabled) { checked ->
            fireYEnabled = checked
            fireYPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabAim.addView(swFireY.view)
        val etFireY = makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(targetPackage, "fps_fire_sens_y", activeSlot), 1.5f).toString(),
            loc.getString(R.string.fps_fire_sens_y),
            decimalType
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(40))
        }
        fireYPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (fireYEnabled) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = loc.getString(R.string.fps_fire_sens_y)
                    textSize = 12f
                    setTextColor(TEXT_MUTED)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(etFireY)
            })
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.fps_fire_y_hint)
                setTextColor(TEXT_MUTED)
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
        }
        tabAim.addView(fireYPanel)

        // === TAB 2: RESISTANCE (inline input inside Darkroom checkbox row) ===
        tabResistance.addView(TextView(ctx).apply {
            text = loc.getString(R.string.resistance_description)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        })
        fun makeInlineResistanceRow(
            label: String,
            initialOn: Boolean,
            initialVal: Float,
            onToggle: (Boolean) -> Unit
        ): EditText {
            val edit = EditText(ctx).apply {
                setText(initialVal.toString())
                hint = label
                setTextColor(TEXT_PRIMARY)
                setHintTextColor(TEXT_MUTED)
                textSize = 13f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                inputType = decimalType
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                isSingleLine = true
                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                setPadding(dp(8), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(32)).apply {
                    marginEnd = dp(12)
                }
                visibility = if (initialOn) View.VISIBLE else View.GONE
            }
            val toggleRow = makeDarkroomToggleRow(ctx, label, initialOn) { checked ->
                onToggle(checked)
                edit.visibility = if (checked) View.VISIBLE else View.GONE
            }
            toggleRow.view.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
            // Insert EditText right before the 20x20dp checkbox inside the toggle row
            val insertIdx = (toggleRow.view.childCount - 1).coerceAtLeast(1)
            toggleRow.view.addView(edit, insertIdx)
            tabResistance.addView(toggleRow.view)
            return edit
        }
        val etResX = makeInlineResistanceRow(
            loc.getString(R.string.fix_x_sensivity),
            resXOn,
            kp.getFloat(KeyPositionManager.fpsResistanceKey(targetPackage, activeSlot), 0.5f)
        ) { resXOn = it }
        val etResY = makeInlineResistanceRow(
            loc.getString(R.string.fix_y_sensivity),
            resYOn,
            kp.getFloat(KeyPositionManager.fpsResistanceYKey(targetPackage, activeSlot), 50.0f)
        ) { resYOn = it }

        // === TAB 3: BEHAVIOR ===
        val swFpsCrosshair = makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_only_crosshair), fpsOnlyCrosshair) { checked ->
            fpsOnlyCrosshair = checked
        }
        tabBehavior.addView(swFpsCrosshair.view)

        var idleDelayMs = initialIdleMs
        var syncingIdleUi = false
        val etIdleMs = makeStyledInput(
            ctx,
            idleDelayMs.toString(),
            "120",
            InputType.TYPE_CLASS_NUMBER
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        val seekIdleMs = SeekBar(ctx).apply {
            max = 950 // 50..1000 ms
            progress = (idleDelayMs - 50).coerceIn(0, 950)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser || syncingIdleUi) return
                    val v = (50 + p).coerceIn(50, 1000)
                    idleDelayMs = v
                    syncingIdleUi = true
                    etIdleMs.setText(v.toString())
                    etIdleMs.setSelection(etIdleMs.text.length)
                    syncingIdleUi = false
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        etIdleMs.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                if (syncingIdleUi) return
                val parsed = s?.toString()?.toIntOrNull() ?: return
                idleDelayMs = parsed.coerceIn(50, 5000)
                syncingIdleUi = true
                seekIdleMs.progress = (idleDelayMs - 50).coerceIn(0, 950)
                syncingIdleUi = false
            }
        })
        val idleMsPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (idleRecenter) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4); bottomMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = loc.getString(R.string.fps_idle_recenter_sec)
                    textSize = 12f
                    setTextColor(TEXT_MUTED)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(etIdleMs)
            })
            addView(seekIdleMs)
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.fps_idle_recenter_hint)
                setTextColor(TEXT_MUTED)
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
        }
        val swIdleRecenter = makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_idle_recenter), idleRecenter) { checked ->
            idleRecenter = checked
            idleMsPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabBehavior.addView(swIdleRecenter.view)
        tabBehavior.addView(idleMsPanel)

        tabBehavior.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_edge_reset_label)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        })
        tabBehavior.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.edge_off),
                    loc.getString(R.string.edge_full_screen),
                    loc.getString(R.string.edge_right_screen)
                ),
                edgeMode
            ) { edgeMode = it }
        )

        tabBehavior.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_cursor_restore_title)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        })
        tabBehavior.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_cursor_restore_center),
                    loc.getString(R.string.fps_cursor_restore_last)
                ),
                restoreMode
            ) { restoreMode = it }
        )

        val tabContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabAim)
            addView(tabResistance)
            addView(tabBehavior)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(tabContainer)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Sticky footer divider + Apply-to-all checkbox + Action row
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { topMargin = dp(8); bottomMargin = dp(4) }
        })
        val swApplyAll = makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_apply_all_mappings), false) { checked ->
            applyAllMappings = checked
        }
        root.addView(swApplyAll.view)

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / screenWidth.coerceAtLeast(1)
            val parsedSensX = etX.text.toString().toFloatOrNull() ?: 1.0f
            val parsedSensY = etY.text.toString().toFloatOrNull() ?: 1.0f
            val parsedAdsX = etAdsX.text.toString().toFloatOrNull() ?: 0.6f
            val parsedAdsY = etAdsY.text.toString().toFloatOrNull() ?: 0.6f
            val parsedFireY = etFireY.text.toString().toFloatOrNull() ?: 1.5f
            val parsedIdleMs = (etIdleMs.text.toString().toIntOrNull() ?: idleDelayMs).coerceIn(50, 5000)
            val parsedResX = etResX.text.toString().toFloatOrNull() ?: 0.5f
            val parsedResY = etResY.text.toString().toFloatOrNull() ?: 50.0f
            val targetSlots = if (applyAllMappings) {
                (1..AppPreferences.getSlotCount(this, targetPackage).coerceAtLeast(1)).toList()
            } else {
                listOf(activeSlot)
            }
            val editor = kp.edit()
            targetSlots.forEach { slot ->
                editor
                    .putString(KeyPositionManager.fpsTriggerKey(targetPackage, slot), triggerKey)
                    .putFloat(KeyPositionManager.fpsSensXKey(targetPackage, slot), parsedSensX)
                    .putFloat(KeyPositionManager.fpsSensYKey(targetPackage, slot), parsedSensY)
                    .putBoolean(KeyPositionManager.slotKey(targetPackage, "fps_invert_x", slot), invX)
                    .putBoolean(KeyPositionManager.slotKey(targetPackage, "fps_invert_y", slot), invY)
                    .putBoolean(KeyPositionManager.slotKey(targetPackage, "fps_ads_enabled", slot), adsEnabled)
                    .putString(KeyPositionManager.slotKey(targetPackage, "fps_ads_key", slot), adsKey)
                    .putInt(KeyPositionManager.slotKey(targetPackage, "fps_ads_mode", slot), adsMode)
                    .putFloat(KeyPositionManager.slotKey(targetPackage, "fps_ads_sens_x", slot), parsedAdsX)
                    .putFloat(KeyPositionManager.slotKey(targetPackage, "fps_ads_sens_y", slot), parsedAdsY)
                    .putBoolean(KeyPositionManager.slotKey(targetPackage, "fps_fire_y_enabled", slot), fireYEnabled)
                    .putFloat(KeyPositionManager.slotKey(targetPackage, "fps_fire_sens_y", slot), parsedFireY)
                    .putBoolean(KeyPositionManager.slotKey(targetPackage, "fps_idle_recenter", slot), idleRecenter)
                    .putInt(KeyPositionManager.slotKey(targetPackage, "fps_idle_recenter_ms", slot), parsedIdleMs)
                    .putBoolean(KeyPositionManager.fpsResistanceOffKey(targetPackage, slot), !resXOn)
                    .putFloat(KeyPositionManager.fpsResistanceKey(targetPackage, slot), parsedResX)
                    .putBoolean(KeyPositionManager.fpsResistanceOffYKey(targetPackage, slot), !resYOn)
                    .putFloat(KeyPositionManager.fpsResistanceYKey(targetPackage, slot), parsedResY)
                    .putInt(KeyPositionManager.fpsEdgeResetModeKey(targetPackage, slot), edgeMode)
                    .putInt(KeyPositionManager.fpsCursorRestoreModeKey(targetPackage, slot), restoreMode)
            }
            editor.apply()
            AppPreferences.setFpsOnlyCrosshair(this, targetPackage, fpsOnlyCrosshair)
            updateCrosshairVisibility()
            pushProfileToEngine()
            rebuildEditorViews()
            dlg.dismiss()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        showManagedDialog(dlg)
    }

    private fun showJoystickConfigDialog(pos: KeyPositionManager.KeyPosition) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val kp = AppPreferences.keyPositionsPrefs(this)
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var kUp = kp.getString(KeyPositionManager.joyKeyUp(targetPackage, activeSlot), "KEY_W") ?: "KEY_W"
        var kDown = kp.getString(KeyPositionManager.joyKeyDown(targetPackage, activeSlot), "KEY_S") ?: "KEY_S"
        var kLeft = kp.getString(KeyPositionManager.joyKeyLeft(targetPackage, activeSlot), "KEY_A") ?: "KEY_A"
        var kRight = kp.getString(KeyPositionManager.joyKeyRight(targetPackage, activeSlot), "KEY_D") ?: "KEY_D"
        var chosenSize = resolveWidgetSizePx(pos, dp(130)).coerceIn(dp(60), 500)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_wasd)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            positions.remove(pos)
            selectedWidgetTag = null
            dlg.dismiss()
            rebuildEditorViews()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_direction_keys)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(6) }
        })
        val dirGrid = GridLayout(ctx).apply {
            columnCount = 2
            useDefaultMargins = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
        val gap = dp(8)
        fun addKeyBtn(dirRes: Int, initial: String, row: Int, col: Int, onSet: (String) -> Unit) {
            val tv = TextView(ctx).apply {
                text = loc.getString(R.string.wasd_key_label, loc.getString(dirRes), EvdevKeyMapper.toShortLabel(initial))
                setTextColor(ACCENT_PRIMARY)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                isClickable = true
                isFocusable = true
            }
            tv.setOnClickListener {
                showKeyCaptureDialog(loc.getString(dirRes)) { k ->
                    onSet(k)
                    tv.text = loc.getString(R.string.wasd_key_label, loc.getString(dirRes), EvdevKeyMapper.toShortLabel(k))
                }
            }
            tv.layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(row),
                GridLayout.spec(col, 1f)
            ).apply {
                width = 0
                height = dp(36)
                setMargins(if (col == 0) 0 else gap / 2, if (row == 0) 0 else gap, if (col == 1) 0 else gap / 2, 0)
            }
            dirGrid.addView(tv)
        }
        addKeyBtn(R.string.wasd_dir_up, kUp, 0, 0) { kUp = it }
        addKeyBtn(R.string.wasd_dir_down, kDown, 0, 1) { kDown = it }
        addKeyBtn(R.string.wasd_dir_left, kLeft, 1, 0) { kLeft = it }
        addKeyBtn(R.string.wasd_dir_right, kRight, 1, 1) { kRight = it }
        body.addView(dirGrid)

        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        body.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_size_label)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(sizeValTv)
        })
        body.addView(SeekBar(ctx).apply {
            max = (500 - dp(60)).coerceAtLeast(1)
            progress = (chosenSize - dp(60)).coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(60) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        val etDelay = makeStyledInput(
            ctx,
            kp.getInt(KeyPositionManager.joyDelayKey(targetPackage, activeSlot), 10).toString(),
            "10",
            InputType.TYPE_CLASS_NUMBER
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        body.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                .apply { topMargin = dp(4) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.joystick_smoothness)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etDelay)
        })
        val cbOpp = makeDarkroomToggleRow(
            ctx,
            loc.getString(R.string.joystick_opposite_cancel),
            kp.getBoolean(KeyPositionManager.joyOppositeCancellationKey(targetPackage, activeSlot), false)
        )
        body.addView(cbOpp.view)

        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / screenWidth.coerceAtLeast(1)
            kp.edit()
                .putString(KeyPositionManager.joyKeyUp(targetPackage, activeSlot), kUp)
                .putString(KeyPositionManager.joyKeyDown(targetPackage, activeSlot), kDown)
                .putString(KeyPositionManager.joyKeyLeft(targetPackage, activeSlot), kLeft)
                .putString(KeyPositionManager.joyKeyRight(targetPackage, activeSlot), kRight)
                .putInt(KeyPositionManager.joyDelayKey(targetPackage, activeSlot), (etDelay.text.toString().toIntOrNull() ?: 10).coerceIn(0, 100))
                .putBoolean(KeyPositionManager.joyOppositeCancellationKey(targetPackage, activeSlot), cbOpp.isChecked)
                .apply()
            pushProfileToEngine()
            dlg.dismiss()
            rebuildEditorViews()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }

    private fun showAutoTapDialog(entry: KeyPositionManager.AutoTapEntry, idx: Int) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = entry.key

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_auto_tap)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            if (idx in autoTaps.indices) autoTaps.removeAt(idx)
            selectedWidgetTag = null
            dlg.dismiss()
            rebuildEditorViews()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(12) }
        })

        // Key row
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_key_binding)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = EvdevKeyMapper.toShortLabel(chosenKey)
                setTextColor(ACCENT_PRIMARY)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = dp(84)
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                setOnClickListener {
                    showKeyCaptureDialog(loc.getString(R.string.menu_auto_tap)) { k ->
                        chosenKey = k
                        text = EvdevKeyMapper.toShortLabel(k)
                    }
                }
            })
        })

        // Rate row
        val etRate = makeStyledInput(ctx, entry.rate.toString(), "10", InputType.TYPE_CLASS_NUMBER).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                .apply { bottomMargin = dp(4) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_rate_label)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etRate)
        })

        val cbCursor = makeDarkroomToggleRow(ctx, loc.getString(R.string.click_position_mode), entry.clickAtCursor)
        root.addView(cbCursor.view)

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            entry.key = chosenKey
            entry.rate = (etRate.text.toString().toIntOrNull() ?: 10).coerceIn(1, 100)
            entry.clickAtCursor = cbCursor.isChecked
            dlg.dismiss()
            rebuildEditorViews()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }

    private fun showMacroEditorDialog(
        entry: KeyPositionManager.MacroEntry,
        idx: Int,
        draftScript: String? = null,
        draftCursorPos: Int? = null,
        draftKey: String? = null,
        draftTab: Int = 0
    ) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = draftKey ?: entry.key
        var activeTab = draftTab.coerceIn(0, 1) // 0=Visual, 1=Code
        val initialScript = draftScript ?: entry.text
        val blocks = MacroScriptCodec.parse(initialScript)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val dlg = AlertDialog.Builder(ctx)
            .setView(root)
            .create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val visualPane = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (activeTab == 0) View.VISIBLE else View.GONE
        }
        val codePane = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (activeTab == 1) View.VISIBLE else View.GONE
        }

        val etScript = makeStyledInput(
            ctx,
            initialScript,
            "${loc.getString(R.string.macro_script_label)}…",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            textSize = 12f
            minLines = 6
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
        }
        val initialCursor = (draftCursorPos ?: etScript.text.length).coerceIn(0, etScript.text.length)
        etScript.setSelection(initialCursor)

        lateinit var rebuildVisualBlocks: () -> Unit

        // Header row: Title + inline 2-tab segmented bar (Visual | Code) + Close icon
        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabStyles() {
            tabBtns.forEachIndexed { i, tv ->
                val selected = i == activeTab
                tv.setTextColor(if (selected) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (selected) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
        }
        fun switchToTab(targetTab: Int) {
            if (targetTab == activeTab) return
            if (targetTab == 1) {
                // Visual -> Code
                val serialized = MacroScriptCodec.serialize(blocks)
                etScript.setText(serialized)
                etScript.setSelection(serialized.length)
            } else {
                // Code -> Visual
                blocks.clear()
                blocks.addAll(MacroScriptCodec.parse(etScript.text.toString()))
                rebuildVisualBlocks()
            }
            activeTab = targetTab
            visualPane.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
            codePane.visibility = if (activeTab == 1) View.VISIBLE else View.GONE
            refreshTabStyles()
        }
        listOf(loc.getString(R.string.macro_tab_visual), loc.getString(R.string.macro_tab_code)).forEachIndexed { i, label ->
            if (i > 0) {
                tabBar.addView(View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, dp(8), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener { switchToTab(i) }
            }
            tabBtns.add(tv)
            tabBar.addView(tv)
        }
        refreshTabStyles()

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_editor)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            if (idx in macros.indices) macros.removeAt(idx)
            selectedWidgetTag = null
            dlg.dismiss()
            rebuildEditorViews()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        // Shared top row: Bind trigger key
        val keyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        val btnKey = TextView(ctx).apply {
            text = loc.getString(R.string.macro_key_label, EvdevKeyMapper.toShortLabel(chosenKey))
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener {
                showKeyCaptureDialog(loc.getString(R.string.macro_key_capture_title)) { k ->
                    chosenKey = k
                    text = loc.getString(R.string.macro_key_label, EvdevKeyMapper.toShortLabel(k))
                }
            }
        }
        val btnTemplates = TextView(ctx).apply {
            text = loc.getString(R.string.macro_templates)
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                .apply { marginStart = dp(8) }
        }
        keyRow.addView(btnKey)
        keyRow.addView(btnTemplates)
        root.addView(keyRow)

        // === TAB 0: VISUAL BLOCK EDITOR ===
        val visualList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun makeCompactNumberInput(initialVal: Int, widthDp: Int, onChange: (Int) -> Unit): EditText {
            return EditText(ctx).apply {
                setText(initialVal.toString())
                setTextColor(TEXT_PRIMARY)
                setHintTextColor(TEXT_MUTED)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                inputType = InputType.TYPE_CLASS_NUMBER
                gravity = Gravity.CENTER
                isSingleLine = true
                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                setPadding(dp(4), 0, dp(4), 0)
                layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(32))
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: android.text.Editable?) {
                        s?.toString()?.toIntOrNull()?.let(onChange)
                    }
                })
            }
        }

        fun makeMiniLabel(textStr: String): TextView = TextView(ctx).apply {
            text = textStr
            setTextColor(TEXT_MUTED)
            textSize = 12f
            setPadding(dp(4), 0, dp(4), 0)
        }

        fun makeInlinePickBtn(onPick: () -> Unit): TextView = TextView(ctx).apply {
            text = loc.getString(R.string.macro_pick_short)
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1)
            setPadding(dp(8), 0, dp(8), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                .apply { marginStart = dp(6) }
            setOnClickListener { onPick() }
        }

        fun launchVisualPicker(onPickedCoords: (Int, Int) -> Unit) {
            dismissActiveDialog()
            startMacroPositionPicker(
                onPicked = { px, py ->
                    onPickedCoords(px, py)
                    val updated = MacroScriptCodec.serialize(blocks)
                    showMacroEditorDialog(entry, idx, updated, updated.length, chosenKey, draftTab = 0)
                },
                onCancelled = {
                    val cur = MacroScriptCodec.serialize(blocks)
                    showMacroEditorDialog(entry, idx, cur, cur.length, chosenKey, draftTab = 0)
                }
            )
        }

        fun showMacroTemplatesDialog() {
            val phFire = loc.getString(R.string.macro_ph_fire)
            val phFireLeft = loc.getString(R.string.macro_ph_fire_left)
            val phSwitch = loc.getString(R.string.macro_ph_switch_gun)
            val phScope = loc.getString(R.string.macro_ph_scope)
            val phGloo = loc.getString(R.string.macro_ph_gloo)
            val phReload = loc.getString(R.string.macro_ph_reload)

            val templates = listOf(
                Triple(
                    "0. ${loc.getString(R.string.macro_tpl_reset_mouse)}",
                    "mouse off → onrelease → mouse on",
                    "mouse off\nonrelease\nmouse on"
                ),
                Triple(
                    "1. ${loc.getString(R.string.macro_tpl_sniper_far)}",
                    "loop 0 · [$phFire] · 20ms · [$phSwitch] · [$phScope] · 770ms",
                    "loop 0\ntap [$phFire]\nsleep 20\ntap [$phSwitch]\ntap [$phScope]\nsleep 770\nendloop"
                ),
                Triple(
                    "2. ${loc.getString(R.string.macro_tpl_sniper_close)}",
                    "loop 0 · [$phFireLeft] · 200ms · [$phSwitch] · 770ms",
                    "loop 0\ntap [$phFireLeft]\nsleep 200\ntap [$phSwitch]\nsleep 770\nendloop"
                ),
                Triple(
                    "3. ${loc.getString(R.string.macro_tpl_spam_gloo)}",
                    "loop 0 · [$phGloo] · 50ms",
                    "loop 0\ntap [$phGloo]\nsleep 50\nendloop"
                ),
                Triple(
                    "4. ${loc.getString(R.string.macro_tpl_m590)}",
                    "loop 0 · [$phFire] · [$phReload]",
                    "loop 0\ntap [$phFire]\ntap [$phReload]\nendloop"
                ),
                Triple(
                    "5. ${loc.getString(R.string.macro_tpl_hawk)}",
                    "loop 0 · [$phFire] · 250ms · [$phFire] · 50ms · [$phReload] · 20ms · [$phScope] · 1000ms",
                    "loop 0\ntap [$phFire]\nsleep 250\ntap [$phFire]\nsleep 50\ntap [$phReload]\nsleep 20\ntap [$phScope]\nsleep 1000\nendloop"
                )
            )

            val tplRoot = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            val tplDlg = AlertDialog.Builder(ctx).setView(tplRoot).create()
            tplDlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

            val tplHeader = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
            }
            tplHeader.addView(TextView(ctx).apply {
                text = loc.getString(R.string.macro_templates_title)
                setTextColor(TEXT_PRIMARY)
                textSize = 16f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            tplHeader.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_af_close)
                setColorFilter(TEXT_MUTED)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = loc.getString(R.string.close)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                setOnClickListener { tplDlg.dismiss() }
            })
            tplRoot.addView(tplHeader)
            tplRoot.addView(View(ctx).apply {
                setBackgroundColor(STROKE_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                    .apply { bottomMargin = dp(8) }
            })
            tplRoot.addView(TextView(ctx).apply {
                text = loc.getString(R.string.macro_templates_hint)
                setTextColor(TEXT_MUTED)
                textSize = 12f
                setPadding(0, 0, 0, dp(8))
            })

            val tplScroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
            val tplList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            templates.forEach { (title, summary, scriptText) ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                    addView(TextView(ctx).apply {
                        text = title
                        setTextColor(TEXT_PRIMARY)
                        textSize = 13f
                        typeface = mediumType
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(TextView(ctx).apply {
                        text = summary
                        setTextColor(TEXT_MUTED)
                        textSize = 11f
                        typeface = Typeface.MONOSPACE
                        fontFeatureSettings = "tnum"
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, 0)
                    })
                    setOnClickListener {
                        blocks.clear()
                        blocks.addAll(MacroScriptCodec.parse(scriptText))
                        etScript.setText(scriptText)
                        etScript.setSelection(scriptText.length)
                        rebuildVisualBlocks()
                        tplDlg.dismiss()
                    }
                }
                tplList.addView(row)
            }
            tplScroll.addView(tplList)
            tplRoot.addView(tplScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            tplDlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            tplDlg.show()
        }
        btnTemplates.setOnClickListener { showMacroTemplatesDialog() }

        fun showAddCommandDialog() {
            val addRoot = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            val addDlg = AlertDialog.Builder(ctx).setView(addRoot).create()
            addDlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

            val addHeader = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
            }
            addHeader.addView(TextView(ctx).apply {
                text = loc.getString(R.string.macro_add_title)
                setTextColor(TEXT_PRIMARY)
                textSize = 16f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addHeader.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_af_close)
                setColorFilter(TEXT_MUTED)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = loc.getString(R.string.close)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                setOnClickListener { addDlg.dismiss() }
            })
            addRoot.addView(addHeader)
            addRoot.addView(View(ctx).apply {
                setBackgroundColor(STROKE_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                    .apply { bottomMargin = dp(8) }
            })

            val cx = (screenWidth / 2).coerceAtLeast(100)
            val cy = (screenHeight / 2).coerceAtLeast(100)
            val options: List<Pair<String, () -> Unit>> = listOf(
                loc.getString(R.string.macro_cmd_tap) to { blocks.add(MacroBlock.Tap(cx, cy, 50)) },
                loc.getString(R.string.macro_cmd_swipe) to { blocks.add(MacroBlock.Swipe(cx, cy + 80, cx, (cy - 120).coerceAtLeast(0), 80)) },
                loc.getString(R.string.macro_cmd_sleep) to { blocks.add(MacroBlock.Sleep(50)) },
                loc.getString(R.string.macro_cmd_mouse) to { blocks.add(MacroBlock.Mouse("off", 0)) },
                loc.getString(R.string.macro_cmd_keydown) to { blocks.add(MacroBlock.KeyDown("KEY_SPACE")) },
                loc.getString(R.string.macro_cmd_keyup) to { blocks.add(MacroBlock.KeyUp("KEY_SPACE")) },
                loc.getString(R.string.macro_cmd_loop) to {
                    blocks.add(MacroBlock.Loop(0))
                    blocks.add(MacroBlock.EndLoop)
                },
                loc.getString(R.string.macro_cmd_swmap) to { blocks.add(MacroBlock.SwitchMap(1)) },
                loc.getString(R.string.macro_cmd_onrelease) to { blocks.add(MacroBlock.OnRelease) }
            )

            var r = 0
            while (r < options.size) {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                }
                for (c in 0..1) {
                    val item = options.getOrNull(r + c)
                    if (item != null) {
                        val (title, action) = item
                        row.addView(TextView(ctx).apply {
                            text = title
                            setTextColor(TEXT_PRIMARY)
                            textSize = 13f
                            typeface = mediumType
                            gravity = Gravity.CENTER
                            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                            isClickable = true
                            isFocusable = true
                            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                                if (c == 0) marginEnd = dp(4) else marginStart = dp(4)
                            }
                            setOnClickListener {
                                action()
                                addDlg.dismiss()
                                rebuildVisualBlocks()
                            }
                        })
                    } else {
                        row.addView(View(ctx).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
                        })
                    }
                }
                addRoot.addView(row)
                r += 2
            }

            addDlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            addDlg.show()
        }

        rebuildVisualBlocks = {
            visualList.removeAllViews()
            if (blocks.isEmpty()) {
                visualList.addView(TextView(ctx).apply {
                    text = loc.getString(R.string.macro_empty_visual)
                    setTextColor(TEXT_MUTED)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                    setPadding(dp(16), dp(24), dp(16), dp(24))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(8) }
                })
            } else {
                var depth = 0
                blocks.forEachIndexed { bIdx, block ->
                    if (block is MacroBlock.EndLoop && depth > 0) depth--
                    if (block is MacroBlock.OnRelease) depth = 0
                    val indentPx = (depth.coerceAtMost(3)) * dp(12)

                    val isStructural = block is MacroBlock.Loop || block is MacroBlock.EndLoop || block is MacroBlock.OnRelease
                    val card = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        background = makeCardBg(
                            if (block is MacroBlock.OnRelease) 0x1FD9923B.toInt() else BG_ELEVATED,
                            0,
                            if (isStructural) ACCENT_FORGE else STROKE_SUBTLE,
                            1
                        )
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply {
                                marginStart = indentPx
                                bottomMargin = dp(6)
                            }
                    }

                    val titleStr = when (block) {
                        is MacroBlock.Tap -> {
                            val h = block.hint?.trim()
                            if (!h.isNullOrEmpty()) "${loc.getString(R.string.macro_cmd_tap)} · [$h]"
                            else loc.getString(R.string.macro_cmd_tap)
                        }
                        is MacroBlock.Swipe -> loc.getString(R.string.macro_cmd_swipe)
                        is MacroBlock.Sleep -> loc.getString(R.string.macro_cmd_sleep)
                        is MacroBlock.Mouse -> loc.getString(R.string.macro_cmd_mouse)
                        is MacroBlock.SwitchMap -> loc.getString(R.string.macro_cmd_swmap)
                        is MacroBlock.KeyDown -> loc.getString(R.string.macro_cmd_keydown)
                        is MacroBlock.KeyUp -> loc.getString(R.string.macro_cmd_keyup)
                        is MacroBlock.Loop -> loc.getString(R.string.macro_cmd_loop)
                        is MacroBlock.EndLoop -> loc.getString(R.string.macro_cmd_endloop)
                        is MacroBlock.OnRelease -> loc.getString(R.string.macro_cmd_onrelease)
                        is MacroBlock.Raw -> loc.getString(R.string.macro_cmd_raw)
                    }

                    // Block header row: #index + Command name + Up/Down/Delete
                    val topRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28))
                    }
                    topRow.addView(TextView(ctx).apply {
                        text = "#${bIdx + 1}"
                        setTextColor(TEXT_MUTED)
                        textSize = 11f
                        typeface = Typeface.MONOSPACE
                        fontFeatureSettings = "tnum"
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply { marginEnd = dp(6) }
                    })
                    topRow.addView(TextView(ctx).apply {
                        text = titleStr
                        setTextColor(if (isStructural) ACCENT_PRIMARY else TEXT_PRIMARY)
                        textSize = 12f
                        typeface = mediumType
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })

                    val upBtn = ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_chevron_right)
                        rotation = -90f
                        setColorFilter(if (bIdx > 0) TEXT_PRIMARY else TEXT_MUTED)
                        alpha = if (bIdx > 0) 1f else 0.35f
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_move_up)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                        isEnabled = bIdx > 0
                        setOnClickListener {
                            if (bIdx > 0) {
                                val item = blocks.removeAt(bIdx)
                                blocks.add(bIdx - 1, item)
                                rebuildVisualBlocks()
                            }
                        }
                    }
                    val downBtn = ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_chevron_right)
                        rotation = 90f
                        setColorFilter(if (bIdx < blocks.lastIndex) TEXT_PRIMARY else TEXT_MUTED)
                        alpha = if (bIdx < blocks.lastIndex) 1f else 0.35f
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_move_down)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                        isEnabled = bIdx < blocks.lastIndex
                        setOnClickListener {
                            if (bIdx < blocks.lastIndex) {
                                val item = blocks.removeAt(bIdx)
                                blocks.add(bIdx + 1, item)
                                rebuildVisualBlocks()
                            }
                        }
                    }
                    val delBtn = ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_trash)
                        setColorFilter(ACCENT_DANGER)
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_delete_step)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(2) }
                        setOnClickListener {
                            blocks.removeAt(bIdx)
                            rebuildVisualBlocks()
                        }
                    }
                    topRow.addView(upBtn)
                    topRow.addView(downBtn)
                    topRow.addView(delBtn)
                    card.addView(topRow)

                    // Block parameter controls
                    when (block) {
                        is MacroBlock.Tap -> {
                            val isUnfilledHint = !block.hint.isNullOrBlank() && block.x == 0 && block.y == 0
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel("X"))
                            row.addView(makeCompactNumberInput(block.x, 56) {
                                block.x = it
                                if (it > 0) block.hint = null
                            }.apply {
                                if (isUnfilledHint) {
                                    setText("")
                                    hint = "X"
                                }
                            })
                            row.addView(makeMiniLabel("Y"))
                            row.addView(makeCompactNumberInput(block.y, 56) {
                                block.y = it
                                if (it > 0) block.hint = null
                            }.apply {
                                if (isUnfilledHint) {
                                    setText("")
                                    hint = "Y"
                                }
                            })
                            row.addView(makeMiniLabel("ms"))
                            row.addView(makeCompactNumberInput(block.durationMs, 48) { block.durationMs = it.coerceAtLeast(1) })
                            row.addView(makeInlinePickBtn {
                                val targetHint = block.hint?.trim()
                                launchVisualPicker { px, py ->
                                    block.x = px
                                    block.y = py
                                    block.hint = null
                                    if (!targetHint.isNullOrEmpty()) {
                                        blocks.forEach { other ->
                                            if (other is MacroBlock.Tap &&
                                                other.hint?.trim().equals(targetHint, ignoreCase = true) &&
                                                other.x == 0 && other.y == 0
                                            ) {
                                                other.x = px
                                                other.y = py
                                                other.hint = null
                                            }
                                        }
                                    }
                                }
                            })
                            card.addView(row)
                        }
                        is MacroBlock.Swipe -> {
                            val fromRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            fromRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_from)))
                            fromRow.addView(makeCompactNumberInput(block.x1, 56) { block.x1 = it })
                            fromRow.addView(makeMiniLabel(","))
                            fromRow.addView(makeCompactNumberInput(block.y1, 56) { block.y1 = it })
                            fromRow.addView(makeInlinePickBtn {
                                launchVisualPicker { px, py ->
                                    block.x1 = px
                                    block.y1 = py
                                }
                            })
                            card.addView(fromRow)

                            val toRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(4) }
                            }
                            toRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_to)))
                            toRow.addView(makeCompactNumberInput(block.x2, 56) { block.x2 = it })
                            toRow.addView(makeMiniLabel(","))
                            toRow.addView(makeCompactNumberInput(block.y2, 56) { block.y2 = it })
                            toRow.addView(makeMiniLabel("ms"))
                            toRow.addView(makeCompactNumberInput(block.durationMs, 48) { block.durationMs = it.coerceAtLeast(1) })
                            toRow.addView(makeInlinePickBtn {
                                launchVisualPicker { px, py ->
                                    block.x2 = px
                                    block.y2 = py
                                }
                            })
                            card.addView(toRow)
                        }
                        is MacroBlock.Sleep -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeCompactNumberInput(block.ms, 80) { block.ms = it.coerceAtLeast(0) })
                            row.addView(makeMiniLabel("ms"))
                            card.addView(row)
                        }
                        is MacroBlock.Mouse -> {
                            val actions = listOf("on", "off", "switch", "reset")
                            val seg = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
                                    .apply { topMargin = dp(6) }
                            }
                            val segBtns = mutableListOf<TextView>()
                            fun refreshSeg() {
                                segBtns.forEachIndexed { i, tv ->
                                    val sel = actions[i] == block.action
                                    tv.setTextColor(if (sel) ACCENT_PRIMARY else TEXT_MUTED)
                                    tv.background = if (sel) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
                                }
                            }
                            actions.forEachIndexed { i, act ->
                                if (i > 0) {
                                    seg.addView(View(ctx).apply {
                                        setBackgroundColor(STROKE_SUBTLE)
                                        layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                                    })
                                }
                                val tv = TextView(ctx).apply {
                                    text = act
                                    textSize = 12f
                                    typeface = Typeface.MONOSPACE
                                    gravity = Gravity.CENTER
                                    isClickable = true
                                    isFocusable = true
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                                    setOnClickListener {
                                        block.action = act
                                        refreshSeg()
                                    }
                                }
                                segBtns.add(tv)
                                seg.addView(tv)
                            }
                            refreshSeg()
                            card.addView(seg)

                            val delayRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(4) }
                            }
                            delayRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_delay)))
                            delayRow.addView(makeCompactNumberInput(block.delayMs, 64) { block.delayMs = it.coerceAtLeast(0) })
                            delayRow.addView(makeMiniLabel("ms"))
                            card.addView(delayRow)
                        }
                        is MacroBlock.SwitchMap -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel(loc.getString(R.string.macro_field_slot)))
                            row.addView(makeCompactNumberInput(block.slot, 64) { block.slot = it.coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS) })
                            card.addView(row)
                        }
                        is MacroBlock.KeyDown -> {
                            val keyBtn = TextView(ctx).apply {
                                text = EvdevKeyMapper.toShortLabel(block.key)
                                setTextColor(ACCENT_PRIMARY)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                fontFeatureSettings = "tnum"
                                gravity = Gravity.CENTER
                                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                                setPadding(dp(12), 0, dp(12), 0)
                                isClickable = true
                                isFocusable = true
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                setOnClickListener {
                                    showKeyCaptureDialog(loc.getString(R.string.macro_cmd_keydown)) { k ->
                                        block.key = k
                                        text = EvdevKeyMapper.toShortLabel(k)
                                    }
                                }
                            }
                            card.addView(keyBtn)
                        }
                        is MacroBlock.KeyUp -> {
                            val keyBtn = TextView(ctx).apply {
                                text = EvdevKeyMapper.toShortLabel(block.key)
                                setTextColor(ACCENT_PRIMARY)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                fontFeatureSettings = "tnum"
                                gravity = Gravity.CENTER
                                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                                setPadding(dp(12), 0, dp(12), 0)
                                isClickable = true
                                isFocusable = true
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                setOnClickListener {
                                    showKeyCaptureDialog(loc.getString(R.string.macro_cmd_keyup)) { k ->
                                        block.key = k
                                        text = EvdevKeyMapper.toShortLabel(k)
                                    }
                                }
                            }
                            card.addView(keyBtn)
                        }
                        is MacroBlock.Loop -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel(loc.getString(R.string.macro_field_count)))
                            row.addView(makeCompactNumberInput(block.count, 64) { block.count = it.coerceAtLeast(0) })
                            card.addView(row)
                        }
                        is MacroBlock.Raw -> {
                            val rawEt = EditText(ctx).apply {
                                setText(block.line)
                                setTextColor(TEXT_PRIMARY)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                isSingleLine = true
                                background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
                                setPadding(dp(8), 0, dp(8), 0)
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                addTextChangedListener(object : android.text.TextWatcher {
                                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                                    override fun afterTextChanged(s: android.text.Editable?) {
                                        block.line = s?.toString().orEmpty()
                                    }
                                })
                            }
                            card.addView(rawEt)
                        }
                        is MacroBlock.EndLoop, is MacroBlock.OnRelease -> Unit
                    }

                    visualList.addView(card)
                    if (block is MacroBlock.Loop) depth++
                }
            }
        }
        rebuildVisualBlocks()

        val btnAddCmd = TextView(ctx).apply {
            text = loc.getString(R.string.macro_add_command)
            setTextColor(ACCENT_PRIMARY)
            textSize = 13f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { topMargin = dp(4) }
            setOnClickListener { showAddCommandDialog() }
        }
        visualPane.addView(visualList)
        visualPane.addView(btnAddCmd)

        // === TAB 1: CODE EDITOR ===
        val codeToolsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        val syntaxHelpView = TextView(ctx).apply {
            text = loc.getString(R.string.macro_hint)
            setTextColor(TEXT_MUTED)
            typeface = Typeface.MONOSPACE
            textSize = 11f
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
        }
        codeToolsRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_pick_position)
            setTextColor(ACCENT_PRIMARY)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                val curText = etScript.text.toString()
                val selStart = etScript.selectionStart.coerceIn(0, curText.length)
                val selEnd = etScript.selectionEnd.coerceIn(selStart, curText.length)
                dismissActiveDialog()
                startMacroPositionPicker(
                    onPicked = { px, py ->
                        val prefix = if (selStart > 0 && !curText[selStart - 1].isWhitespace()) " " else ""
                        val suffix = if (selEnd < curText.length && !curText[selEnd].isWhitespace()) " " else ""
                        val insert = "$prefix$px $py$suffix"
                        val updated = curText.substring(0, selStart) + insert + curText.substring(selEnd)
                        val newCursor = (selStart + insert.length).coerceIn(0, updated.length)
                        showMacroEditorDialog(entry, idx, updated, newCursor, chosenKey, draftTab = 1)
                    },
                    onCancelled = {
                        showMacroEditorDialog(entry, idx, curText, selStart, chosenKey, draftTab = 1)
                    }
                )
            }
        })
        codeToolsRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_syntax_help)
            setTextColor(TEXT_PRIMARY)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(4) }
            setOnClickListener {
                syntaxHelpView.visibility = if (syntaxHelpView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        })
        codePane.addView(codeToolsRow)

        val sugScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
        }
        val sugRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        MacroEngine.SUGGESTION_COMMANDS.forEach { cmd ->
            sugRow.addView(
                makePillButton(ctx, cmd, BG_ELEVATED, heightDp = 32, radiusDp = 0) {
                    val cur = etScript.text.toString()
                    val selStart = etScript.selectionStart.coerceIn(0, cur.length)
                    val selEnd = etScript.selectionEnd.coerceIn(selStart, cur.length)
                    val needsNewline = selStart > 0 && cur[selStart - 1] != '\n'
                    val insert = if (needsNewline) "\n$cmd " else "$cmd "
                    etScript.text.replace(selStart, selEnd, insert)
                    etScript.setSelection((selStart + insert.length).coerceIn(0, etScript.text.length))
                    etScript.requestFocus()
                }.apply {
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                        .apply { marginEnd = dp(4) }
                }
            )
        }
        sugScroll.addView(sugRow)
        codePane.addView(sugScroll)
        codePane.addView(syntaxHelpView)
        codePane.addView(etScript)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(visualPane)
            addView(codePane)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Footer actions: Cancel (secondary) | Save (sole primary CTA)
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            entry.key = chosenKey
            entry.text = if (activeTab == 0) MacroScriptCodec.serialize(blocks) else etScript.text.toString()
            dlg.dismiss()
            rebuildEditorViews()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        showManagedDialog(dlg)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun startMacroPositionPicker(
        onPicked: (Int, Int) -> Unit,
        onCancelled: () -> Unit
    ) {
        removeViewSafe(macroPickerOverlay)
        macroPickerOverlay = null
        val loc = localizedContext()

        val overlay = FrameLayout(this).apply {
            setBackgroundColor(0x22050914)
        }

        var targetX = -1f
        var targetY = -1f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT_FORGE
            strokeWidth = dp(2).toFloat()
            style = Paint.Style.STROKE
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT_FORGE
            style = Paint.Style.FILL
        }

        val canvasView = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                if (targetX < 0f || targetY < 0f) return
                val r = dp(18).toFloat()
                val arm = dp(28).toFloat()
                canvas.drawCircle(targetX, targetY, r, linePaint)
                canvas.drawCircle(targetX, targetY, dp(3).toFloat(), dotPaint)
                canvas.drawLine(targetX - arm, targetY, targetX - r * 0.45f, targetY, linePaint)
                canvas.drawLine(targetX + r * 0.45f, targetY, targetX + arm, targetY, linePaint)
                canvas.drawLine(targetX, targetY - arm, targetX, targetY - r * 0.45f, linePaint)
                canvas.drawLine(targetX, targetY + r * 0.45f, targetX, targetY + arm, linePaint)
            }
        }

        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = makeCardBg(BG_SURFACE, 0, ACCENT_FORGE, 1)
            setPadding(dp(12), dp(6), dp(6), dp(6))
        }
        val readout = TextView(this).apply {
            text = loc.getString(R.string.macro_pick_prompt, loc.getString(R.string.macro_pos_initial))
            setTextColor(TEXT_PRIMARY)
            fontFeatureSettings = "tnum"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, dp(10), 0)
        }
        val cancelBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_PRIMARY)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.cancel)
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                removeViewSafe(macroPickerOverlay)
                macroPickerOverlay = null
                onCancelled()
            }
        }
        banner.addView(readout)
        banner.addView(cancelBtn)

        canvasView.setOnTouchListener { _, ev ->
            val px = ev.rawX.toInt().coerceIn(0, screenWidth)
            val py = ev.rawY.toInt().coerceIn(0, screenHeight)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    targetX = px.toFloat()
                    targetY = py.toFloat()
                    readout.text = loc.getString(R.string.macro_pos_format, px, py)
                    canvasView.invalidate()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    removeViewSafe(macroPickerOverlay)
                    macroPickerOverlay = null
                    onPicked(px, py)
                    true
                }
                else -> false
            }
        }

        overlay.addView(
            canvasView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        overlay.addView(
            banner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(18)
            }
        )

        val params = baseOverlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            notFocusable = true,
            notTouchable = false
        ).apply {
            title = "AF-MacroPicker"
        }
        macroPickerOverlay = overlay
        addViewSafe(overlay, params)
        ensureCursorOnTop(force = true)
    }

    private fun showDelayEntryDialog(
        title: String,
        currentKey: String,
        currentMs: Int,
        onSave: (String, Int) -> Unit,
        onDelete: () -> Unit
    ) {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = currentKey

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = title
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            onDelete()
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(12) }
        })

        // Key row
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_key_binding)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = EvdevKeyMapper.toShortLabel(chosenKey)
                setTextColor(ACCENT_PRIMARY)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = dp(84)
                background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                setOnClickListener {
                    showKeyCaptureDialog(title) { k ->
                        chosenKey = k
                        text = EvdevKeyMapper.toShortLabel(k)
                    }
                }
            })
        })

        val etMs = makeStyledInput(ctx, currentMs.toString(), "100", InputType.TYPE_CLASS_NUMBER).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
            addView(TextView(ctx).apply {
                text = "${loc.getString(R.string.macro_field_delay)} (ms)"
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etMs)
        })

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
            onSave(chosenKey, (etMs.text.toString().toIntOrNull() ?: currentMs).coerceIn(0, 5000))
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }

    private fun showEngineSettingsDialog() {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tabInput = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabDisplay = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabMouse = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabs = listOf(tabInput, tabDisplay, tabMouse)
        var activeTab = 0
        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabs() {
            tabBtns.forEachIndexed { i, tv ->
                val active = i == activeTab
                tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
            tabs.forEachIndexed { i, v -> v.visibility = if (i == activeTab) View.VISIBLE else View.GONE }
        }
        listOf(
            loc.getString(R.string.overlay_settings_tab_input),
            loc.getString(R.string.overlay_settings_tab_hud),
            loc.getString(R.string.overlay_settings_tab_mouse)
        ).forEachIndexed { idx, label ->
            if (idx > 0) {
                tabBar.addView(View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(4), 0, dp(4), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    refreshTabs()
                }
            }
            tabBtns.add(tv)
            tabBar.addView(tv)
        }
        refreshTabs()

        // Borderless typographic header + inline 3-tab bar + close icon + 1dp hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.btn_setting)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        fun makeSwitchRow(labelRes: Int, initial: Boolean): DarkroomToggleRow =
            makeDarkroomToggleRow(ctx, loc.getString(labelRes), initial)

        fun addSliderRow(
            container: LinearLayout,
            labelRes: Int,
            maxVal: Int,
            initialProgress: Int,
            formatVal: (Int) -> String
        ): SeekBar {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val valTv = TextView(ctx).apply {
                text = formatVal(initialProgress)
                setTextColor(ACCENT_PRIMARY)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
            }
            row.addView(TextView(ctx).apply {
                text = loc.getString(labelRes)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(valTv)
            container.addView(row)
            val sb = SeekBar(ctx).apply {
                max = maxVal
                progress = initialProgress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        valTv.text = formatVal(p)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            container.addView(sb)
            return sb
        }

        // === TAB 0: INPUT ===
        val swRandom = makeSwitchRow(R.string.random_mode, AppPreferences.getRandomMode(this, targetPackage))
        val swShift = makeSwitchRow(R.string.shift_wasd_mode, AppPreferences.getShiftWasdMode(this, targetPackage))
        tabInput.addView(swRandom.view)
        val seekJoyRand = addSliderRow(
            tabInput,
            R.string.joystick_random_level,
            50,
            AppPreferences.getRandomJoystickLevel(this, targetPackage)
        ) { "$it" }
        tabInput.addView(swShift.view)

        var pendingSwitchKey = AppPreferences.getSwitchKey(this, targetPackage)
        val switchKeyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                .apply { topMargin = dp(4) }
        }
        switchKeyRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_switch_mapping)
            setTextColor(TEXT_PRIMARY)
            textSize = 13f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val switchKeySeg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
        }
        val switchKeyBtn = TextView(ctx).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(76)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val switchKeyDivider = View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        }
        val switchKeyClear = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.remove)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }
        fun refreshSwitchKeyUi() {
            val hasKey = pendingSwitchKey.isNotEmpty()
            switchKeyBtn.text = if (hasKey) {
                EvdevKeyMapper.toShortLabel(pendingSwitchKey)
            } else {
                loc.getString(R.string.switch_mapping_key_unset)
            }
            switchKeyBtn.setTextColor(if (hasKey) ACCENT_PRIMARY else TEXT_MUTED)
            switchKeyDivider.visibility = if (hasKey) View.VISIBLE else View.GONE
            switchKeyClear.visibility = if (hasKey) View.VISIBLE else View.GONE
        }
        switchKeyBtn.setOnClickListener {
            showKeyCaptureDialog(loc.getString(R.string.menu_switch_mapping), allowLeftClick = false) { newKey ->
                pendingSwitchKey = newKey
                refreshSwitchKeyUi()
            }
        }
        switchKeyClear.setOnClickListener {
            pendingSwitchKey = ""
            refreshSwitchKeyUi()
        }
        refreshSwitchKeyUi()
        switchKeySeg.addView(switchKeyBtn)
        switchKeySeg.addView(switchKeyDivider)
        switchKeySeg.addView(switchKeyClear)
        switchKeyRow.addView(switchKeySeg)
        tabInput.addView(switchKeyRow)

        // === TAB 1: DISPLAY & HUD (cursor_area_limit removed) ===
        val swFps = makeSwitchRow(R.string.show_fps, AppPreferences.getShowFps(this, targetPackage))
        val swMappingName = makeSwitchRow(R.string.show_mapping_name, AppPreferences.getShowMappingName(this, targetPackage))
        val swTemp = makeSwitchRow(R.string.show_battery_temp, AppPreferences.getShowBatteryTemp(this, targetPackage))
        val swRam = makeSwitchRow(R.string.show_ram, AppPreferences.getShowRam(this, targetPackage))
        val swCpu = makeSwitchRow(R.string.show_cpu, AppPreferences.getShowCpu(this, targetPackage))
        val systemPtrOn = runCatching {
            Settings.System.getInt(contentResolver, "pointer_location", 0) != 0
        }.getOrDefault(false)
        val swPtr = makeSwitchRow(R.string.pointer_location, systemPtrOn)

        // Pair HUD toggles into 2-column rows to keep dialog height compact
        fun addTogglePair(left: DarkroomToggleRow, right: DarkroomToggleRow) {
            left.view.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
            right.view.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
            tabDisplay.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
                addView(left.view)
                addView(right.view)
            })
        }
        addTogglePair(swMappingName, swFps)
        addTogglePair(swTemp, swRam)
        addTogglePair(swCpu, swPtr)

        val prevOpacity = AppPreferences.getOverlayOpacity(this, targetPackage)
        val seekOpacity = addSliderRow(tabDisplay, R.string.overlay_opacity, 100, prevOpacity) { "$it%" }
        val seekSize = addSliderRow(
            tabDisplay,
            R.string.overlay_size,
            90,
            (AppPreferences.getOverlaySize(this, targetPackage) - 10).coerceIn(0, 90)
        ) { "${10 + it}" }

        // === TAB 2: MOUSE ===
        val seekSens = addSliderRow(
            tabMouse,
            R.string.mouse_sensitivity,
            99,
            AppPreferences.getCursorSensitivity(this, targetPackage) - 1
        ) { "${1 + it}" }

        tabMouse.addView(TextView(ctx).apply {
            text = loc.getString(R.string.mouse_polling_rate)
            setTextColor(TEXT_PRIMARY)
            textSize = 13f
            typeface = mediumType
            setPadding(0, dp(12), 0, dp(6))
        })
        val curPoll = AppPreferences.getMousePollingRate(this, targetPackage)
        var selectedPollIdx = AppPreferences.POLLING_RATE_VALUES.indexOf(curPoll).takeIf { it >= 0 } ?: 2
        val pollStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(4) }
        }
        val pollLabels = arrayOf("60", "125", "250", "500", "1000", "Max")
        val pollBtns = mutableListOf<TextView>()
        fun refreshPollButtons() {
            pollBtns.forEachIndexed { idx, tv ->
                val active = idx == selectedPollIdx
                tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
        }
        AppPreferences.POLLING_RATE_VALUES.forEachIndexed { idx, _ ->
            if (idx > 0) {
                pollStrip.addView(View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = pollLabels[idx]
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    selectedPollIdx = idx
                    refreshPollButtons()
                }
            }
            pollBtns.add(tv)
            pollStrip.addView(tv)
        }
        refreshPollButtons()
        tabMouse.addView(pollStrip)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabInput)
            addView(tabDisplay)
            addView(tabMouse)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Footer
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            val pollHz = AppPreferences.POLLING_RATE_VALUES[selectedPollIdx.coerceIn(0, AppPreferences.POLLING_RATE_VALUES.lastIndex)]
            AppPreferences.setRandomMode(this, targetPackage, swRandom.isChecked)
            AppPreferences.setRandomJoystickLevel(this, targetPackage, seekJoyRand.progress)
            AppPreferences.setShiftWasdMode(this, targetPackage, swShift.isChecked)
            AppPreferences.setSwitchKey(this, targetPackage, pendingSwitchKey)
            AppPreferences.setShowFps(this, targetPackage, swFps.isChecked)
            AppPreferences.setShowMappingName(this, targetPackage, swMappingName.isChecked)
            AppPreferences.setShowBatteryTemp(this, targetPackage, swTemp.isChecked)
            AppPreferences.setShowRam(this, targetPackage, swRam.isChecked)
            AppPreferences.setShowCpu(this, targetPackage, swCpu.isChecked)
            AppPreferences.setPointerLocation(this, targetPackage, swPtr.isChecked)
            AppPreferences.setOverlayOpacity(this, targetPackage, seekOpacity.progress)
            AppPreferences.setOverlaySize(this, targetPackage, 10 + seekSize.progress)
            AppPreferences.setCursorSensitivity(this, targetPackage, 1 + seekSens.progress)
            AppPreferences.setMousePollingRate(this, targetPackage, pollHz)

            runCatching {
                val svc = ShizukuServiceManager.service
                svc?.setRandomClickSettings(swRandom.isChecked, 12)
                svc?.setRandomJoystickSettings(seekJoyRand.progress > 0, seekJoyRand.progress)
                svc?.setShiftWasdMode(swShift.isChecked)
                svc?.setMouseSensitivity(1 + seekSens.progress)
                svc?.setPollingRate(pollHz)
            }
            if (swPtr.isChecked != systemPtrOn) {
                setSystemPointerLocation(swPtr.isChecked)
            }
            setupHudStatusOverlay()
            pushProfileToEngine()
            if (seekOpacity.progress == 0) {
                hintsVisible = false
                AppPreferences.setHintsVisible(this, targetPackage, false)
            } else if (prevOpacity == 0) {
                hintsVisible = true
                AppPreferences.setHintsVisible(this, targetPackage, true)
            }
            updateHintsOverlay()
            dlg.dismiss()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        showManagedDialog(dlg)
    }

    private fun showCrosshairDialog() {
        val ctx = dialogContext()
        val loc = localizedContext()
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val cur = AppPreferences.loadCrosshair(this, targetPackage)
        var dotOn = cur.dotEnabled
        var lineOn = cur.lineEnabled
        var outOn = cur.outlineEnabled
        var chosenColor = cur.color
        var thickVal = cur.thickness.coerceIn(1, 30)
        var sizeVal = cur.lineSize.coerceIn(1, 100)
        var offVal = cur.lineOffset.coerceIn(0, 100)
        var outerVal = cur.outerSize.coerceIn(1, 200)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tabShape = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabColorPos = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        var activeTab = 0
        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabs() {
            tabBtns.forEachIndexed { i, tv ->
                val sel = i == activeTab
                tv.setTextColor(if (sel) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (sel) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
            tabShape.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
            tabColorPos.visibility = if (activeTab == 1) View.VISIBLE else View.GONE
        }
        listOf(
            loc.getString(R.string.crosshair_tab_shape),
            loc.getString(R.string.crosshair_tab_color_pos)
        ).forEachIndexed { i, label ->
            if (i > 0) {
                tabBar.addView(View(ctx).apply {
                    setBackgroundColor(STROKE_SUBTLE)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(4), 0, dp(4), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    activeTab = i
                    refreshTabs()
                }
            }
            tabBtns.add(tv)
            tabBar.addView(tv)
        }
        refreshTabs()

        // Borderless typographic header + inline 2-tab bar + close icon + 1dp hairline
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.btn_crosshair)
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(TEXT_MUTED)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        // Pinned live 1:1 true-size preview canvas (always visible across both tabs)
        val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val previewDensity = this@FloatingOverlayService.resources.displayMetrics.density
        val previewBox = object : View(ctx) {
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val cx = width / 2f
                val cy = height / 2f
                val previewCfg = CrosshairConfig(
                    dotEnabled = dotOn,
                    lineEnabled = lineOn,
                    outlineEnabled = outOn,
                    color = chosenColor,
                    thickness = thickVal,
                    lineSize = sizeVal,
                    lineOffset = offVal,
                    outerSize = outerVal,
                    customPosition = cur.customPosition,
                    posX = cur.posX,
                    posY = cur.posY
                )
                canvas.save()
                canvas.clipRect(dp(1), dp(1), (width - dp(1)).coerceAtLeast(dp(1)), (height - dp(1)).coerceAtLeast(dp(1)))
                OverlayKeyView.drawCrosshair(canvas, cx, cy, previewCfg, previewDensity, previewPaint)
                canvas.restore()
            }
        }.apply {
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(96))
                .apply { bottomMargin = dp(8) }
        }
        root.addView(previewBox)

        // === TAB 0: SHAPE (Style strip + 4 dimension sliders) ===
        val styleStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makeCardBg(BG_ELEVATED, 0, STROKE_SUBTLE, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        lateinit var btnDot: TextView
        lateinit var btnLine: TextView
        lateinit var btnOut: TextView
        fun refreshStyleButtons() {
            listOf(btnDot to dotOn, btnLine to lineOn, btnOut to outOn).forEach { (tv, active) ->
                tv.setTextColor(if (active) ACCENT_PRIMARY else TEXT_MUTED)
                tv.background = if (active) makeCardBg(0x26D9923B.toInt(), 0, ACCENT_FORGE, 1) else null
            }
        }
        fun makeStyleToggle(labelRes: Int, onToggle: () -> Unit): TextView = TextView(ctx).apply {
            text = loc.getString(labelRes)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                onToggle()
                refreshStyleButtons()
                previewBox.invalidate()
            }
        }
        btnDot = makeStyleToggle(R.string.crosshair_dot) { dotOn = !dotOn }
        btnLine = makeStyleToggle(R.string.crosshair_line) { lineOn = !lineOn }
        btnOut = makeStyleToggle(R.string.crosshair_outline) { outOn = !outOn }
        refreshStyleButtons()
        styleStrip.addView(btnDot)
        styleStrip.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        styleStrip.addView(btnLine)
        styleStrip.addView(View(ctx).apply {
            setBackgroundColor(STROKE_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        styleStrip.addView(btnOut)
        tabShape.addView(styleStrip)

        fun addDimSlider(labelRes: Int, maxVal: Int, initialProgress: Int, format: (Int) -> String, onUpdate: (Int) -> Unit) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(4) }
            }
            val valTv = TextView(ctx).apply {
                text = format(initialProgress)
                setTextColor(ACCENT_PRIMARY)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
            }
            row.addView(TextView(ctx).apply {
                text = loc.getString(labelRes)
                setTextColor(TEXT_PRIMARY)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(valTv)
            tabShape.addView(row)
            tabShape.addView(SeekBar(ctx).apply {
                max = maxVal
                progress = initialProgress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        valTv.text = format(p)
                        onUpdate(p)
                        previewBox.invalidate()
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            })
        }
        addDimSlider(R.string.crosshair_thickness, 29, (thickVal - 1).coerceIn(0, 29), { "${1 + it}" }) { thickVal = 1 + it }
        addDimSlider(R.string.crosshair_line_size, 99, (sizeVal - 1).coerceIn(0, 99), { "${1 + it}" }) { sizeVal = 1 + it }
        addDimSlider(R.string.crosshair_line_offset, 100, offVal.coerceIn(0, 100), { "$it" }) { offVal = it }
        addDimSlider(R.string.crosshair_outline_size, 199, (outerVal - 1).coerceIn(0, 199), { "${1 + it}" }) { outerVal = 1 + it }

        // === TAB 1: COLOR & POSITION ===
        tabColorPos.addView(TextView(ctx).apply {
            text = loc.getString(R.string.crosshair_color_label)
            setTextColor(TEXT_MUTED)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(6) }
        })
        val palette = intArrayOf(Color.WHITE, Color.GREEN, Color.RED, Color.CYAN, Color.YELLOW, Color.MAGENTA)
        val swatchViews = mutableListOf<Pair<Int, View>>()
        val colorRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) }
        }
        fun refreshSwatches() {
            swatchViews.forEach { (c, v) ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 0f
                    setColor(c)
                    setStroke(dp(if (c == chosenColor) 2 else 1), if (c == chosenColor) ACCENT_PRIMARY else STROKE_SUBTLE)
                }
            }
        }
        palette.forEachIndexed { idx, c ->
            val v = View(ctx).apply {
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f).apply {
                    if (idx > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    chosenColor = c
                    refreshSwatches()
                    previewBox.invalidate()
                }
            }
            swatchViews.add(c to v)
            colorRow.addView(v)
        }
        refreshSwatches()
        tabColorPos.addView(colorRow)

        val posInputsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (cur.customPosition) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) }
        }
        val etPosX = makeStyledInput(
            ctx,
            cur.posX.toString(),
            "X (0.0 – 1.0)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
        }
        val etPosY = makeStyledInput(
            ctx,
            cur.posY.toString(),
            "Y (0.0 – 1.0)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) }
        }
        posInputsRow.addView(etPosX)
        posInputsRow.addView(etPosY)

        val swCustom = makeDarkroomToggleRow(ctx, loc.getString(R.string.crosshair_custom_position), cur.customPosition) { checked ->
            posInputsRow.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabColorPos.addView(swCustom.view)
        tabColorPos.addView(posInputsRow)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabShape)
            addView(tabColorPos)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Footer
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(makePillButton(ctx, loc.getString(R.string.cancel), BG_SECONDARY, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(makePillButton(ctx, loc.getString(R.string.save), ACCENT_PRIMARY, heightDp = 40, radiusDp = 0) {
            AppPreferences.saveCrosshair(
                this, targetPackage,
                cur.copy(
                    dotEnabled = dotOn,
                    lineEnabled = lineOn,
                    outlineEnabled = outOn,
                    color = chosenColor,
                    thickness = thickVal,
                    lineSize = sizeVal,
                    lineOffset = offVal,
                    outerSize = outerVal,
                    customPosition = swCustom.isChecked,
                    posX = (etPosX.text.toString().toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f),
                    posY = (etPosY.text.toString().toFloatOrNull() ?: 0.5f).coerceIn(0f, 1f)
                )
            )
            setupCrosshairOverlay()
            dlg.dismiss()
        }.apply {
            setTextColor(ACCENT_INK)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }

    // --- Auxiliary Overlays ---

    private fun setupCursorOverlay() {
        removeViewSafe(cursorView)
        if (!inGame) {
            cursorView = null
            cursorIcon = null
            cursorParams = null
            return
        }
        val sz = AppPreferences.getCursorSizePx(this)
        val customPath = AppPreferences.getSelectedCursorPath(this)
        val skinIdx = AppPreferences.getSelectedCursorSkin(this)
        val iv = ImageView(this).apply {
            visibility = if (lastCursorVisible) View.VISIBLE else View.GONE
            val customBmp = customPath?.takeIf { File(it).exists() }?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            if (customBmp != null) {
                setImageBitmap(customBmp)
            } else {
                setImageResource(
                    when (skinIdx) {
                        1 -> R.drawable.ic_cursor_amber_dart
                        2 -> R.drawable.ic_cursor_reticle
                        3 -> R.drawable.ic_cursor_inverted
                        else -> R.drawable.cursor_default
                    }
                )
            }
        }
        val container = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addView(iv, FrameLayout.LayoutParams(sz, sz, Gravity.TOP or Gravity.START))
        }
        val params = baseOverlayParams(
            sz,
            sz,
            notFocusable = true,
            notTouchable = true
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (lastCursorX >= 0f) (lastCursorX.toInt() + 1).coerceAtLeast(0) else 0
            y = if (lastCursorY >= 0f) (lastCursorY.toInt() + 1).coerceAtLeast(0) else 0
            alpha = 1.0f
            title = "AF-Cursor"
        }
        cursorView = container
        cursorIcon = iv
        cursorParams = params
        addViewSafe(container, params)
    }

    private fun updateCursorPosition(x: Int, y: Int, visible: Boolean) {
        val iv = cursorIcon ?: return
        if (lastCursorVisible != visible) {
            lastCursorVisible = visible
            val vis = if (visible) View.VISIBLE else View.GONE
            iv.visibility = vis
            cursorView?.visibility = vis
        }
        if (visible) {
            val fx = x.toFloat()
            val fy = y.toFloat()
            if (lastCursorX != fx || lastCursorY != fy) {
                lastCursorX = fx
                lastCursorY = fy
                cursorParams?.let { cp ->
                    cp.x = (x + 1).coerceAtLeast(0)
                    cp.y = (y + 1).coerceAtLeast(0)
                    cursorView?.let { cv -> runCatching { windowManager.updateViewLayout(cv, cp) } }
                }
            }
        }
    }

    private fun updateCrosshairVisibility() {
        val cv = crosshairView ?: return
        val fpsOnly = AppPreferences.getFpsOnlyCrosshair(this, targetPackage)
        cv.visibility = if (inGame && (!fpsOnly || lastFpsModeActive)) View.VISIBLE else View.GONE
    }

    private fun setupCrosshairOverlay() {
        crosshairView?.let { hudOverlay?.removeView(it) }
        if (!inGame) {
            crosshairView = null
            return
        }
        val cfg = AppPreferences.loadCrosshair(this, targetPackage)
        if (!cfg.isAnyEnabled) {
            crosshairView = null
            return
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val density = resources.displayMetrics.density
        val v = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                val cx = if (cfg.customPosition) width * cfg.posX else width / 2f
                val cy = if (cfg.customPosition) height * cfg.posY else height / 2f
                OverlayKeyView.drawCrosshair(canvas, cx, cy, cfg, density, paint)
            }
        }
        crosshairView = v
        ensureHudOverlay()?.addView(
            v,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        updateCrosshairVisibility()
    }

    private fun setSystemPointerLocation(enabled: Boolean) {
        val value = if (enabled) 1 else 0
        bgExecutor.execute {
            runCatching {
                ShizukuServiceManager.service?.executeCommand("settings put system pointer_location $value")
            }
        }
    }

    private fun setupHudStatusOverlay() {
        hudStatusBar?.let { hudOverlay?.removeView(it) }
        val showMapping = AppPreferences.getShowMappingName(this, targetPackage)
        val showTemp = AppPreferences.getShowBatteryTemp(this, targetPackage)
        val showRam = AppPreferences.getShowRam(this, targetPackage)
        val showCpu = AppPreferences.getShowCpu(this, targetPackage)
        val showFps = AppPreferences.getShowFps(this, targetPackage)
        val anyDynamic = showTemp || showRam || showCpu || showFps
        fpsMonitoring = anyDynamic
        mainHandler.removeCallbacks(fpsRunnable)
        prevCpuTotal = 0L
        prevCpuIdle = 0L
        if (!inGame || (!showMapping && !anyDynamic)) {
            hudStatusBar = null
            fpsBadge = null
            mappingNameBadge = null
            tempBadge = null
            ramBadge = null
            cpuBadge = null
            return
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
        }
        var itemCount = 0
        fun addHudDividerIfNeeded() {
            if (itemCount > 0) {
                bar.addView(
                    View(this).apply {
                        setBackgroundColor(STROKE_SUBTLE)
                        layoutParams = LinearLayout.LayoutParams(dp(1), dp(14))
                    }
                )
            }
            itemCount++
        }
        fun makeMetricBadge(initialText: String, desc: String, initialColor: Int): TextView = TextView(this).apply {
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

        // Order from most stable (left) to most frequently changing (right):
        // Mapping | Temp | RAM | CPU | FPS
        if (showMapping) {
            addHudDividerIfNeeded()
            val tvMap = TextView(this).apply {
                text = AppPreferences.getSlotName(this@FloatingOverlayService, targetPackage, activeSlot)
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
                setTextColor(TEXT_PRIMARY)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            }
            mappingNameBadge = tvMap
            bar.addView(tvMap)
        } else {
            mappingNameBadge = null
        }
        if (showTemp) {
            addHudDividerIfNeeded()
            val tvTemp = makeMetricBadge("--°C", "Temp", TEXT_MUTED)
            tempBadge = tvTemp
            bar.addView(tvTemp)
        } else {
            tempBadge = null
        }
        if (showRam) {
            addHudDividerIfNeeded()
            val tvRam = makeMetricBadge("--G", "RAM", TEXT_MUTED)
            ramBadge = tvRam
            bar.addView(tvRam)
        } else {
            ramBadge = null
        }
        if (showCpu) {
            addHudDividerIfNeeded()
            val tvCpu = makeMetricBadge("--%", "CPU", TEXT_MUTED)
            cpuBadge = tvCpu
            bar.addView(tvCpu)
        } else {
            cpuBadge = null
        }
        if (showFps) {
            addHudDividerIfNeeded()
            val tvFps = makeMetricBadge("0 FPS", "FPS", ACCENT_DANGER)
            fpsBadge = tvFps
            bar.addView(tvFps)
        } else {
            fpsBadge = null
        }
        hudStatusBar = bar
        ensureHudOverlay()?.addView(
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
    }

    private fun showOverlayToast(message: String) {
        if (!inGame) return
        toastView?.let { hudOverlay?.removeView(it) }
        val tv = TextView(this).apply {
            text = message
            textSize = 13f
            setTextColor(TEXT_PRIMARY)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            elevation = dp(8).toFloat()
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = makeCardBg(BG_SURFACE, 0, STROKE_SUBTLE, 1)
        }
        toastView = tv
        ensureHudOverlay()?.addView(
            tv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(120)
            }
        )
        mainHandler.postDelayed({
            if (toastView === tv) {
                hudOverlay?.removeView(tv)
                toastView = null
            }
        }, 2000L)
    }

    private fun ensureTouchWarningView(): LinearLayout? {
        if (!inGame) return null
        touchWarningView?.let { return it }
        val loc = localizedContext()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            background = makeCardBg(BG_SURFACE, 0, ACCENT_DANGER, 1)
            visibility = View.GONE
            alpha = 0f
            translationY = -dp(12).toFloat()
        }

        // Left 4dp solid danger hazard rail
        container.addView(
            View(this).apply {
                setBackgroundColor(ACCENT_DANGER)
                layoutParams = LinearLayout.LayoutParams(dp(4), LinearLayout.LayoutParams.MATCH_PARENT)
            }
        )

        // Warning vector glyph compartment
        container.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_af_warning)
                setColorFilter(ACCENT_DANGER)
                contentDescription = loc.getString(R.string.touch_warning_title)
                isClickable = false
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    leftMargin = dp(12)
                    rightMargin = dp(12)
                }
            }
        )

        // 1dp hairline divider between glyph and text
        container.addView(
            View(this).apply {
                setBackgroundColor(STROKE_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(dp(1), dp(24))
            }
        )

        // Alert message stack (sentence case, sans-serif-medium, 4dp grid)
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = false
            isFocusable = false
            setPadding(dp(12), dp(8), dp(16), dp(8))
        }
        textCol.addView(
            TextView(this).apply {
                text = loc.getString(R.string.touch_warning_title)
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(TEXT_PRIMARY)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        textCol.addView(
            TextView(this).apply {
                text = loc.getString(R.string.touch_warning_subtitle)
                textSize = 12f
                typeface = Typeface.SANS_SERIF
                setTextColor(TEXT_MUTED)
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
        ensureHudOverlay()?.addView(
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

    private fun applyOverlayVisibility() {
        val inGameVis = if (!inGame) View.GONE else View.VISIBLE
        val bubbleVis = if (!inGame || overlayHidden) View.GONE else View.VISIBLE
        if (!editMode) bubbleView?.visibility = bubbleVis
        if (inGame && !overlayHidden && !editMode) {
            scheduleBubbleAutoTuck()
        } else {
            mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        }
        updateCrosshairVisibility()
        hudStatusBar?.visibility = inGameVis
        if (!inGame) {
            hideTouchWarningImmediate()
            lastCursorVisible = false
            cursorIcon?.visibility = View.GONE
            cursorView?.visibility = View.GONE
        }
        updateHintsOverlay()
    }

    private fun baseOverlayParams(
        width: Int,
        height: Int,
        notFocusable: Boolean,
        notTouchable: Boolean = false
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (notFocusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (notTouchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (notTouchable && Build.VERSION.SDK_INT >= 31) {
                val maxOpacity = if (::inputManager.isInitialized) inputManager.maximumObscuringOpacityForTouch else 0.8f
                val targetCombined = (maxOpacity - 0.04f).coerceIn(0.4f, 0.76f)
                alpha = (1f - kotlin.math.sqrt(1f - targetCombined)).coerceIn(0.3f, 0.55f)
            }
        }
    }

    private fun scheduleCursorElevate() {
        if (cursorElevateScheduled || cursorView == null || cursorParams == null) return
        if (cursorWindowSeq >= topWindowSeq) return
        cursorElevateScheduled = true
        mainHandler.post(elevateCursorRunnable)
    }

    private fun ensureCursorOnTop(force: Boolean = false) {
        val container = cursorView ?: return
        val params = cursorParams ?: return
        if (!inGame) return
        if (!force && cursorWindowSeq >= topWindowSeq) return
        if (force) topWindowSeq++
        if (container.parent != null) {
            runCatching { windowManager.removeView(container) }
        }
        runCatching {
            windowManager.addView(container, params)
            cursorWindowSeq = topWindowSeq
        }.onFailure {
            Log.e(TAG, "ensureCursorOnTop failed: ${it.message}")
        }
    }

    private fun addViewSafe(view: View, params: WindowManager.LayoutParams) {
        runCatching {
            windowManager.addView(view, params)
            if (view === cursorView) {
                cursorWindowSeq = topWindowSeq
            } else {
                topWindowSeq++
                scheduleCursorElevate()
            }
        }.onFailure {
            Log.e(TAG, "addView failed: ${it.message}")
            Toast.makeText(this, R.string.overlay_blocked, Toast.LENGTH_SHORT).show()
        }
    }

    private fun removeViewSafe(view: View?) {
        if (view != null) runCatching { windowManager.removeView(view) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private class ToolIconView(
        context: Context,
        private val kind: String,
        private val accent: Int
    ) : View(context) {
        private val d = resources.displayMetrics.density
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * d
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            style = Paint.Style.FILL
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) * 0.36f
            when (kind) {
                "tap" -> {
                    canvas.drawCircle(cx, cy, r, stroke)
                    canvas.drawCircle(cx, cy, r * 0.35f, fill)
                }
                "wasd" -> {
                    val o = r * 0.78f
                    val dr = 1.8f * d
                    canvas.drawCircle(cx, cy - o, dr, fill)
                    canvas.drawCircle(cx, cy + o, dr, fill)
                    canvas.drawCircle(cx - o, cy, dr, fill)
                    canvas.drawCircle(cx + o, cy, dr, fill)
                }
                "fps" -> {
                    canvas.drawCircle(cx, cy, r * 0.78f, stroke)
                    canvas.drawLine(cx, cy - r * 1.15f, cx, cy - r * 0.45f, stroke)
                    canvas.drawLine(cx, cy + r * 0.45f, cx, cy + r * 1.15f, stroke)
                    canvas.drawLine(cx - r * 1.15f, cy, cx - r * 0.45f, cy, stroke)
                    canvas.drawLine(cx + r * 0.45f, cy, cx + r * 1.15f, cy, stroke)
                    canvas.drawCircle(cx, cy, 1.8f * d, fill)
                }
                "auto" -> {
                    path.reset()
                    path.moveTo(cx + r * 0.15f, cy - r)
                    path.lineTo(cx - r * 0.55f, cy + r * 0.08f)
                    path.lineTo(cx + r * 0.08f, cy + r * 0.08f)
                    path.lineTo(cx - r * 0.15f, cy + r)
                    path.lineTo(cx + r * 0.55f, cy - r * 0.08f)
                    path.lineTo(cx - r * 0.08f, cy - r * 0.08f)
                    path.close()
                    canvas.drawPath(path, stroke)
                }
                "macro" -> {
                    path.reset()
                    path.moveTo(cx - r * 0.35f, cy - r * 0.55f)
                    path.lineTo(cx - r * 0.9f, cy)
                    path.lineTo(cx - r * 0.35f, cy + r * 0.55f)
                    path.moveTo(cx + r * 0.35f, cy - r * 0.55f)
                    path.lineTo(cx + r * 0.9f, cy)
                    path.lineTo(cx + r * 0.35f, cy + r * 0.55f)
                    canvas.drawPath(path, stroke)
                }
                "radial" -> {
                    canvas.drawCircle(cx, cy, r * 0.85f, stroke)
                    canvas.drawLine(cx, cy - r * 0.85f, cx, cy + r * 0.85f, stroke)
                    canvas.drawLine(cx - r * 0.85f, cy, cx + r * 0.85f, cy, stroke)
                }
                "release" -> {
                    canvas.drawLine(cx - r * 0.75f, cy + r * 0.65f, cx + r * 0.75f, cy + r * 0.65f, stroke)
                    canvas.drawLine(cx, cy + r * 0.2f, cx, cy - r * 0.75f, stroke)
                    path.reset()
                    path.moveTo(cx - r * 0.45f, cy - r * 0.3f)
                    path.lineTo(cx, cy - r * 0.75f)
                    path.lineTo(cx + r * 0.45f, cy - r * 0.3f)
                    canvas.drawPath(path, stroke)
                }
                "swap" -> {
                    canvas.drawLine(cx - r * 0.8f, cy - r * 0.35f, cx + r * 0.8f, cy - r * 0.35f, stroke)
                    canvas.drawLine(cx + r * 0.4f, cy - r * 0.72f, cx + r * 0.8f, cy - r * 0.35f, stroke)
                    canvas.drawLine(cx + r * 0.8f, cy + r * 0.35f, cx - r * 0.8f, cy + r * 0.35f, stroke)
                    canvas.drawLine(cx - r * 0.4f, cy + r * 0.72f, cx - r * 0.8f, cy + r * 0.35f, stroke)
                }
                "hide" -> {
                    path.reset()
                    path.moveTo(cx - r, cy)
                    path.quadTo(cx, cy - r * 0.9f, cx + r, cy)
                    path.quadTo(cx, cy + r * 0.9f, cx - r, cy)
                    canvas.drawPath(path, stroke)
                    canvas.drawLine(cx - r * 0.75f, cy + r * 0.75f, cx + r * 0.75f, cy - r * 0.75f, stroke)
                }
                "grip" -> {
                    val dr = 1.4f * d
                    val dx = 3.5f * d
                    val dy = 4.5f * d
                    for (ix in intArrayOf(-1, 1)) {
                        for (iy in intArrayOf(-1, 0, 1)) {
                            canvas.drawCircle(cx + ix * dx * 0.6f, cy + iy * dy, dr, fill)
                        }
                    }
                }
            }
        }
    }

    private inner class SwipeLineOverlayView(
        context: Context,
        private val positions: List<KeyPositionManager.KeyPosition>,
        private val w: Int,
        private val h: Int
    ) : View(context) {
        var guideX: Float? = null
        var guideY: Float? = null

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00BCD4.toInt()
            strokeWidth = 3f * resources.displayMetrics.density
        }
        private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT_PRIMARY
            strokeWidth = 1f * resources.displayMetrics.density
        }

        override fun onDraw(canvas: Canvas) {
            guideX?.let { gx ->
                canvas.drawLine(gx, 0f, gx, h.toFloat(), guidePaint)
            }
            guideY?.let { gy ->
                canvas.drawLine(0f, gy, w.toFloat(), gy, guidePaint)
            }
            positions.forEach { p ->
                if (p.actionType == 2 && p.swipeEndX >= 0f && p.swipeEndY >= 0f) {
                    val sx = AppPreferences.coordToRatioX(p.x) * w
                    val sy = AppPreferences.coordToRatioY(p.y) * h
                    val ex = AppPreferences.coordToRatioX(p.swipeEndX) * w
                    val ey = AppPreferences.coordToRatioY(p.swipeEndY) * h
                    canvas.drawLine(sx, sy, ex, ey, paint)
                }
            }
        }
    }
}

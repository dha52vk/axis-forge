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
import com.dha.axisforge.model.KeyPositionManager
import com.dha.axisforge.ui.overlay.OverlayCursorController
import com.dha.axisforge.ui.overlay.OverlayEditorController
import com.dha.axisforge.ui.overlay.OverlayHudController
import com.dha.axisforge.ui.overlay.OverlayQuickMenuController
import com.dha.axisforge.ui.widget.dp
import com.dha.axisforge.engine.MacroEngine
import com.dha.axisforge.engine.MacroScriptCodec
import com.dha.axisforge.graphics.AngleTextureManager
import com.dha.axisforge.graphics.BypassChargingManager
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

    private val palette by lazy { com.dha.axisforge.ui.overlay.OverlayThemePalette(this) }

    // Hallmark Darkroom dynamic overlay tokens: Dark (amber) & Light (fibre paper)
    private fun isLightOverlayTheme(): Boolean = palette.isLight()

    private val BG_SURFACE: Int get() = palette.bgSurface
    private val BG_ELEVATED: Int get() = palette.bgElevated
    private val BG_SECONDARY: Int get() = palette.bgSecondary
    private val STROKE_SUBTLE: Int get() = palette.strokeSubtle
    private val ACCENT_PRIMARY: Int get() = palette.accentPrimary
    private val ACCENT_INK: Int get() = palette.accentInk
    private val ACCENT_FORGE: Int get() = palette.accentForge
    private val ACCENT_DANGER: Int get() = palette.accentDanger
    private val TEXT_PRIMARY: Int get() = palette.textPrimary
    private val TEXT_SECONDARY: Int get() = palette.textSecondary
    private val TEXT_MUTED: Int get() = palette.textMuted

    private lateinit var windowManager: WindowManager
    private lateinit var displayManager: DisplayManager
    private lateinit var inputManager: InputManager
    private val knownPeripherals = mutableMapOf<Int, String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val fgCheckInFlight = AtomicBoolean(false)
    private val hudController by lazy {
        OverlayHudController(this, mainHandler, palette, object : OverlayHudController.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override val inGame: Boolean get() = this@FloatingOverlayService.inGame
            override fun localizedContext(): Context = this@FloatingOverlayService.localizedContext()
            override fun ensureHudOverlay(): FrameLayout? = this@FloatingOverlayService.ensureHudOverlay()
            override fun getHudOverlay(): FrameLayout? = hudOverlay
        })
    }

    private var targetPackage: String = ""
    private var activeSlot: Int = 1
    private var screenWidth: Int = 1080
    private var screenHeight: Int = 2400

    private var inGame = false
    private var screenInteractive = true
    private var colorApplied = false
    private var launchOptionsApplied = false
    private var lastLowBatteryWarnBucket = Int.MAX_VALUE

    private var hudOverlay: FrameLayout? = null
    private var macroPickerOverlay: View? = null
    private var activeDialog: AlertDialog? = null
    private var keyCaptureDialog: AlertDialog? = null

    private var overlayHidden = false
    private var topWindowSeq = 0L

    private val editorController: OverlayEditorController by lazy {
        OverlayEditorController(this, mainHandler, palette, object : OverlayEditorController.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override val screenHeight: Int get() = this@FloatingOverlayService.screenHeight
            override val inGame: Boolean get() = this@FloatingOverlayService.inGame
            override val isOverlayHidden: Boolean get() = this@FloatingOverlayService.overlayHidden
            override val positions get() = this@FloatingOverlayService.positions
            override val autoTaps get() = this@FloatingOverlayService.autoTaps
            override val macros get() = this@FloatingOverlayService.macros
            override val radials get() = this@FloatingOverlayService.radials
            override val releaseTaps get() = this@FloatingOverlayService.releaseTaps
            override fun localizedContext(): Context = this@FloatingOverlayService.localizedContext()
            override fun ensureHudOverlay(): FrameLayout? = this@FloatingOverlayService.ensureHudOverlay()
            override fun getHudOverlay(): FrameLayout? = hudOverlay
            override fun baseOverlayParams(
                width: Int,
                height: Int,
                notFocusable: Boolean,
                notTouchable: Boolean
            ): WindowManager.LayoutParams =
                this@FloatingOverlayService.baseOverlayParams(width, height, notFocusable, notTouchable)
            override fun addViewSafe(view: View, params: WindowManager.LayoutParams) =
                this@FloatingOverlayService.addViewSafe(view, params)
            override fun removeViewSafe(view: View?) = this@FloatingOverlayService.removeViewSafe(view)
            override fun hideSoftKeyboard(view: View?) = this@FloatingOverlayService.hideSoftKeyboard(view)
            override fun dismissActiveDialog() = this@FloatingOverlayService.dismissActiveDialog()
            override fun saveSlotData() = this@FloatingOverlayService.saveSlotData()
            override fun loadSlotData() = this@FloatingOverlayService.loadSlotData()
            override fun pushProfileToEngine() = this@FloatingOverlayService.pushProfileToEngine()
            override fun updateDisplayMetrics() = this@FloatingOverlayService.updateDisplayMetrics()
            override fun restoreKeyboardMapping() = this@FloatingOverlayService.restoreKeyboardMapping()
            override fun onEnterEditMode() {
                quickMenuController.dismissMenu()
                removeViewSafe(macroPickerOverlay); macroPickerOverlay = null
                quickMenuController.bubbleView?.visibility = View.GONE
            }
            override fun onExitEditModeToGame() {
                quickMenuController.bubbleView?.visibility = if (overlayHidden) View.GONE else View.VISIBLE
                scheduleBubbleAutoTuck()
            }
            override fun setCursorIconVisibility(visible: Boolean) = cursorController.setIconVisibility(visible)
            override fun ensureCursorOnTop(force: Boolean) = this@FloatingOverlayService.ensureCursorOnTop(force)
            override fun showMappingListDialog() = this@FloatingOverlayService.showMappingListDialog()
            override fun showFpsConfigDialog(pos: KeyPositionManager.KeyPosition) =
                this@FloatingOverlayService.showFpsConfigDialog(pos)
            override fun showJoystickConfigDialog(pos: KeyPositionManager.KeyPosition) =
                this@FloatingOverlayService.showJoystickConfigDialog(pos)
            override fun showMappedKeyDialog(pos: KeyPositionManager.KeyPosition, idx: Int) =
                this@FloatingOverlayService.showMappedKeyDialog(pos, idx)
            override fun showAutoTapDialog(entry: KeyPositionManager.AutoTapEntry, idx: Int) =
                this@FloatingOverlayService.showAutoTapDialog(entry, idx)
            override fun showMacroEditorDialog(entry: KeyPositionManager.MacroEntry, idx: Int) =
                this@FloatingOverlayService.showMacroEditorDialog(entry, idx)
            override fun showDelayEntryDialog(
                title: String,
                key: String,
                delay: Int,
                onSave: (String, Int) -> Unit,
                onDelete: () -> Unit
            ) = this@FloatingOverlayService.showDelayEntryDialog(title, key, delay, onSave, onDelete)
            override fun showKeyCaptureDialog(
                title: String,
                allowLeftClick: Boolean,
                onResult: (String) -> Unit
            ) = this@FloatingOverlayService.showKeyCaptureDialog(
                title,
                allowLeftClick = allowLeftClick,
                onCaptured = onResult
            )
            override fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onClick: () -> Unit): View =
                this@FloatingOverlayService.makeSafeHeaderDeleteButton(ctx, loc, onClick)
        })
    }

    private var editMode: Boolean
        get() = editorController.editMode
        set(value) { editorController.editMode = value }
    private var hintsVisible: Boolean
        get() = editorController.hintsVisible
        set(value) { editorController.hintsVisible = value }
    private var selectedWidgetTag: String?
        get() = editorController.selectedWidgetTag
        set(value) { editorController.selectedWidgetTag = value }

    private val quickMenuController by lazy {
        OverlayQuickMenuController(this, windowManager, mainHandler, palette, object : OverlayQuickMenuController.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override val screenHeight: Int get() = this@FloatingOverlayService.screenHeight
            override val inGame: Boolean get() = this@FloatingOverlayService.inGame
            override val isEditMode: Boolean get() = this@FloatingOverlayService.editMode
            override val isOverlayHidden: Boolean get() = this@FloatingOverlayService.overlayHidden
            override val isHintsVisible: Boolean get() = this@FloatingOverlayService.hintsVisible
            override fun baseOverlayParams(
                width: Int,
                height: Int,
                notFocusable: Boolean,
                notTouchable: Boolean
            ): WindowManager.LayoutParams =
                this@FloatingOverlayService.baseOverlayParams(width, height, notFocusable, notTouchable)
            override fun addViewSafe(view: View, params: WindowManager.LayoutParams) =
                this@FloatingOverlayService.addViewSafe(view, params)
            override fun removeViewSafe(view: View?) = this@FloatingOverlayService.removeViewSafe(view)
            override fun onEditClicked() = toggleEditMode(true)
            override fun onSettingsClicked() = showEngineSettingsDialog()
            override fun onCrosshairClicked() = showCrosshairDialog()
            override fun onMappingsClicked() = showMappingListDialog()
            override fun onToggleHintsClicked() {
                hintsVisible = !hintsVisible
                AppPreferences.setHintsVisible(this@FloatingOverlayService, targetPackage, hintsVisible)
                if (hintsVisible && AppPreferences.getOverlayOpacity(this@FloatingOverlayService, targetPackage) <= 0) {
                    AppPreferences.setOverlayOpacity(this@FloatingOverlayService, targetPackage, 50)
                }
                updateHintsOverlay()
                showOverlayToast(getString(if (hintsVisible) R.string.overlay_hints_on else R.string.overlay_hints_off))
            }
            override fun onResetAimClicked() {
                runCatching { ShizukuServiceManager.service?.prepareMappingSwitch() }
                runCatching { ShizukuServiceManager.service?.resetAimAfterMappingSwitch() }
                showOverlayToast(localizedContext().getString(R.string.overlay_quick_reset_done))
            }
            override fun onHideOverlayClicked() {
                overlayHidden = true
                AppPreferences.setFloatingBubbleHidden(this@FloatingOverlayService, targetPackage, true)
                applyOverlayVisibility()
                showOverlayToast(getString(R.string.overlay_hidden_toast))
            }
            override fun onExitClicked() = stopSelf()
        })
    }

    private val cursorController by lazy {
        OverlayCursorController(this, windowManager, mainHandler, object : OverlayCursorController.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val inGame: Boolean get() = this@FloatingOverlayService.inGame
            override val isMenuOpen: Boolean get() = quickMenuController.isMenuOpen
            override val isEditMode: Boolean get() = this@FloatingOverlayService.editMode
            override val topWindowSeq: Long get() = this@FloatingOverlayService.topWindowSeq
            override fun bumpTopWindowSeq(): Long = ++this@FloatingOverlayService.topWindowSeq
            override fun ensureHudOverlay(): FrameLayout? = this@FloatingOverlayService.ensureHudOverlay()
            override fun getHudOverlay(): FrameLayout? = hudOverlay
            override fun baseOverlayParams(
                width: Int,
                height: Int,
                notFocusable: Boolean,
                notTouchable: Boolean
            ): WindowManager.LayoutParams =
                this@FloatingOverlayService.baseOverlayParams(width, height, notFocusable, notTouchable)
            override fun addViewSafe(view: View, params: WindowManager.LayoutParams) =
                this@FloatingOverlayService.addViewSafe(view, params)
            override fun removeViewSafe(view: View?) = this@FloatingOverlayService.removeViewSafe(view)
        })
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

    private fun scheduleHotReload() {
        if (!inGame) return
        mainHandler.removeCallbacks(hotReloadRunnable)
        mainHandler.postDelayed(hotReloadRunnable, 400L)
    }

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            val dev = inputManager.getInputDevice(deviceId) ?: return
            if (!EvdevKeyMapper.isExternalMouseOrKeyboard(dev)) return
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
            checkBatteryStatus()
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
                        hudController.updateTouchWarning(touchBlocked, editMode || quickMenuController.isMenuOpen)
                    }
                }
            }
            mainHandler.postDelayed(this, 100L)
        }
    }

    private fun checkBatteryStatus() {
        val level = BypassChargingManager.readBatteryLevel(this)
        if (level <= 0) return

        if (BypassChargingManager.hasSavedActiveState(this) &&
            BypassChargingManager.shouldAutoRestoreForLowBattery(level)
        ) {
            lastLowBatteryWarnBucket = minOf(lastLowBatteryWarnBucket, BypassChargingManager.LOW_BATTERY_THRESHOLD)
            val appCtx = applicationContext
            bgExecutor.execute {
                if (BypassChargingManager.restore(appCtx)) {
                    mainHandler.post {
                        showOverlayToast(
                            localizedContext().getString(
                                R.string.bypass_charging_low_battery_restored,
                                BypassChargingManager.LOW_BATTERY_THRESHOLD
                            )
                        )
                    }
                }
            }
            return
        }

        if (level > 20 || BypassChargingManager.isCharging(this)) {
            lastLowBatteryWarnBucket = Int.MAX_VALUE
            return
        }

        if (!inGame) return
        val bucket = BypassChargingManager.lowBatteryWarningBucket(level)
        if (bucket < lastLowBatteryWarnBucket) {
            lastLowBatteryWarnBucket = bucket
            showOverlayToast(localizedContext().getString(R.string.low_battery_warning, level))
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
            if (EvdevKeyMapper.isExternalMouseOrKeyboard(dev)) knownPeripherals[id] = dev.name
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

    private fun startCursorChoreographer() = cursorController.startChoreographer()

    private fun stopCursorChoreographer() = cursorController.stopChoreographer()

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
        removeAllOverlayViews()
        restoreDisplayColorIfNeeded(detached = true)
        restoreLaunchOptionsIfNeeded(detached = true)
        runCatching { ShizukuServiceManager.service?.stopService() }
        bgExecutor.shutdownNow()
        hudController.shutdown()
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
        quickMenuController.onScreenSizeChanged()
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
            hudController.resetMonitoring()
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
            hudController.resetMonitoring()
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
        quickMenuController.clearOverlays()
        removeViewSafe(hudOverlay); hudOverlay = null
        editorController.clearOverlays()
        removeViewSafe(macroPickerOverlay); macroPickerOverlay = null
        cursorController.clearOverlays()
        hudController.clearOverlays()
        topWindowSeq = 0L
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
            val randomMode = AppPreferences.getRandomMode(this, targetPackage)
            svc.setRandomClickSettings(randomMode, 12)
            val joyRand = AppPreferences.getRandomJoystickLevel(this, targetPackage)
            svc.setRandomJoystickSettings(randomMode && joyRand > 0, joyRand)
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
        if (editMode) {
            saveSlotData()
        }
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
    private fun setupFloatingBubble() = quickMenuController.setupFloatingBubble()

    private fun scheduleBubbleAutoTuck() = quickMenuController.scheduleBubbleAutoTuck()

    private fun makeCardBg(
        fillColor: Int,
        radiusDp: Int = 0,
        strokeColor: Int = STROKE_SUBTLE,
        strokeDp: Int = 1
    ): GradientDrawable = palette.makeCardBg(fillColor, radiusDp, strokeColor, strokeDp)

    private fun makePillButton(
        ctx: Context,
        label: String,
        bgColor: Int = BG_ELEVATED,
        heightDp: Int = 44,
        radiusDp: Int = 0,
        strokeColor: Int = STROKE_SUBTLE,
        onClick: () -> Unit
    ): Button = palette.makePillButton(ctx, label, bgColor, heightDp, radiusDp, strokeColor, onClick)

    private fun makeDarkroomToggleRow(
        ctx: Context,
        label: String,
        initial: Boolean,
        onChanged: ((Boolean) -> Unit)? = null
    ): com.dha.axisforge.ui.overlay.OverlayThemePalette.ToggleRow =
        palette.makeToggleRow(ctx, label, initial, onChanged)

    private fun makeSectionHeader(ctx: Context, title: String): TextView =
        palette.makeSectionHeader(ctx, title)

    private fun makeStyledInput(
        ctx: Context,
        value: String,
        hintText: String,
        inputTypeFlags: Int = InputType.TYPE_CLASS_TEXT
    ): EditText = palette.makeStyledInput(ctx, value, hintText, inputTypeFlags)

    private fun toggleMenu() = quickMenuController.toggleMenu()

    // --- Hints Overlay (separate window from Editor) ---

    private fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int =
        editorController.resolveWidgetSizePx(pos, defaultPx)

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

    private fun updateHintsOverlay() = editorController.updateHintsOverlay()

    private fun toggleEditMode(enable: Boolean, save: Boolean = true) =
        editorController.toggleEditMode(enable, save)

    private fun rebuildEditorViews() = editorController.rebuildEditorViews()

    // --- Dialogs ---

    private fun showMappingListDialog() {
        if (editMode) {
            saveSlotData()
        }
        val host = object : com.dha.axisforge.ui.overlay.OverlayMappingListDialog.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override fun showManagedDialog(dlg: AlertDialog) = this@FloatingOverlayService.showManagedDialog(dlg)
            override fun dismissActiveDialog() = this@FloatingOverlayService.dismissActiveDialog()
            override fun showKeyCaptureDialog(
                title: String,
                allowLeftClick: Boolean,
                onClear: (() -> Unit)?,
                onCaptured: (String) -> Unit
            ) = this@FloatingOverlayService.showKeyCaptureDialog(
                title = title,
                allowLeftClick = allowLeftClick,
                onClear = onClear,
                onCaptured = onCaptured
            )
            override fun switchSlot(slot: Int) = this@FloatingOverlayService.switchSlot(slot)
            override fun pushProfileToEngine() = this@FloatingOverlayService.pushProfileToEngine()
            override fun onActiveSlotRenamed() {
                this@FloatingOverlayService.pushProfileToEngine()
                setupHudStatusOverlay()
            }
            override fun onSlotDeleted(slot: Int) {
                this@FloatingOverlayService.activeSlot = AppPreferences.getActiveSlot(
                    this@FloatingOverlayService,
                    this@FloatingOverlayService.targetPackage
                )
                loadSlotData()
                this@FloatingOverlayService.pushProfileToEngine()
                if (editMode) {
                    selectedWidgetTag = null
                    rebuildEditorViews()
                } else {
                    updateHintsOverlay()
                }
                setupHudStatusOverlay()
            }
            override fun showOverlayToast(message: String) = this@FloatingOverlayService.showOverlayToast(message)
        }
        com.dha.axisforge.ui.overlay.OverlayMappingListDialog.show(dialogContext(), localizedContext(), palette, host)
    }

    /**
     * Safe 2-tap delete control placed in widget dialog headers (away from Save/Cancel).
     * First tap arms a 3-second danger confirmation state ("Delete?" / "Xóa?"); second tap deletes.
     */
    private fun makeSafeHeaderDeleteButton(
        ctx: Context,
        loc: Context,
        onConfirmedDelete: () -> Unit
    ): View = palette.makeSafeHeaderDeleteButton(ctx, loc, mainHandler, onConfirmedDelete)

    private val keyConfigHost: com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.Host =
        object : com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int =
                this@FloatingOverlayService.resolveWidgetSizePx(pos, defaultPx)
            override fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onDelete: () -> Unit): View =
                this@FloatingOverlayService.makeSafeHeaderDeleteButton(ctx, loc, onDelete)
            override fun showManagedDialog(dlg: AlertDialog) = this@FloatingOverlayService.showManagedDialog(dlg)
            override fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit) =
                this@FloatingOverlayService.showKeyCaptureDialog(title, onCaptured = onCaptured)
            override fun pushProfileToEngine() = this@FloatingOverlayService.pushProfileToEngine()
            override fun onWidgetChanged() = rebuildEditorViews()
            override fun onDeletePositionAt(idx: Int) {
                if (idx in positions.indices) positions.removeAt(idx)
                selectedWidgetTag = null
                rebuildEditorViews()
            }
            override fun onDeletePosition(pos: KeyPositionManager.KeyPosition) {
                positions.remove(pos)
                selectedWidgetTag = null
                rebuildEditorViews()
            }
            override fun onDeleteAutoTapAt(idx: Int) {
                if (idx in autoTaps.indices) autoTaps.removeAt(idx)
                selectedWidgetTag = null
                rebuildEditorViews()
            }
        }

    private val keyCaptureHost: com.dha.axisforge.ui.overlay.OverlayKeyCaptureDialog.Host =
        object : com.dha.axisforge.ui.overlay.OverlayKeyCaptureDialog.Host {
            override val mainHandler: Handler get() = this@FloatingOverlayService.mainHandler
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override val screenHeight: Int get() = this@FloatingOverlayService.screenHeight
            override fun getKeyCaptureDialog(): AlertDialog? = keyCaptureDialog
            override fun setKeyCaptureDialog(dlg: AlertDialog?) { keyCaptureDialog = dlg }
            override fun dismissKeyCaptureDialog() = this@FloatingOverlayService.dismissKeyCaptureDialog()
            override fun ensureCursorOnTop(force: Boolean) = this@FloatingOverlayService.ensureCursorOnTop(force)
            override fun setMacroPickerOverlay(view: View?, params: WindowManager.LayoutParams?) {
                macroPickerOverlay = view
                if (view != null && params != null) addViewSafe(view, params)
            }
            override fun clearMacroPickerOverlay() {
                removeViewSafe(macroPickerOverlay)
                macroPickerOverlay = null
            }
            override fun baseOverlayParams(
                width: Int,
                height: Int,
                notFocusable: Boolean,
                notTouchable: Boolean
            ): WindowManager.LayoutParams =
                this@FloatingOverlayService.baseOverlayParams(width, height, notFocusable, notTouchable)
        }

    private fun showMappedKeyDialog(pos: KeyPositionManager.KeyPosition, idx: Int) =
        com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.showMappedKeyDialog(
            dialogContext(), localizedContext(), palette, keyConfigHost, pos, idx
        )

    private fun showKeyCaptureDialog(
        title: String,
        allowLeftClick: Boolean = true,
        onClear: (() -> Unit)? = null,
        onCaptured: (String) -> Unit
    ) = com.dha.axisforge.ui.overlay.OverlayKeyCaptureDialog.showKeyCaptureDialog(
        dialogContext(), localizedContext(), palette, keyCaptureHost, title, allowLeftClick, onClear, onCaptured
    )

    private fun showFpsConfigDialog(pos: KeyPositionManager.KeyPosition) {
        val host = object : com.dha.axisforge.ui.overlay.OverlayFpsConfigDialog.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override val activeSlot: Int get() = this@FloatingOverlayService.activeSlot
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int =
                this@FloatingOverlayService.resolveWidgetSizePx(pos, defaultPx)
            override fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onDelete: () -> Unit): View =
                this@FloatingOverlayService.makeSafeHeaderDeleteButton(ctx, loc, onDelete)
            override fun showManagedDialog(dlg: AlertDialog) = this@FloatingOverlayService.showManagedDialog(dlg)
            override fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit) =
                this@FloatingOverlayService.showKeyCaptureDialog(title, onCaptured = onCaptured)
            override fun onDeleteFpsWidget(pos: KeyPositionManager.KeyPosition) {
                positions.remove(pos)
                selectedWidgetTag = null
                rebuildEditorViews()
            }
            override fun onFpsConfigSaved() {
                updateCrosshairVisibility()
                pushProfileToEngine()
                rebuildEditorViews()
            }
        }
        com.dha.axisforge.ui.overlay.OverlayFpsConfigDialog.show(dialogContext(), localizedContext(), palette, host, pos)
    }

    private fun showJoystickConfigDialog(pos: KeyPositionManager.KeyPosition) =
        com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.showJoystickConfigDialog(
            dialogContext(), localizedContext(), palette, keyConfigHost, pos
        )

    private fun showAutoTapDialog(entry: KeyPositionManager.AutoTapEntry, idx: Int) =
        com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.showAutoTapDialog(
            dialogContext(), localizedContext(), palette, keyConfigHost, entry, idx
        )

    private fun showMacroEditorDialog(
        entry: KeyPositionManager.MacroEntry,
        idx: Int,
        draftScript: String? = null,
        draftCursorPos: Int? = null,
        draftKey: String? = null,
        draftTab: Int = 0
    ) {
        val host = object : com.dha.axisforge.ui.overlay.OverlayMacroDialog.Host {
            override val screenWidth: Int get() = this@FloatingOverlayService.screenWidth
            override val screenHeight: Int get() = this@FloatingOverlayService.screenHeight
            override val mainHandler: Handler get() = this@FloatingOverlayService.mainHandler
            override fun showManagedDialog(dlg: AlertDialog) = this@FloatingOverlayService.showManagedDialog(dlg)
            override fun dismissActiveDialog() = this@FloatingOverlayService.dismissActiveDialog()
            override fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit) =
                this@FloatingOverlayService.showKeyCaptureDialog(title, onCaptured = onCaptured)
            override fun startMacroPositionPicker(onPicked: (Int, Int) -> Unit, onCancelled: () -> Unit) =
                this@FloatingOverlayService.startMacroPositionPicker(onPicked, onCancelled)
            override fun onDeleteMacro(idx: Int) {
                if (idx in macros.indices) macros.removeAt(idx)
                selectedWidgetTag = null
                rebuildEditorViews()
            }
            override fun onMacroSaved() {
                rebuildEditorViews()
            }
        }
        com.dha.axisforge.ui.overlay.OverlayMacroDialog.show(
            ctx = dialogContext(),
            loc = localizedContext(),
            palette = palette,
            host = host,
            entry = entry,
            idx = idx,
            draftScript = draftScript,
            draftCursorPos = draftCursorPos,
            draftKey = draftKey,
            draftTab = draftTab
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun startMacroPositionPicker(
        onPicked: (Int, Int) -> Unit,
        onCancelled: () -> Unit
    ) = com.dha.axisforge.ui.overlay.OverlayKeyCaptureDialog.startMacroPositionPicker(
        this, localizedContext(), palette, keyCaptureHost, onPicked, onCancelled
    )

    private fun showDelayEntryDialog(
        title: String,
        currentKey: String,
        currentMs: Int,
        onSave: (String, Int) -> Unit,
        onDelete: () -> Unit
    ) = com.dha.axisforge.ui.overlay.OverlayKeyConfigDialogs.showDelayEntryDialog(
        dialogContext(), localizedContext(), palette, keyConfigHost, title, currentKey, currentMs, onSave, onDelete
    )

    private fun showEngineSettingsDialog() {
        val host = object : com.dha.axisforge.ui.overlay.OverlayEngineSettingsDialog.Host {
            override val targetPackage: String get() = this@FloatingOverlayService.targetPackage
            override fun showManagedDialog(dlg: AlertDialog) = this@FloatingOverlayService.showManagedDialog(dlg)
            override fun showKeyCaptureDialog(
                title: String,
                allowLeftClick: Boolean,
                onCaptured: (String) -> Unit
            ) = this@FloatingOverlayService.showKeyCaptureDialog(
                title = title,
                allowLeftClick = allowLeftClick,
                onCaptured = onCaptured
            )
            override fun setSystemPointerLocation(enabled: Boolean) =
                this@FloatingOverlayService.setSystemPointerLocation(enabled)
            override fun onSettingsSaved(hintsVisibleOverride: Boolean?) {
                setupHudStatusOverlay()
                pushProfileToEngine()
                if (hintsVisibleOverride != null) {
                    hintsVisible = hintsVisibleOverride
                    AppPreferences.setHintsVisible(this@FloatingOverlayService, targetPackage, hintsVisibleOverride)
                }
                updateHintsOverlay()
            }
        }
        com.dha.axisforge.ui.overlay.OverlayEngineSettingsDialog.show(dialogContext(), localizedContext(), palette, host)
    }

    private fun showCrosshairDialog() {
        com.dha.axisforge.ui.overlay.OverlayCrosshairDialog.show(
            serviceContext = this,
            dialogCtx = dialogContext(),
            loc = localizedContext(),
            palette = palette,
            targetPackage = targetPackage,
            onSaved = { setupCrosshairOverlay() },
            showManagedDialog = ::showManagedDialog
        )
    }

    // --- Auxiliary Overlays ---

    private fun setupCursorOverlay() = cursorController.setupCursorOverlay()

    private fun updateCrosshairVisibility() = cursorController.updateCrosshairVisibility()

    private fun setupCrosshairOverlay() = cursorController.setupCrosshairOverlay()

    private fun setSystemPointerLocation(enabled: Boolean) {
        val value = if (enabled) 1 else 0
        bgExecutor.execute {
            runCatching {
                ShizukuServiceManager.service?.executeCommand("settings put system pointer_location $value")
            }
        }
    }

    private fun setupHudStatusOverlay() = hudController.setupHudStatusOverlay()

    private fun showOverlayToast(message: String) = hudController.showOverlayToast(message)

    private fun applyOverlayVisibility() {
        quickMenuController.applyVisibility()
        updateCrosshairVisibility()
        hudController.onInGameVisibilityChanged(inGame)
        if (!inGame) {
            cursorController.hideCursorImmediate()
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

    private fun scheduleCursorElevate() = cursorController.scheduleCursorElevate()

    private fun ensureCursorOnTop(force: Boolean = false) = cursorController.ensureCursorOnTop(force)

    private fun addViewSafe(view: View, params: WindowManager.LayoutParams) {
        runCatching {
            windowManager.addView(view, params)
            if (view === cursorController.cursorView) {
                cursorController.cursorWindowSeq = topWindowSeq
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
}

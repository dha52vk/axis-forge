package com.dha.axisforge.service

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.dha.axisforge.IVDMapperService
import com.dha.axisforge.model.KeyMapProfile
import com.dha.axisforge.NativeInputGrabber
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.engine.MacroEngine
import com.dha.axisforge.model.KeyActionType
import com.dha.axisforge.model.MappedKey
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService implementation matching com.dha.axisforge.a 1:1.
 * Runs in the Shizuku shell/root process, grabs raw /dev/input/event* devices via
 * libvdmaper_input.so, and translates evdev events into multi-touch MotionEvents.
 */
class VDMapperServiceImpl @androidx.annotation.Keep constructor() :
    IVDMapperService.Stub(), NativeInputGrabber.Listener, MacroEngine.Callbacks {

    private var serviceContext: android.content.Context? = null

    @androidx.annotation.Keep
    constructor(context: android.content.Context) : this() {
        serviceContext = context
        densityDpi = context.resources.displayMetrics.densityDpi.takeIf { it > 0 } ?: 420
    }

    companion object {
        private const val TAG = "VDMapperService"
        private const val PTR_VIRTUAL_MOUSE = 0L
        private const val PTR_JOYSTICK = 1L
        private const val PTR_FPS_AIM = 2L
        private const val PTR_FPS_ONE_SHOT = 500L
        private const val PTR_SWIPE_BASE = 520L
        private const val PTR_KEY_BASE = 1000L
        private const val PTR_AUTO_TAP_BASE = 200L
        private const val PTR_RADIAL_BASE = 300L
        private const val PTR_RELEASE_TAP_BASE = 350L
        private const val PTR_MACRO_BASE = 400L
    }

    private val handlerThread = HandlerThread("VDM-Engine").apply { start() }
    private val handler = Handler(handlerThread.looper)
    private val imeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VDM-ImeCheck").apply { isDaemon = true }
    }
    private val swipeExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "VDM-Swipe").apply { isDaemon = true }
    }
    private val imeCheckInFlight = AtomicBoolean(false)

    private val injector = MultiTouchInjector()
    private val grabber = NativeInputGrabber(this)
    private val macroEngine = MacroEngine(this)

    @Volatile private var active = false
    @Volatile private var authorized = true
    @Volatile private var paused = false
    @Volatile private var inputDisabled = false
    @Volatile private var typingMode = false
    @Volatile private var diagnosticsEnabled = false
    @Volatile private var screenWidth = 1080
    @Volatile private var screenHeight = 2400
    @Volatile private var densityDpi = 420
    @Volatile private var displayId = 0

    @Volatile private var profile: KeyMapProfile = KeyMapProfile()

    // Virtual mouse & FPS Aim state
    @Volatile private var fpsMode = false
    @Volatile private var mouseDown = false
    @Volatile private var mouseX = 540f
    @Volatile private var mouseY = 1200f
    @Volatile private var mouseSensScale = 1.0f
    @Volatile private var cursorAreaMode = 0

    @Volatile private var physicalTouching = false
    @Volatile private var touchWarningActive = false

    // Randomization
    @Volatile private var randomClickEnabled = false
    @Volatile private var randomClickRadius = 0

    private val foregroundTracker = ForegroundWindowTracker(
        serviceContextProvider = { serviceContext },
        executeShell = { cmd -> executeCommand(cmd) }
    )

    private val joystickController = JoystickController(
        pointerId = PTR_JOYSTICK,
        injector = injector,
        handler = handler,
        isActive = { active },
        isPhysicalTouching = { physicalTouching },
        configProvider = { profile.joystick },
        applyRandomOffset = { x, y, enabled, radius -> applyRandomOffset(x, y, enabled, radius) }
    )

    private val fpsAimController = FpsAimController(
        pointerId = PTR_FPS_AIM,
        injector = injector,
        handler = handler,
        canRecenter = { active && !paused && !inputDisabled && !physicalTouching },
        isFpsMode = { fpsMode },
        isFireHeld = { pressedKeys.contains("BTN_LEFT") },
        hasActiveRadials = { activeRadials.isNotEmpty() },
        configProvider = { profile.fpsCamera },
        screenSizeProvider = { screenWidth to screenHeight },
        densityDpiProvider = { densityDpi }
    )

    // Raw capture for keymap editor
    @Volatile private var capturingKey = false
    @Volatile private var capturedRawKey: String? = null
    @Volatile private var rawMouseDx = 0
    @Volatile private var rawMouseDy = 0
    @Volatile private var rawMouseClicked = false

    // Packed control events
    private var evOverlayToggle = false
    private var evMouseClick = false
    private var evSecondary = false
    private var evMappingTarget = 0

    // Key & loop tracking
    private val pointerLock = Any()
    private val autoTapPtrSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val radialPtrSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val swipePtrSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val activeKeyPointers = ConcurrentHashMap<Long, Pair<Float, Float>>()
    private val autoTapFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeRadials = ConcurrentHashMap<String, RadialState>()
    private val scrollReleaseRunnables = ConcurrentHashMap<String, Runnable>()
    private val pressedKeys = ConcurrentHashMap.newKeySet<String>()
    private val diagBuffer = ArrayDeque<String>(256)

    private data class RadialState(
        val pointerId: Long,
        val startTimeMs: Long,
        val delayMs: Int,
        var curX: Float,
        var curY: Float,
        val restoredFpsAfter: Boolean
    )

    private val resumeAfterTouchRunnable = Runnable {
        resumeHeldInputsAfterPhysicalTouch()
    }

    private val regrabRunnable = Runnable {
        if (!active) return@Runnable
        releaseAllHeldInputs()
        grabber.stop()
        val grabbed = grabber.start()
        grabber.setPollingRate(profile.fpsCamera.mousePollingRate)
        grabber.setTypingMode(typingMode)
        logDiag("hotReload regrabbed=$grabbed typingMode=$typingMode")
    }

    private val imeCheckRunnable = object : Runnable {
        override fun run() {
            if (!active) return
            if (!capturingKey && !paused && !inputDisabled && imeCheckInFlight.compareAndSet(false, true)) {
                imeExecutor.execute {
                    val shouldType = runCatching { foregroundTracker.detectImeVisible() }.getOrDefault(false)
                    imeCheckInFlight.set(false)
                    if (!active || capturingKey) return@execute
                    if (shouldType != typingMode) {
                        typingMode = shouldType
                        grabber.setTypingMode(shouldType)
                        if (shouldType) {
                            releaseAllHeldInputs()
                        }
                        logDiag("IME typingMode=$shouldType")
                    }
                }
            }
            handler.postDelayed(this, 1500L)
        }
    }

    // --- IVDMapperService implementation ---

    override fun destroy() {
        stopService()
        injector.shutdown()
        imeExecutor.shutdownNow()
        swipeExecutor.shutdownNow()
        handlerThread.quitSafely()
        exitProcess(0)
    }

    override fun executeCommand(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            proc.waitFor()
            out.trimEnd()
        } catch (t: Throwable) {
            "ERROR: ${t.message}"
        }
    }

    override fun isActive(): Boolean = active

    override fun startService(profileJson: String?, width: Int, height: Int): Boolean {
        screenWidth = width.coerceAtLeast(1)
        screenHeight = height.coerceAtLeast(1)
        if (!profileJson.isNullOrBlank()) {
            runCatching { profile = KeyMapProfile.fromJsonString(profileJson) }
        }
        if (profile.fpsCamera.displayDensityDpi > 0) {
            densityDpi = profile.fpsCamera.displayDensityDpi
        }
        mouseSensScale = profile.virtualMouse.sensitivity.coerceIn(0.1f, 10f)
        if (active) {
            mouseX = mouseX.coerceIn(0f, screenWidth.toFloat())
            mouseY = mouseY.coerceIn(0f, screenHeight.toFloat())
            handler.removeCallbacks(regrabRunnable)
            releaseAllHeldInputs()
            grabber.stop()
            val grabbed = grabber.start()
            grabber.setPollingRate(profile.fpsCamera.mousePollingRate)
            grabber.setTypingMode(typingMode)
            active = grabbed >= 0
            logDiag("startService(reload) w=$screenWidth h=$screenHeight grabbed=$grabbed active=$active")
            return active
        }
        mouseX = (profile.virtualMouse.startX.takeIf { it > 0 } ?: (screenWidth / 2)).toFloat()
        mouseY = (profile.virtualMouse.startY.takeIf { it > 0 } ?: (screenHeight / 2)).toFloat()
        grabber.setPollingRate(profile.fpsCamera.mousePollingRate)

        val grabbed = grabber.start()
        active = grabbed >= 0
        logDiag("startService w=$screenWidth h=$screenHeight grabbed=$grabbed active=$active")
        handler.removeCallbacks(imeCheckRunnable)
        handler.postDelayed(imeCheckRunnable, 1000L)
        return active
    }

    override fun stopService() {
        active = false
        physicalTouching = false
        touchWarningActive = false
        handler.removeCallbacks(resumeAfterTouchRunnable)
        fpsAimController.cancelPendingRecenter()
        handler.removeCallbacks(regrabRunnable)
        handler.removeCallbacks(imeCheckRunnable)
        releaseAllHeldInputs()
        injector.cancelAll()
        grabber.stop()
        logDiag("stopService")
    }

    override fun updateProfile(profileJson: String?) {
        if (profileJson.isNullOrBlank()) return
        runCatching {
            val next = KeyMapProfile.fromJsonString(profileJson)
            releaseAllHeldInputs()
            profile = next
            if (profile.fpsCamera.displayDensityDpi > 0) {
                densityDpi = profile.fpsCamera.displayDensityDpi
            }
            grabber.setPollingRate(profile.fpsCamera.mousePollingRate)
            logDiag("updateProfile slot=${profile.name} keys=${profile.keys.size} dpi=$densityDpi")
        }.onFailure {
            Log.w(TAG, "updateProfile failed: ${it.message}")
        }
    }

    override fun updateVirtualMouse(x: Float, y: Float) {
        mouseX = x.coerceIn(0f, screenWidth.toFloat())
        mouseY = y.coerceIn(0f, screenHeight.toFloat())
    }

    override fun injectVirtualMouseClick() {
        val (rx, ry) = applyRandomOffset(mouseX, mouseY, randomClickEnabled, randomClickRadius)
        injector.down(PTR_VIRTUAL_MOUSE, rx, ry)
        handler.postDelayed({ injector.up(PTR_VIRTUAL_MOUSE, rx, ry) }, 35L)
    }

    override fun moveVirtualMouse(dx: Float, dy: Float) {
        mouseX = (mouseX + dx * mouseSensScale).coerceIn(0f, screenWidth.toFloat())
        mouseY = (mouseY + dy * mouseSensScale).coerceIn(0f, screenHeight.toFloat())
    }

    override fun injectFpsCamera(dx: Float, dy: Float) {
        val cfg = profile.fpsCamera
        val invX = if (cfg.invertX) -1f else 1f
        val invY = if (cfg.invertY) -1f else 1f
        val ax = cfg.centerX.takeIf { it > 0 }?.toFloat() ?: (screenWidth * 0.72f)
        val ay = cfg.centerY.takeIf { it > 0 }?.toFloat() ?: (screenHeight * 0.5f)
        injector.down(PTR_FPS_ONE_SHOT, ax, ay)
        injector.move(PTR_FPS_ONE_SHOT, ax + dx * invX, ay + dy * invY)
        injector.up(PTR_FPS_ONE_SHOT, ax + dx * invX, ay + dy * invY)
    }

    override fun updateJoystick(x: Float, y: Float) {
        val cfg = profile.joystick
        val cx = cfg.centerX.toFloat()
        val cy = cfg.centerY.toFloat()
        val radius = cfg.radius.coerceAtLeast(1).toFloat()
        val dx = x - cx
        val dy = y - cy
        if (hypot(dx, dy) > radius * cfg.deadZone) {
            val nx = dx / radius
            val ny = dy / radius
            joystickController.setDirection(cfg.keyUp, ny < -0.5f)
            joystickController.setDirection(cfg.keyDown, ny > 0.5f)
            joystickController.setDirection(cfg.keyLeft, nx < -0.5f)
            joystickController.setDirection(cfg.keyRight, nx > 0.5f)
        } else {
            releaseJoystick()
        }
    }

    override fun releaseJoystick() {
        joystickController.reset()
    }

    override fun beginRawKeyCapture() {
        capturedRawKey = null
        capturingKey = true
        if (!active) {
            runCatching { grabber.start() }
        }
        // Ensure keyboards are grabbed so EV_KEY capture always works even if IME was open
        typingMode = false
        grabber.setTypingMode(false)
    }

    override fun takeCapturedRawKey(): String? {
        val k = capturedRawKey
        if (k != null) {
            capturedRawKey = null
            capturingKey = false
        }
        return k
    }

    override fun cancelRawKeyCapture() {
        capturingKey = false
        capturedRawKey = null
    }

    override fun takeRawMouseDelta(): String {
        val dx = rawMouseDx
        val dy = rawMouseDy
        rawMouseDx = 0
        rawMouseDy = 0
        return "$dx,$dy"
    }

    override fun takeRawMouseClick(): Boolean {
        val c = rawMouseClicked
        rawMouseClicked = false
        return c
    }

    override fun updateScreenSize(width: Int, height: Int) {
        screenWidth = width.coerceAtLeast(1)
        screenHeight = height.coerceAtLeast(1)
    }

    override fun takeOverlayToggle(): Boolean = synchronized(this) {
        val v = evOverlayToggle
        evOverlayToggle = false
        v
    }

    override fun setInputDisabled(disabled: Boolean) {
        inputDisabled = disabled
        if (disabled) {
            releaseAllHeldInputs()
        }
    }

    override fun setTypingMode(enabled: Boolean) {
        typingMode = enabled
        grabber.setTypingMode(enabled)
        if (enabled) {
            releaseAllHeldInputs()
        }
        logDiag("setTypingMode($enabled)")
    }

    override fun setMapperPaused(paused: Boolean) {
        this.paused = paused
        if (paused) {
            releaseAllHeldInputs()
        }
    }

    private fun releaseAllHeldInputs() {
        scrollReleaseRunnables.values.forEach { handler.removeCallbacks(it) }
        scrollReleaseRunnables.clear()
        macroEngine.stopAll()
        autoTapFlags.values.forEach { it.set(false) }
        autoTapFlags.clear()
        activeRadials.values.forEach { injector.up(it.pointerId, it.curX, it.curY) }
        activeRadials.clear()
        synchronized(pointerLock) {
            val toRelease = activeKeyPointers.entries.toList()
            activeKeyPointers.clear()
            toRelease.forEach { (ptrId, pos) ->
                injector.up(ptrId, pos.first, pos.second)
            }
        }
        releaseVirtualMouseIfDown()
        pressedKeys.clear()
        fpsAimController.resetAds()
        joystickController.reset()
        joystickController.clearShift()
        fpsAimController.liftAimPointer()
    }

    override fun isMapperPaused(): Boolean = paused

    override fun setPollingRate(hz: Int) {
        grabber.setPollingRate(hz)
    }

    override fun setRandomClickSettings(enabled: Boolean, radiusPx: Int) {
        randomClickEnabled = enabled
        randomClickRadius = radiusPx.coerceIn(0, 80)
    }

    override fun setRandomJoystickSettings(enabled: Boolean, radiusPx: Int) {
        joystickController.setRandomSettings(enabled, radiusPx)
    }

    override fun setShiftWasdMode(enabled: Boolean) {
        joystickController.shiftWasdMode = enabled
    }

    override fun setCursorAreaMode(mode: Int) {
        cursorAreaMode = mode
    }

    override fun takeMappingSwitch(): Boolean = synchronized(this) {
        val switched = evMappingTarget > 0 || evSecondary
        evSecondary = false
        switched
    }

    override fun takeMappingTarget(): Int = synchronized(this) {
        val t = evMappingTarget
        evMappingTarget = 0
        t
    }

    override fun armGate(key: String?, b1: Boolean, b2: Boolean, b3: Boolean): Int {
        authorized = true
        return 0xff
    }

    override fun setMouseSensitivity(sens: Int) {
        mouseSensScale = (sens.coerceIn(1, 100) / 10f)
    }

    override fun takeVirtualMouseStatePacked(): Long {
        val downBit = if (mouseDown) Long.MIN_VALUE else 0L
        val xBits = (mouseX.toInt().coerceAtLeast(0).toLong() and 0x7fffffffL) shl 32
        val yBits = (mouseY.toInt().coerceAtLeast(0).toLong() and 0x7fffffffL) shl 1
        val fpsBit = if (fpsMode) 1L else 0L
        return downBit or xBits or yBits or fpsBit
    }

    override fun getForegroundPackage(): String {
        if (!authorized) return ""
        return foregroundTracker.getForegroundPackage(displayId)
    }

    override fun takeControlEventsPacked(): Long = synchronized(this) {
        var packed = 0L
        if (evOverlayToggle) packed = packed or 1L
        if (evMouseClick) packed = packed or 2L
        if (evSecondary) packed = packed or 4L
        if (physicalTouching || touchWarningActive) packed = packed or 8L
        packed = packed or ((evMappingTarget.toLong() and 0xffffffffL) shl 32)
        evOverlayToggle = false
        evMouseClick = false
        evSecondary = false
        evMappingTarget = 0
        packed
    }

    override fun updateDisplayId(displayId: Int) {
        this.displayId = displayId
        injector.displayId = displayId
    }

    override fun getForegroundDisplayId(pkg: String?): Int =
        foregroundTracker.getForegroundDisplayId(pkg)

    override fun resetAimAfterMappingSwitch() {
        fpsAimController.liftAimPointer()
        if (fpsMode && profile.fpsCamera.enabled) {
            fpsAimController.ensureAimDown()
        }
    }

    override fun prepareMappingSwitch() {
        releaseAllHeldInputs()
    }

    override fun setFpsMode(enabled: Boolean) {
        if (fpsMode == enabled) return
        fpsMode = enabled
        if (!fpsMode) {
            fpsAimController.resetAds()
            // Release any mapped BTN_LEFT fire/hold touch before switching to virtual cursor mode
            releaseMappedPointersForKey("BTN_LEFT")
            fpsAimController.liftAimPointer()
            if (profile.fpsCamera.cursorRestoreMode == 0) {
                mouseX = screenWidth / 2f
                mouseY = screenHeight / 2f
            }
        } else {
            // Release any held virtual-mouse touch before entering FPS Look
            releaseVirtualMouseIfDown()
            if (profile.fpsCamera.enabled) {
                fpsAimController.ensureAimDown()
            }
        }
    }

    override fun setSupportDiagnosticsEnabled(enabled: Boolean) {
        diagnosticsEnabled = enabled
    }

    override fun getSupportDiagnosticsSnapshot(): String = synchronized(diagBuffer) {
        val liveLine = "LIVE|slots=${injector.activeSlotCount()}|held=${pressedKeys.size}|macros=${macroEngine.activeRunCount()}|fps=${if (fpsMode) 1 else 0}|phys=${if (physicalTouching) 1 else 0}|paused=${if (paused) 1 else 0}"
        val header = "$liveLine\nuid=${android.os.Process.myUid()}"
        if (diagBuffer.isEmpty()) header else "$header\n${diagBuffer.joinToString("\n")}"
    }

    // --- NativeInputGrabber.Listener ---

    override fun onRawEvdevEvent(type: Int, code: Int, value: Int) {
        if (type == 2 && code == 8) { // REL_WHEEL
            val scrollKey = if (value > 0) "SCROLL_UP" else if (value < 0) "SCROLL_DOWN" else return
            if (capturingKey) {
                capturedRawKey = scrollKey
                return
            }
            if (!paused && !inputDisabled) {
                scrollReleaseRunnables.remove(scrollKey)?.let { prev ->
                    handler.removeCallbacks(prev)
                    handleKeyEvent(scrollKey, false)
                }
                handleKeyEvent(scrollKey, true)
                lateinit var releaseTask: Runnable
                releaseTask = Runnable {
                    scrollReleaseRunnables.remove(scrollKey, releaseTask)
                    handleKeyEvent(scrollKey, false)
                }
                scrollReleaseRunnables[scrollKey] = releaseTask
                handler.postDelayed(releaseTask, 30L)
            }
            return
        }

        if (type != 1) return // EV_KEY only
        if (value == 2) return // ignore auto-repeat

        val keyName = EvdevKeyMapper.evdevToKeyName(code) ?: return
        val pressed = value == 1

        if (capturingKey && pressed) {
            capturedRawKey = keyName
            return
        }

        if (pressed && keyName == "BTN_LEFT") {
            rawMouseClicked = true
        }

        if (inputDisabled) {
            if (!pressed) releaseKeyStateIfHeld(keyName)
            return
        }

        // Global hotkeys work even while paused
        if (pressed && profile.hideOverlayKey.isNotEmpty() &&
            EvdevKeyMapper.normalize(profile.hideOverlayKey) == keyName
        ) {
            synchronized(this) { evOverlayToggle = true }
            return
        }
        if (pressed && profile.mapperToggleKey.isNotEmpty() &&
            EvdevKeyMapper.normalize(profile.mapperToggleKey) == keyName
        ) {
            setMapperPaused(!paused)
            return
        }
        if (profile.resetAimKey.isNotEmpty() &&
            EvdevKeyMapper.normalize(profile.resetAimKey) == keyName
        ) {
            if (pressed) {
                prepareMappingSwitch()
                resetAimAfterMappingSwitch()
            }
            return
        }
        if (pressed && profile.mappingSwitchKey.isNotEmpty() &&
            EvdevKeyMapper.normalize(profile.mappingSwitchKey) == keyName
        ) {
            synchronized(this) { evSecondary = true }
            return
        }
        if (pressed && profile.slotSwitchKeys.isNotEmpty()) {
            val matchedSlot = profile.slotSwitchKeys.entries.firstOrNull { (_, raw) ->
                raw.isNotEmpty() && EvdevKeyMapper.normalize(raw) == keyName
            }?.key
            if (matchedSlot != null && matchedSlot > 0) {
                synchronized(this) {
                    evMappingTarget = matchedSlot
                    evSecondary = true
                }
                return
            }
        }

        if (paused) {
            if (keyName == "BTN_LEFT" && !inputDisabled && !capturingKey) {
                if (pressed) {
                    mouseDown = true
                    injector.down(PTR_VIRTUAL_MOUSE, mouseX, mouseY)
                } else {
                    releaseVirtualMouseIfDown()
                    releaseMappedPointersForKey("BTN_LEFT")
                }
                return
            }
            if (!pressed) releaseKeyStateIfHeld(keyName)
            return
        }
        handleKeyEvent(keyName, pressed)
    }

    private fun releaseVirtualMouseIfDown() {
        if (mouseDown) {
            mouseDown = false
            injector.up(PTR_VIRTUAL_MOUSE, mouseX, mouseY)
        }
    }

    private fun releaseMappedPointersForKey(rawKey: String) {
        val key = EvdevKeyMapper.normalize(rawKey)
        autoTapFlags.remove(key)?.set(false)
        activeRadials.remove(key)?.let { state ->
            injector.up(state.pointerId, state.curX, state.curY)
        }
        profile.macros.firstOrNull { EvdevKeyMapper.normalize(it.key) == key }?.let { m ->
            macroEngine.onMacroKeyUp(key, m.text)
        }
        profile.keys
            .filter { EvdevKeyMapper.normalize(it.keyCode) == key }
            .take(5)
            .forEachIndexed { idx, mk ->
                if (mk.actionType == KeyActionType.TAP || mk.actionType == KeyActionType.HOLD) {
                    val ptrId = PTR_KEY_BASE + (((key.hashCode() and 0x7fffffff) % 10000).toLong() * 10L) + idx
                    synchronized(pointerLock) {
                        activeKeyPointers.remove(ptrId)?.let { prev ->
                            injector.up(ptrId, prev.first, prev.second)
                        }
                    }
                }
            }
    }

    private fun releaseKeyStateIfHeld(rawKey: String) {
        val key = EvdevKeyMapper.normalize(rawKey)
        pressedKeys.remove(key)
        if (EvdevKeyMapper.isShiftKey(key)) joystickController.clearShift()
        if (key == "BTN_LEFT") {
            releaseVirtualMouseIfDown()
        }
        releaseMappedPointersForKey(key)
        joystickController.onKeyEvent(key, false)
    }

    override fun onMouseDeltaBatch(dx: Int, dy: Int, count: Int) {
        rawMouseDx += dx
        rawMouseDy += dy
        if (inputDisabled) return
        if (paused) {
            mouseX = (mouseX + dx * mouseSensScale).coerceIn(0f, screenWidth.toFloat())
            mouseY = (mouseY + dy * mouseSensScale).coerceIn(0f, screenHeight.toFloat())
            if (mouseDown) {
                injector.move(PTR_VIRTUAL_MOUSE, mouseX, mouseY)
            }
            return
        }

        if (physicalTouching) return

        // Active radial drag overrides camera look while held
        if (activeRadials.isNotEmpty()) {
            val now = SystemClock.uptimeMillis()
            activeRadials.values.forEach { state ->
                if (now - state.startTimeMs >= state.delayMs) {
                    state.curX = (state.curX + dx * mouseSensScale).let {
                        if (cursorAreaMode != 0) it.coerceIn(0f, screenWidth.toFloat()) else it
                    }
                    state.curY = (state.curY + dy * mouseSensScale).let {
                        if (cursorAreaMode != 0) it.coerceIn(0f, screenHeight.toFloat()) else it
                    }
                    injector.move(state.pointerId, state.curX, state.curY)
                }
            }
            return
        }

        val cfg = profile.fpsCamera
        if (fpsMode && cfg.enabled) {
            fpsAimController.handleMouseDelta(dx, dy, count)
        } else {
            // Virtual mouse cursor mode
            mouseX = (mouseX + dx * mouseSensScale).coerceIn(0f, screenWidth.toFloat())
            mouseY = (mouseY + dy * mouseSensScale).coerceIn(0f, screenHeight.toFloat())
            if (mouseDown) {
                injector.move(PTR_VIRTUAL_MOUSE, mouseX, mouseY)
            }
        }
    }

    override fun onDeviceStateEvent(active: Boolean) {
        logDiag("onDeviceStateEvent active=$active")
        if (!active && this.active) {
            handler.removeCallbacks(regrabRunnable)
            handler.postDelayed(regrabRunnable, 350L)
        }
    }

    override fun onKeepAlive() {
        // Keep-alive signal from native reader thread
    }

    override fun onPhysicalTouchChanged(touching: Boolean) {
        if (!active || paused || inputDisabled) {
            physicalTouching = false
            touchWarningActive = false
            return
        }
        physicalTouching = touching
        if (touching) {
            touchWarningActive = true
            handler.removeCallbacks(resumeAfterTouchRunnable)
            activeRadials.clear()
            injector.cancelAll()
            fpsAimController.cancelForPhysicalTouch()
            joystickController.cancelForPhysicalTouch()
            mouseDown = false
        } else {
            handler.removeCallbacks(resumeAfterTouchRunnable)
            handler.postDelayed(resumeAfterTouchRunnable, 30L)
        }
    }

    private fun resumeHeldInputsAfterPhysicalTouch() {
        if (physicalTouching) return
        if (!active || paused || inputDisabled) {
            touchWarningActive = false
            return
        }
        synchronized(pointerLock) {
            if (physicalTouching || !active || paused || inputDisabled) return
            activeKeyPointers.forEach { (ptrId, pos) ->
                injector.down(ptrId, pos.first, pos.second)
            }
        }
        joystickController.resumeIfHeld()
        if (fpsMode && profile.fpsCamera.enabled) {
            fpsAimController.resetAfterPhysicalTouch()
        }
        touchWarningActive = false
    }

    // --- Key Dispatch ---

    private fun handleKeyEvent(rawKey: String, pressed: Boolean) {
        val key = EvdevKeyMapper.normalize(rawKey)
        if (pressed) pressedKeys.add(key) else pressedKeys.remove(key)

        if (EvdevKeyMapper.isShiftKey(key)) {
            joystickController.onShiftKey(pressed)
        }

        // FPS trigger toggles aim mode vs virtual cursor
        val trigger = EvdevKeyMapper.normalize(profile.fpsCamera.triggerKey)
        if (pressed && trigger.isNotEmpty() && key == trigger) {
            setFpsMode(!fpsMode)
            return
        }

        // Virtual mouse click when cursor is visible (not in FPS mode)
        // Always release any mismatched BTN_LEFT pointer across fpsMode transitions so neither
        // virtual mouse nor mapped fire/hold touch can ever get stuck down.
        if (key == "BTN_LEFT") {
            if (!fpsMode) {
                if (pressed) {
                    mouseDown = true
                    synchronized(this) { evMouseClick = true }
                    val (rx, ry) = applyRandomOffset(mouseX, mouseY, randomClickEnabled, randomClickRadius)
                    injector.down(PTR_VIRTUAL_MOUSE, rx, ry)
                } else {
                    releaseVirtualMouseIfDown()
                    releaseMappedPointersForKey("BTN_LEFT")
                }
                return
            } else if (!pressed) {
                releaseVirtualMouseIfDown()
                fpsAimController.scheduleIdleRecenter()
            }
        }

        // Joystick WASD keys
        if (profile.joystick.enabled && joystickController.onKeyEvent(key, pressed)) {
            return
        }

        // Radial skill wheel keys
        profile.radials.firstOrNull { EvdevKeyMapper.normalize(it.key) == key }?.let { r ->
            if (pressed) {
                activeRadials.remove(key)?.let { prev ->
                    injector.up(prev.pointerId, prev.curX, prev.curY)
                }
                val restoreFps = fpsMode
                if (fpsMode) fpsAimController.liftAimPointer()
                val ptrId = PTR_RADIAL_BASE + (radialPtrSeq.getAndIncrement() and 0x1FL)
                val rx = r.x.toFloat()
                val ry = r.y.toFloat()
                activeRadials[key] = RadialState(ptrId, SystemClock.uptimeMillis(), r.delay, rx, ry, restoreFps)
                injector.down(ptrId, rx, ry)
            } else {
                val state = activeRadials.remove(key)
                if (state != null) {
                    injector.up(state.pointerId, state.curX, state.curY)
                    if (state.restoredFpsAfter && fpsMode && profile.fpsCamera.enabled) {
                        fpsAimController.ensureAimDown()
                    }
                }
            }
            return
        }

        // Track ADS sensitivity state alongside normal key dispatch when in FPS Look
        val fpsCfg = profile.fpsCamera
        if (fpsMode && fpsCfg.enabled && fpsCfg.adsEnabled &&
            fpsCfg.adsTriggerKey.isNotEmpty() &&
            EvdevKeyMapper.normalize(fpsCfg.adsTriggerKey) == key
        ) {
            fpsAimController.handleAdsKey(pressed, fpsCfg.adsMode)
        }

        // Auto-tap keys
        profile.autoTaps.firstOrNull { EvdevKeyMapper.normalize(it.key) == key }?.let { at ->
            if (pressed) {
                val flag = AtomicBoolean(true)
                autoTapFlags.put(key, flag)?.set(false)
                val intervalMs = (1000L / at.rate.coerceIn(1, 100)).coerceAtLeast(10L)
                val ptrId = PTR_AUTO_TAP_BASE + (autoTapPtrSeq.getAndIncrement() and 0x1FL)
                Thread({
                    while (flag.get() && active) {
                        val tx = if (at.clickAtCursor) mouseX else at.x.toFloat()
                        val ty = if (at.clickAtCursor) mouseY else at.y.toFloat()
                        val (rx, ry) = applyRandomOffset(tx, ty, randomClickEnabled, randomClickRadius)
                        injector.down(ptrId, rx, ry)
                        try {
                            Thread.sleep((intervalMs / 2).coerceAtLeast(5L))
                        } finally {
                            injector.up(ptrId, rx, ry)
                        }
                        if (!flag.get() || !active) break
                        Thread.sleep((intervalMs / 2).coerceAtLeast(5L))
                    }
                }, "VDM-AutoTap-$key").apply { isDaemon = true; start() }
            } else {
                autoTapFlags.remove(key)?.set(false)
            }
            return
        }

        // Release-tap keys
        profile.releaseTaps.firstOrNull { EvdevKeyMapper.normalize(it.key) == key }?.let { rt ->
            val ptrId = PTR_RELEASE_TAP_BASE + (key.hashCode() and 0xf)
            val tx = rt.x.toFloat()
            val ty = rt.y.toFloat()
            if (pressed) {
                injector.down(ptrId, tx, ty)
                handler.postDelayed({ injector.up(ptrId, tx, ty) }, rt.ms.coerceIn(10, 5000).toLong())
            } else {
                injector.down(ptrId, tx, ty)
                handler.postDelayed({ injector.up(ptrId, tx, ty) }, 35L)
            }
            return
        }

        // Macro keys
        profile.macros.firstOrNull { EvdevKeyMapper.normalize(it.key) == key }?.let { m ->
            if (pressed) macroEngine.onMacroKeyDown(key, m.text)
            else macroEngine.onMacroKeyUp(key, m.text)
            return
        }

        // Mapped TAP / HOLD / SWIPE keys (support up to 5 simultaneous bindings per key, matching a.smali)
        profile.keys
            .filter { EvdevKeyMapper.normalize(it.keyCode) == key }
            .take(5)
            .forEachIndexed { idx, mk ->
                dispatchMappedKey(mk, pressed, idx)
            }
    }

    private fun dispatchMappedKey(mk: MappedKey, pressed: Boolean, bindingIndex: Int = 0) {
        val normKey = EvdevKeyMapper.normalize(mk.keyCode)
        val ptrId = PTR_KEY_BASE + (((normKey.hashCode() and 0x7fffffff) % 10000).toLong() * 10L) + bindingIndex
        when (mk.actionType) {
            KeyActionType.TAP, KeyActionType.HOLD -> {
                if (pressed) {
                    val (rx, ry) = applyRandomOffset(mk.x.toFloat(), mk.y.toFloat(), randomClickEnabled, randomClickRadius)
                    synchronized(pointerLock) {
                        activeKeyPointers[ptrId] = rx to ry
                        if (!physicalTouching) injector.down(ptrId, rx, ry)
                    }
                } else {
                    synchronized(pointerLock) {
                        val prev = activeKeyPointers.remove(ptrId)
                        val px = prev?.first ?: mk.x.toFloat()
                        val py = prev?.second ?: mk.y.toFloat()
                        injector.up(ptrId, px, py)
                    }
                }
            }
            KeyActionType.SWIPE -> {
                if (pressed) {
                    val swipePtrId = PTR_SWIPE_BASE + (swipePtrSeq.getAndIncrement() and 0x1FL)
                    val pts = listOf(
                        mk.x.toFloat() to mk.y.toFloat(),
                        mk.swipeEndX.toFloat() to mk.swipeEndY.toFloat()
                    )
                    swipeExecutor.execute {
                        runSwipe(swipePtrId, pts, 120L)
                    }
                }
            }
            KeyActionType.TOGGLE -> {
                if (pressed) {
                    synchronized(pointerLock) {
                        val existing = activeKeyPointers.remove(ptrId)
                        if (existing != null) {
                            injector.up(ptrId, existing.first, existing.second)
                        } else {
                            val (rx, ry) = applyRandomOffset(mk.x.toFloat(), mk.y.toFloat(), randomClickEnabled, randomClickRadius)
                            activeKeyPointers[ptrId] = rx to ry
                            if (!physicalTouching) injector.down(ptrId, rx, ry)
                        }
                    }
                }
            }
        }
    }

    // --- MacroEngine.Callbacks ---

    private fun macroPointerId(runId: Long): Long = PTR_MACRO_BASE + (runId and 0x3FL)

    override fun tapPoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) {
        val ptrId = macroPointerId(runId)
        points.forEach { (x, y) ->
            injector.down(ptrId, x, y)
            try {
                Thread.sleep(durationMs.coerceAtLeast(10L))
            } finally {
                injector.up(ptrId, x, y)
            }
        }
    }

    override fun swipePoints(runId: Long, points: List<Pair<Float, Float>>, durationMs: Long) {
        runSwipe(macroPointerId(runId), points, durationMs)
    }

    private fun runSwipe(ptrId: Long, points: List<Pair<Float, Float>>, durationMs: Long) {
        if (points.size < 2) return
        val start = points.first()
        var lastX = start.first
        var lastY = start.second
        injector.down(ptrId, lastX, lastY)
        try {
            val segDuration = (durationMs / (points.size - 1)).coerceAtLeast(10L)
            for (i in 0 until points.size - 1) {
                val a = points[i]
                val b = points[i + 1]
                val steps = (segDuration / 10L).toInt().coerceIn(2, 20)
                val sleepPer = (segDuration / steps).coerceAtLeast(1L)
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    lastX = a.first + (b.first - a.first) * t
                    lastY = a.second + (b.second - a.second) * t
                    injector.move(ptrId, lastX, lastY)
                    Thread.sleep(sleepPer)
                }
            }
        } finally {
            injector.up(ptrId, lastX, lastY)
        }
    }

    override fun keyDown(key: String) = handleKeyEvent(key, true)

    override fun keyUp(key: String) = handleKeyEvent(key, false)

    override fun mouseAction(action: String, delayMs: Long) {
        if (delayMs > 0) Thread.sleep(delayMs)
        when (action) {
            "on" -> setFpsMode(true)
            "off" -> setFpsMode(false)
            "switch" -> setFpsMode(!fpsMode)
            "reset" -> {
                fpsAimController.liftAimPointer()
                if (fpsMode && profile.fpsCamera.enabled) {
                    fpsAimController.ensureAimDown()
                }
            }
        }
    }

    override fun switchMapping(targetSlot: Int) {
        synchronized(this) {
            evMappingTarget = targetSlot
            evSecondary = true
        }
    }

    // --- Helpers ---

    private fun applyRandomOffset(x: Float, y: Float, enabled: Boolean, radius: Int): Pair<Float, Float> {
        if (!enabled || radius <= 0) return x to y
        val ox = (Random.nextFloat() * 2f - 1f) * radius
        val oy = (Random.nextFloat() * 2f - 1f) * radius
        return (x + ox).coerceIn(0f, screenWidth.toFloat()) to (y + oy).coerceIn(0f, screenHeight.toFloat())
    }

    private fun logDiag(msg: String) {
        if (!diagnosticsEnabled) return
        synchronized(diagBuffer) {
            if (diagBuffer.size >= 256) diagBuffer.removeFirst()
            diagBuffer.addLast("${SystemClock.elapsedRealtime()} | $msg")
        }
    }
}

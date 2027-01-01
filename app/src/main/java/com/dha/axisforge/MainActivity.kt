package com.dha.axisforge

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.graphics.AngleTextureManager
import com.dha.axisforge.graphics.BypassChargingManager
import com.dha.axisforge.ui.widget.GameListScrollbar
import com.dha.axisforge.ui.widget.dp
import com.dha.axisforge.service.DiagnosticsLogger
import com.dha.axisforge.graphics.DisplayColorManager
import com.dha.axisforge.graphics.ResolutionDpiManager
import com.dha.axisforge.ui.main.CarouselGameAdapter
import com.dha.axisforge.ui.main.CenterSmoothScroller
import com.dha.axisforge.ui.main.MainGraphicsDialogs
import com.dha.axisforge.ui.main.MainPermissionsDialogs
import com.dha.axisforge.ui.main.MainSettingsDialog
import com.dha.axisforge.ui.main.MainSlotDialogs
import com.dha.axisforge.ui.main.MainUtilityDialogs
import com.dha.axisforge.ui.main.PortraitGameAdapter
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.ColorSettings
import com.dha.axisforge.model.GameEntry
import com.dha.axisforge.model.ResolutionPreset
import com.dha.axisforge.model.TextureSettings
import com.dha.axisforge.service.ShizukuServiceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.File

class MainActivity : AppCompatActivity(), InputManager.InputDeviceListener {

    private lateinit var inputManager: InputManager
    private val games = mutableListOf<GameEntry>()
    private val orientationLockHandler = Handler(Looper.getMainLooper())
    private val lockOrientationRunnable = Runnable {
        if (AppPreferences.getOrientationMode(this) == "system") {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
    }

    private lateinit var inputDeviceStatus: TextView
    private lateinit var btnPermissions: View
    private lateinit var tvPermissionsBadge: TextView
    private lateinit var emptyHint: TextView
    private var resetResolutionBar: View? = null
    private var tvResolutionOverrideStatus: TextView? = null
    private var btnResetResolution: View? = null
    private var restoreChargingBar: View? = null
    private var btnRestoreCharging: View? = null

    // Portrait views
    private var gameRecycler: RecyclerView? = null

    // Landscape console carousel views
    private var landscapeCarouselGroup: View? = null
    private var gameCarouselRecycler: RecyclerView? = null
    private var tvSelectedGameName: TextView? = null
    private var carouselActionsRow: View? = null
    private var landscapeOptionsOverlay: View? = null
    private var landscapeHeroPane: View? = null
    private var landscapeOptionsDivider: View? = null
    private var landscapeOptionsPanel: View? = null
    private var heroAppIcon: ImageView? = null
    private var heroAppName: TextView? = null
    private var heroLaunchBtn: View? = null
    private var optionsGameTitle: TextView? = null
    private var optionsSlotBadge: TextView? = null
    private var optMappings: View? = null
    private var optMappingsLabel: TextView? = null
    private var arcadeOptionViews: List<View> = emptyList()
    private var carouselSnapHelper: LinearSnapHelper? = null
    private var selectedGameIndex = 0
    private var optionsOpen = false
    private var activeOptionEntry: GameEntry? = null
    private var isLandscape = false

    private var pendingExportPkg: String? = null
    private var pendingExportSlots: List<Int> = emptyList()
    private var pendingImportPkg: String? = null
    private var activeSettingsCursorGrid: GridLayout? = null
    private var activeSettingsFloatIconGrid: GridLayout? = null

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == ShizukuServiceManager.REQUEST_CODE_PERMISSION) {
            runOnUiThread {
                updatePermissionUI()
                if (ShizukuServiceManager.hasPermission()) {
                    ShizukuServiceManager.bind(this)
                }
            }
        }
    }

    private val shizukuBinderListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread {
            updatePermissionUI()
            if (ShizukuServiceManager.hasPermission()) ShizukuServiceManager.bind(this)
        }
    }

    private val shizukuDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread { updatePermissionUI() }
    }

    private val shizukuConnListener: (Boolean) -> Unit = { connected ->
        runOnUiThread {
            updatePermissionUI()
            if (connected) {
                refreshResolutionOverrideUI()
                refreshBypassChargingUI()
            }
        }
    }

    private val exportMappingLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val pkg = pendingExportPkg ?: return@registerForActivityResult
        if (uri == null || pendingExportSlots.isEmpty()) return@registerForActivityResult
        runCatching {
            val json = AppPreferences.exportSlotsToJson(this, pkg, pendingExportSlots)
            contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toString(2).toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(this, R.string.export_done, Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val importMappingLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val pkg = pendingImportPkg ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        runCatching {
            val raw = contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }.orEmpty()
            val json = JSONObject(raw)
            val slots = AppPreferences.parseKeyPositionsSlots(json)
            if (slots.isEmpty()) {
                Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
            } else {
                showImportSelectionDialog(pkg, json, slots)
            }
        }.onFailure {
            Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val exportDebugLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val report = DiagnosticsLogger.readFullReport(this@MainActivity)
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(report.toByteArray()) }
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(
                this@MainActivity,
                if (ok) R.string.debug_export_done else R.string.debug_export_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val importCursorLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val dir = File(filesDir, "cursors").apply { mkdirs() }
            val dest = File(dir, "cursor_${System.currentTimeMillis()}.png")
            contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            val lib = AppPreferences.loadCursorLibrary(this)
            lib.add(dest.absolutePath)
            AppPreferences.saveCursorLibrary(this, lib)
            AppPreferences.setSelectedCursorPath(this, dest.absolutePath)
            activeSettingsCursorGrid?.let { MainSettingsDialog.setupCursorLibraryGrid(this, it, settingsDialogHost) }
        }.onFailure {
            Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private val fullBackupExportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.use { out ->
                com.dha.axisforge.backup.FullBackupManager.exportBackup(this, out)
            } ?: error("Cannot open output stream")
        }.onSuccess { summary ->
            Toast.makeText(
                this,
                getString(R.string.backup_done, summary.prefFilesCount, summary.assetFilesCount),
                Toast.LENGTH_LONG
            ).show()
        }.onFailure { err ->
            Toast.makeText(
                this,
                getString(R.string.backup_failed, err.message ?: err.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val fullBackupImportLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)?.use { ins ->
                com.dha.axisforge.backup.FullBackupManager.importBackup(this, ins)
            } ?: error("Cannot open input stream")
        }.onSuccess { summary ->
            Toast.makeText(
                this,
                getString(R.string.backup_restore_done, summary.prefFilesCount, summary.assetFilesCount),
                Toast.LENGTH_LONG
            ).show()
            recreate()
        }.onFailure { err ->
            Toast.makeText(
                this,
                getString(R.string.backup_restore_failed, err.message ?: err.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val importFloatIconLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val dir = File(filesDir, "float_icons").apply { mkdirs() }
            val dest = File(dir, "float_icon_${System.currentTimeMillis()}.png")
            val decoded = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: error("Cannot decode image")
            val maxDim = 256
            val finalBmp = if (decoded.width > maxDim || decoded.height > maxDim) {
                val scale = maxDim.toFloat() / maxOf(decoded.width, decoded.height)
                android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else decoded
            dest.outputStream().use { out ->
                finalBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            finalBmp.recycle()
            val lib = AppPreferences.loadFloatIconLibrary(this)
            lib.add(dest.absolutePath)
            AppPreferences.saveFloatIconLibrary(this, lib)
            AppPreferences.setFloatIconPath(this, dest.absolutePath)
            activeSettingsFloatIconGrid?.let { MainSettingsDialog.setupFloatIconLibraryGrid(this, it, settingsDialogHost) }
        }.onFailure {
            Toast.makeText(this, R.string.import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applySavedUiPreferences()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager

        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!isLandscape) {
            val rootLayout = findViewById<View>(R.id.rootLayout)
            val basePad = dp(16)
            ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(basePad + bars.left, basePad + bars.top, basePad + bars.right, basePad + bars.bottom)
                insets
            }
            ViewCompat.requestApplyInsets(rootLayout)
        }
        bindViews()
        setupHeader()
        setupPermissions()
        loadGamesAndRefresh()
        updatePermissionUI()
        updatePeripheralUI()

        inputManager.registerInputDeviceListener(this, null)
        Shizuku.addRequestPermissionResultListener(shizukuPermListener)
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderListener)
        Shizuku.addBinderDeadListener(shizukuDeadListener)
        ShizukuServiceManager.addConnectionListener(shizukuConnListener)
        ShizukuServiceManager.refreshRootStatusAsync(this) {
            runOnUiThread {
                updatePermissionUI()
                ShizukuServiceManager.bind(this)
            }
        }
        applyImmersiveStatusBar()
        MainPermissionsDialogs.maybeShowGameSpaceNotice(this)
        MainUtilityDialogs.checkForUpdates(this, manual = false)
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveStatusBar()
        if (AppPreferences.getOrientationMode(this) == "system") {
            orientationLockHandler.removeCallbacks(lockOrientationRunnable)
            orientationLockHandler.postDelayed(lockOrientationRunnable, 300L)
        }
        updatePermissionUI()
        updatePeripheralUI()
        ShizukuServiceManager.bind(this)
        refreshResolutionOverrideUI()
        refreshBypassChargingUI()
    }

    override fun onPause() {
        super.onPause()
        orientationLockHandler.removeCallbacks(lockOrientationRunnable)
    }

    override fun onStop() {
        super.onStop()
        orientationLockHandler.removeCallbacks(lockOrientationRunnable)
        if (!isChangingConfigurations && AppPreferences.getOrientationMode(this) == "system") {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveStatusBar()
    }

    private fun applyImmersiveStatusBar() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        if (isLandscape) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onDestroy() {
        orientationLockHandler.removeCallbacks(lockOrientationRunnable)
        if (::inputManager.isInitialized) {
            inputManager.unregisterInputDeviceListener(this)
        }
        Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        Shizuku.removeBinderReceivedListener(shizukuBinderListener)
        Shizuku.removeBinderDeadListener(shizukuDeadListener)
        ShizukuServiceManager.removeConnectionListener(shizukuConnListener)
        super.onDestroy()
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        updatePeripheralUI()
        val dev = inputManager.getInputDevice(deviceId)
        if (dev != null && EvdevKeyMapper.isExternalMouseOrKeyboard(dev)) {
            Toast.makeText(this, getString(R.string.input_device_toast_added, dev.name), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        updatePeripheralUI()
    }

    override fun onInputDeviceChanged(deviceId: Int) {
        updatePeripheralUI()
    }

    private fun applySavedUiPreferences() {
        when (AppPreferences.getThemeMode(this)) {
            "dark" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            "light" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
        requestedOrientation = when (AppPreferences.getOrientationMode(this)) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isLandscape && event.action == KeyEvent.ACTION_DOWN && currentFocus !is EditText) {
            if (optionsOpen) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_B -> {
                        closeLandscapeOptions()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> {
                        moveArcadeOptionFocus(-1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> {
                        moveArcadeOptionFocus(1)
                        return true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE -> {
                        currentFocus?.takeIf { arcadeOptionViews.contains(it) }?.performClick()
                        return true
                    }
                }
            } else if (games.isNotEmpty()) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> {
                        shiftCarouselSelection(-1)
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> {
                        shiftCarouselSelection(1)
                        return true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE -> {
                        games.getOrNull(selectedGameIndex)?.let { openLandscapeOptions(it) }
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun moveArcadeOptionFocus(delta: Int) {
        if (arcadeOptionViews.isEmpty()) return
        val curIdx = arcadeOptionViews.indexOf(currentFocus).takeIf { it >= 0 } ?: 0
        val nextIdx = (curIdx + delta).coerceIn(0, arcadeOptionViews.lastIndex)
        arcadeOptionViews[nextIdx].requestFocus()
    }

    private fun bindViews() {
        inputDeviceStatus = findViewById(R.id.inputDeviceStatus)
        btnPermissions = findViewById(R.id.btnPermissions)
        tvPermissionsBadge = findViewById(R.id.tvPermissionsBadge)
        emptyHint = findViewById(R.id.emptyHint)
        resetResolutionBar = findViewById(R.id.resetResolutionBar)
        tvResolutionOverrideStatus = findViewById(R.id.tvResolutionOverrideStatus)
        btnResetResolution = findViewById<View>(R.id.btnResetResolution)?.apply {
            setOnClickListener { resetDisplayResolution() }
        }
        restoreChargingBar = findViewById(R.id.restoreChargingBar)
        btnRestoreCharging = findViewById<View>(R.id.btnRestoreCharging)?.apply {
            setOnClickListener { restoreBypassCharging() }
        }

        findViewById<View>(R.id.addButton).setOnClickListener { showAppPickerDialog() }
        findViewById<View>(R.id.inputDeviceRow).setOnClickListener { showInputDevicesDialog() }

        if (isLandscape) {
            landscapeCarouselGroup = findViewById(R.id.landscapeCarouselGroup)
            gameCarouselRecycler = findViewById(R.id.gameCarouselRecycler)
            tvSelectedGameName = findViewById(R.id.tvSelectedGameName)
            carouselActionsRow = findViewById(R.id.carouselActionsRow)
            landscapeOptionsOverlay = findViewById(R.id.landscapeOptionsOverlay)
            landscapeHeroPane = findViewById(R.id.landscapeHeroPane)
            landscapeOptionsDivider = findViewById(R.id.landscapeOptionsDivider)
            landscapeOptionsPanel = findViewById(R.id.landscapeOptionsPanel)
            heroAppIcon = findViewById(R.id.heroAppIcon)
            heroAppName = findViewById(R.id.heroAppName)
            heroLaunchBtn = findViewById(R.id.heroLaunchBtn)
            optionsGameTitle = findViewById(R.id.optionsGameTitle)
            optionsSlotBadge = findViewById(R.id.optionsSlotBadge)
            optMappings = findViewById(R.id.optMappings)
            optMappingsLabel = findViewById(R.id.optMappingsLabel)

            val vTexture = findViewById<View>(R.id.optTexture)
            val vColors = findViewById<View>(R.id.optColors)
            val vRes = findViewById<View>(R.id.optResolution)
            val vLaunchOpts = findViewById<View>(R.id.optLaunchOptions)
            val vRemove = findViewById<View>(R.id.optRemove)
            arcadeOptionViews = listOfNotNull(optMappings, vTexture, vColors, vRes, vLaunchOpts, vRemove)

            setupLandscapeCarousel()

            findViewById<View>(R.id.btnCarouselLaunch).setOnClickListener {
                games.getOrNull(selectedGameIndex)?.let { launchGame(it) }
            }
            findViewById<View>(R.id.btnCarouselOptions).setOnClickListener {
                games.getOrNull(selectedGameIndex)?.let { openLandscapeOptions(it) }
            }
            findViewById<View>(R.id.btnCloseOptions).setOnClickListener { closeLandscapeOptions() }
            heroLaunchBtn?.setOnClickListener {
                activeOptionEntry?.let { launchGame(it) }
            }
            optMappings?.setOnClickListener {
                activeOptionEntry?.let { showSlotManagerDialog(it.packageName) }
            }
            vTexture.setOnClickListener {
                activeOptionEntry?.let { showTextureSettingsDialog(it.packageName) }
            }
            vColors.setOnClickListener {
                activeOptionEntry?.let { showColorSettingsDialog(it.packageName) }
            }
            vRes.setOnClickListener {
                activeOptionEntry?.let { showResolutionPickerDialog(it.packageName) }
            }
            vLaunchOpts.setOnClickListener {
                activeOptionEntry?.let { showLaunchOptionsDialog(it.packageName) }
            }
            vRemove.setOnClickListener {
                activeOptionEntry?.let { confirmRemoveGame(it) }
            }
        } else {
            gameRecycler = findViewById<RecyclerView>(R.id.gameRecycler).apply {
                layoutManager = LinearLayoutManager(this@MainActivity)
            }
        }
    }

    private fun setupHeader() {
        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettingsDialog() }
        findViewById<View>(R.id.btnAbout).setOnClickListener { showAboutDialog() }
    }

    private fun refreshResolutionOverrideUI() {
        lifecycleScope.launch(Dispatchers.IO) {
            val state = ResolutionDpiManager.queryOverrideState()
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                val vis = if (state.isOverridden) View.VISIBLE else View.GONE
                resetResolutionBar?.visibility = vis
                btnResetResolution?.visibility = vis
                if (state.isOverridden) {
                    val parts = listOfNotNull(state.sizeLabel, state.density?.let { "$it DPI" })
                    tvResolutionOverrideStatus?.text =
                        if (parts.isNotEmpty()) parts.joinToString(" · ")
                        else getString(R.string.resolution_override_label)
                }
            }
        }
    }

    private fun resetDisplayResolution() {
        btnResetResolution?.isEnabled = false
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = ResolutionDpiManager.reset()
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                btnResetResolution?.isEnabled = true
                Toast.makeText(
                    this@MainActivity,
                    getString(if (ok) R.string.resolution_reset_done else R.string.resolution_reset_failed),
                    Toast.LENGTH_SHORT
                ).show()
                refreshResolutionOverrideUI()
            }
        }
    }

    private fun refreshBypassChargingUI() {
        lifecycleScope.launch(Dispatchers.IO) {
            val state = BypassChargingManager.queryState(this@MainActivity)
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                val vis = if (state.active) View.VISIBLE else View.GONE
                restoreChargingBar?.visibility = vis
                btnRestoreCharging?.visibility = vis
            }
        }
    }

    private fun restoreBypassCharging() {
        btnRestoreCharging?.isEnabled = false
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = BypassChargingManager.restore(this@MainActivity)
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                btnRestoreCharging?.isEnabled = true
                Toast.makeText(
                    this@MainActivity,
                    getString(if (ok) R.string.bypass_charging_restored else R.string.bypass_charging_restore_failed),
                    Toast.LENGTH_SHORT
                ).show()
                refreshBypassChargingUI()
            }
        }
    }

    private fun smoothScrollCarouselTo(position: Int) {
        val rv = gameCarouselRecycler ?: return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        val scroller = CenterSmoothScroller(this).apply { targetPosition = position }
        lm.startSmoothScroll(scroller)
    }

    private fun setupLandscapeCarousel() {
        val rv = gameCarouselRecycler ?: return
        val lm = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rv.layoutManager = lm
        val snap = LinearSnapHelper()
        snap.attachToRecyclerView(rv)
        carouselSnapHelper = snap

        rv.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w <= 0 || h <= 0) return@addOnLayoutChangeListener
            val sidePad = ((w - dp(196)) / 2).coerceAtLeast(0)
            val vertPad = ((h - dp(168)) / 2).coerceAtLeast(0)
            if (rv.paddingLeft != sidePad || rv.paddingRight != sidePad ||
                rv.paddingTop != vertPad || rv.paddingBottom != vertPad
            ) {
                rv.setPadding(sidePad, vertPad, sidePad, vertPad)
                rv.post {
                    if (games.isNotEmpty()) {
                        lm.scrollToPositionWithOffset(selectedGameIndex.coerceIn(0, games.lastIndex), 0)
                    }
                    updateCarouselCardVisuals()
                }
            } else {
                updateCarouselCardVisuals()
            }
        }

        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updateCarouselCardVisuals()
                val snapView = snap.findSnapView(lm) ?: return
                val pos = lm.getPosition(snapView)
                if (pos != RecyclerView.NO_POSITION && pos in games.indices && pos != selectedGameIndex) {
                    selectedGameIndex = pos
                    updateSelectedGameLabel()
                }
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    updateCarouselCardVisuals()
                    val snapView = snap.findSnapView(lm) ?: return
                    val pos = lm.getPosition(snapView)
                    if (pos != RecyclerView.NO_POSITION && pos in games.indices) {
                        selectedGameIndex = pos
                        updateSelectedGameLabel()
                    }
                }
            }
        })
    }

    private fun updateCarouselCardVisuals() {
        val rv = gameCarouselRecycler ?: return
        val centerX = rv.width / 2f
        if (centerX <= 0f) return
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            val childCenter = (child.left + child.right) / 2f
            val distRatio = (kotlin.math.abs(centerX - childCenter) / (centerX * 0.65f)).coerceIn(0f, 1f)
            val cardScale = 1.0f - 0.22f * distRatio
            child.scaleX = cardScale
            child.scaleY = cardScale
            child.alpha = 1f - 0.52f * distRatio
            child.findViewById<View>(R.id.carouselAppIcon)?.let { icon ->
                val iconScale = 1.0f - 0.16f * distRatio
                icon.scaleX = iconScale
                icon.scaleY = iconScale
            }
        }
    }

    private fun shiftCarouselSelection(delta: Int) {
        if (games.isEmpty()) return
        val target = (selectedGameIndex + delta).coerceIn(0, games.lastIndex)
        if (target == selectedGameIndex) return
        selectedGameIndex = target
        updateSelectedGameLabel()
        smoothScrollCarouselTo(target)
    }

    private fun updateSelectedGameLabel() {
        val entry = games.getOrNull(selectedGameIndex)
        tvSelectedGameName?.text = entry?.label.orEmpty()
        carouselActionsRow?.visibility = if (entry != null) View.VISIBLE else View.GONE
    }

    private fun openLandscapeOptions(entry: GameEntry) {
        val overlay = landscapeOptionsOverlay ?: return
        val hero = landscapeHeroPane ?: return
        val panel = landscapeOptionsPanel ?: return
        val carousel = landscapeCarouselGroup ?: return

        activeOptionEntry = entry
        optionsOpen = true
        heroAppIcon?.setImageDrawable(loadAppIcon(entry.packageName))
        heroAppName?.text = entry.label
        optionsGameTitle?.text = entry.label
        refreshOptionsSlotLabel(entry.packageName)

        overlay.visibility = View.VISIBLE
        carousel.animate().alpha(0f).setDuration(180L).withEndAction {
            if (optionsOpen) carousel.visibility = View.INVISIBLE
        }.start()

        val easeOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        val shiftX = (overlay.width * 0.28f).takeIf { it > 0f } ?: dp(140).toFloat()
        hero.translationX = shiftX
        hero.alpha = 0.6f
        hero.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(280L)
            .setInterpolator(easeOut)
            .start()

        val divider = landscapeOptionsDivider
        if (divider != null) {
            divider.alpha = 0f
            divider.scaleY = 0.15f
            divider.animate()
                .alpha(1f)
                .scaleY(1f)
                .setDuration(220L)
                .setStartDelay(120L)
                .setInterpolator(easeOut)
                .start()
        }

        val panelShift = dp(48).toFloat()
        panel.translationX = panelShift
        panel.alpha = 0f
        panel.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(260L)
            .setStartDelay(60L)
            .setInterpolator(easeOut)
            .withEndAction {
                if (optionsOpen) optMappings?.requestFocus()
            }
            .start()
    }

    private fun closeLandscapeOptions() {
        val overlay = landscapeOptionsOverlay ?: return
        val hero = landscapeHeroPane ?: return
        val panel = landscapeOptionsPanel ?: return
        val carousel = landscapeCarouselGroup ?: return
        if (!optionsOpen) return
        optionsOpen = false

        carousel.visibility = View.VISIBLE
        carousel.animate().alpha(1f).setDuration(220L).start()

        landscapeOptionsDivider?.animate()?.alpha(0f)?.scaleY(0.15f)?.setDuration(120L)?.start()
        val shiftX = (overlay.width * 0.28f).takeIf { it > 0f } ?: dp(140).toFloat()
        panel.animate().translationX(dp(36).toFloat()).alpha(0f).setDuration(160L).start()
        hero.animate()
            .translationX(shiftX)
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                if (!optionsOpen) {
                    overlay.visibility = View.GONE
                    hero.translationX = 0f
                    hero.alpha = 1f
                    panel.translationX = 0f
                    panel.alpha = 1f
                    landscapeOptionsDivider?.alpha = 0f
                    landscapeOptionsDivider?.scaleY = 1f
                }
            }.start()
    }

    private fun refreshOptionsSlotLabel(pkg: String) {
        val active = AppPreferences.getActiveSlot(this, pkg)
        val count = AppPreferences.getSlotCount(this, pkg)
        optionsSlotBadge?.text = "$count"
        optMappingsLabel?.text = "${getString(R.string.section_config_title)} · ${AppPreferences.getSlotName(this, pkg, active)}"
    }

    private fun showConfirmDeleteDialog(title: String, message: String, onConfirm: () -> Unit) =
        MainUtilityDialogs.showConfirmDeleteDialog(this, title, message, onConfirm)

    private fun showPortraitGraphicsDialog(entry: GameEntry) =
        MainGraphicsDialogs.showPortraitGraphicsDialog(this, entry)

    private fun confirmRemoveGame(entry: GameEntry) {
        showConfirmDeleteDialog(
            getString(R.string.remove),
            getString(R.string.game_remove_confirm, entry.label)
        ) {
            games.removeAll { it.packageName == entry.packageName }
            AppPreferences.saveGames(this@MainActivity, games)
            if (optionsOpen) closeLandscapeOptions()
            loadGamesAndRefresh()
        }
    }

    private fun setupPermissions() {
        btnPermissions.setOnClickListener { showPermissionsDialog() }
    }

    private fun showPermissionsDialog() =
        MainPermissionsDialogs.showPermissionsDialog(this, ::updatePermissionUI, ::openUrl)

    private fun updatePermissionUI() {
        if (!::btnPermissions.isInitialized) return
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasNotif = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val hasBattery = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        val hasPrivileged = ShizukuServiceManager.hasPermission(this)

        val grantedCount = listOf(hasOverlay, hasNotif, hasBattery, hasPrivileged).count { it }
        tvPermissionsBadge.text = if (isLandscape) {
            "$grantedCount/4"
        } else {
            "$grantedCount/4 ${getString(R.string.permission_label)}"
        }
        val bgRes = when {
            grantedCount >= 4 -> R.drawable.bg_pill_ok
            grantedCount > 0 -> R.drawable.bg_pill_warn
            else -> R.drawable.bg_pill_danger
        }
        val textColorRes = when {
            grantedCount >= 4 -> R.color.af_ok
            grantedCount > 0 -> R.color.af_warn
            else -> R.color.af_danger
        }
        btnPermissions.setBackgroundResource(bgRes)
        tvPermissionsBadge.setTextColor(ContextCompat.getColor(this, textColorRes))
    }

    private val settingsDialogHost: MainSettingsDialog.Host = object : MainSettingsDialog.Host {
        override fun onExportDebugLog() {
            exportDebugLauncher.launch("debug.txt")
        }

        override fun onExportFullBackup(fileName: String) {
            fullBackupExportLauncher.launch(fileName)
        }

        override fun onImportFullBackup() {
            fullBackupImportLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }

        override fun onImportCursor(grid: GridLayout) {
            activeSettingsCursorGrid = grid
            importCursorLauncher.launch(arrayOf("image/*"))
        }

        override fun onImportFloatIcon(grid: GridLayout) {
            activeSettingsFloatIconGrid = grid
            importFloatIconLauncher.launch(arrayOf("image/*"))
        }

        override fun onApplyUiPreferences() {
            applySavedUiPreferences()
        }

        override fun onDismiss() {
            activeSettingsCursorGrid = null
            activeSettingsFloatIconGrid = null
        }
    }

    private fun showSettingsDialog() =
        MainSettingsDialog.show(this, settingsDialogHost)

    private fun loadGamesAndRefresh() {
        games.clear()
        games.addAll(AppPreferences.loadGames(this))
        val isEmpty = games.isEmpty()
        emptyHint.visibility = if (isEmpty) View.VISIBLE else View.GONE
        findViewById<TextView?>(R.id.tvGameCount)?.text = if (isEmpty) "" else "(${games.size})"

        if (isLandscape) {
            selectedGameIndex = selectedGameIndex.coerceIn(0, (games.size - 1).coerceAtLeast(0))
            landscapeCarouselGroup?.visibility = if (isEmpty) View.GONE else View.VISIBLE
            gameCarouselRecycler?.adapter = CarouselGameAdapter(games, ::loadAppIcon) { position, entry ->
                if (position == selectedGameIndex) {
                    openLandscapeOptions(entry)
                } else {
                    selectedGameIndex = position
                    updateSelectedGameLabel()
                    smoothScrollCarouselTo(position)
                }
            }
            gameCarouselRecycler?.post {
                if (games.isNotEmpty()) {
                    (gameCarouselRecycler?.layoutManager as? LinearLayoutManager)
                        ?.scrollToPositionWithOffset(selectedGameIndex, 0)
                    updateCarouselCardVisuals()
                }
                updateSelectedGameLabel()
            }
            updateSelectedGameLabel()
        } else {
            gameRecycler?.adapter = PortraitGameAdapter(
                context = this,
                games = games,
                loadAppIcon = ::loadAppIcon,
                onLaunch = ::launchGame,
                onMappings = ::showSlotManagerDialog,
                onGraphics = ::showPortraitGraphicsDialog,
                onLaunchOptions = ::showLaunchOptionsDialog,
                onRemove = ::confirmRemoveGame
            )
        }
    }

    private fun launchGame(entry: GameEntry) {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasShizuku = ShizukuServiceManager.hasPermission()
        if (!hasOverlay || !hasShizuku) {
            showMissingPermissionsDialog(entry)
            return
        }
        startGameAndOverlay(entry)
    }

    private fun startGameAndOverlay(entry: GameEntry) {
        ShizukuServiceManager.bind(this)
        lifecycleScope.launch(Dispatchers.IO) {
            val svc = ShizukuServiceManager.awaitService(this@MainActivity, 2500L)
            if (svc != null) {
                AppPreferences.getResolutionPreset(this@MainActivity, entry.packageName)?.let {
                    ResolutionDpiManager.apply(it)
                }
                val tex = AppPreferences.getTextureSettings(this@MainActivity, entry.packageName)
                if (tex.enabled) {
                    AngleTextureManager.apply(this@MainActivity, entry.packageName, tex)
                } else {
                    AngleTextureManager.restore(this@MainActivity, entry.packageName)
                }
                val col = AppPreferences.getColorSettings(this@MainActivity, entry.packageName)
                if (col.enabled) {
                    DisplayColorManager.apply(this@MainActivity, col)
                } else {
                    DisplayColorManager.reset(this@MainActivity)
                }
            }
        }

        val overlayIntent = Intent(this, FloatingOverlayService::class.java).apply {
            putExtra(FloatingOverlayService.EXTRA_TARGET_PACKAGE, entry.packageName)
            putExtra("game_package", entry.packageName)
        }
        ContextCompat.startForegroundService(this, overlayIntent)

        val launchIntent = packageManager.getLaunchIntentForPackage(entry.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, R.string.no_apps, Toast.LENGTH_SHORT).show()
        }
    }

    private val slotDialogHost: MainSlotDialogs.Host = object : MainSlotDialogs.Host {
        override fun onRequestExport(pkg: String, slots: List<Int>) {
            pendingExportPkg = pkg
            pendingExportSlots = slots
            exportMappingLauncher.launch("${pkg}_mappings.json")
        }

        override fun onRequestImport(pkg: String) {
            pendingImportPkg = pkg
            importMappingLauncher.launch(arrayOf("application/json", "*/*"))
        }

        override fun onSlotsChanged(pkg: String) {
            activeOptionEntry?.let { refreshOptionsSlotLabel(it.packageName) }
            gameRecycler?.adapter?.notifyDataSetChanged()
        }

        override fun showConfirmDelete(title: String, message: String, onConfirm: () -> Unit) {
            showConfirmDeleteDialog(title, message, onConfirm)
        }
    }

    private fun showSlotManagerDialog(pkg: String) =
        MainSlotDialogs.showSlotManagerDialog(this, pkg, slotDialogHost)

    private fun showMissingPermissionsDialog(entry: GameEntry) =
        MainPermissionsDialogs.showMissingPermissionsDialog(
            this, entry, ::updatePermissionUI, ::openUrl, ::startGameAndOverlay
        )

    private fun showAppPickerDialog() =
        MainUtilityDialogs.showAppPickerDialog(this, ::loadAppIcon) { entry ->
            if (games.none { it.packageName == entry.packageName }) {
                games.add(entry)
                AppPreferences.saveGames(this, games)
                loadGamesAndRefresh()
            }
        }

    private fun showAboutDialog() =
        MainUtilityDialogs.showAboutDialog(this)

    private fun showInputDevicesDialog() =
        MainUtilityDialogs.showInputDevicesDialog(this, connectedPeripherals())

    private fun showExportMappingsDialog(pkg: String) =
        MainSlotDialogs.showExportMappingsDialog(this, pkg, slotDialogHost)

    private fun showImportSelectionDialog(pkg: String, rootJson: JSONObject, slots: List<Pair<Int, JSONObject>>) =
        MainSlotDialogs.showImportSelectionDialog(this, pkg, rootJson, slots, slotDialogHost)

    private fun showResolutionPickerDialog(pkg: String) =
        MainGraphicsDialogs.showResolutionPickerDialog(this, pkg)

    private fun showTextureSettingsDialog(pkg: String) =
        MainGraphicsDialogs.showTextureSettingsDialog(this, pkg)

    private fun showLaunchOptionsDialog(pkg: String) =
        MainGraphicsDialogs.showLaunchOptionsDialog(this, pkg)

    private fun showColorSettingsDialog(pkg: String) =
        MainGraphicsDialogs.showColorSettingsDialog(this, pkg)

    private fun updatePeripheralUI() {
        if (!::inputDeviceStatus.isInitialized || !::inputManager.isInitialized) return
        val devs = connectedPeripherals()
        if (devs.isEmpty()) {
            inputDeviceStatus.setText(R.string.input_device_disconnected)
            inputDeviceStatus.setTextColor(ContextCompat.getColor(this, R.color.vdm_text_dim))
        } else {
            inputDeviceStatus.text = getString(R.string.input_device_connected_count, devs.size)
            inputDeviceStatus.setTextColor(ContextCompat.getColor(this, R.color.vdm_ok))
        }
    }

    private fun connectedPeripherals(): List<InputDevice> =
        inputManager.inputDeviceIds.toList().mapNotNull { inputManager.getInputDevice(it) }.filter { EvdevKeyMapper.isExternalMouseOrKeyboard(it) }

    private fun loadAppIcon(pkg: String): Drawable? =
        runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()

    private fun openUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(this, R.string.open_website_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

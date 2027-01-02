package com.dha.axisforge.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.KeyPositionManager
import com.dha.axisforge.service.ShizukuServiceManager
import com.dha.axisforge.ui.widget.dp
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Owns the gameplay Hints overlay and the interactive Visual Keymap Editor overlay
 * (widget dragging, alignment snapping, inspector bar, and collapsible tool palette).
 */
internal class OverlayEditorController(
    private val context: Context,
    private val mainHandler: Handler,
    private val palette: OverlayThemePalette,
    private val host: Host
) {

    interface Host {
        val targetPackage: String
        val activeSlot: Int
        val screenWidth: Int
        val screenHeight: Int
        val inGame: Boolean
        val isOverlayHidden: Boolean
        val positions: MutableList<KeyPositionManager.KeyPosition>
        val autoTaps: MutableList<KeyPositionManager.AutoTapEntry>
        val macros: MutableList<KeyPositionManager.MacroEntry>
        val radials: MutableList<KeyPositionManager.RadialEntry>
        val releaseTaps: MutableList<KeyPositionManager.ReleaseTapEntry>
        fun localizedContext(): Context
        fun ensureHudOverlay(): FrameLayout?
        fun getHudOverlay(): FrameLayout?
        fun baseOverlayParams(
            width: Int,
            height: Int,
            notFocusable: Boolean,
            notTouchable: Boolean
        ): WindowManager.LayoutParams
        fun addViewSafe(view: View, params: WindowManager.LayoutParams)
        fun removeViewSafe(view: View?)
        fun hideSoftKeyboard(view: View?)
        fun dismissActiveDialog()
        fun saveSlotData()
        fun loadSlotData()
        fun pushProfileToEngine()
        fun updateDisplayMetrics()
        fun restoreKeyboardMapping()
        fun onEnterEditMode()
        fun onExitEditModeToGame()
        fun setCursorIconVisibility(visible: Boolean)
        fun ensureCursorOnTop(force: Boolean)
        fun showMappingListDialog()
        fun showFpsConfigDialog(pos: KeyPositionManager.KeyPosition)
        fun showJoystickConfigDialog(pos: KeyPositionManager.KeyPosition)
        fun showMappedKeyDialog(pos: KeyPositionManager.KeyPosition, idx: Int)
        fun showAutoTapDialog(entry: KeyPositionManager.AutoTapEntry, idx: Int)
        fun showMacroEditorDialog(entry: KeyPositionManager.MacroEntry, idx: Int)
        fun showDelayEntryDialog(
            title: String,
            key: String,
            delay: Int,
            onSave: (String, Int) -> Unit,
            onDelete: () -> Unit
        )
        fun showKeyCaptureDialog(
            title: String,
            allowLeftClick: Boolean = true,
            onResult: (String) -> Unit
        )
        fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onClick: () -> Unit): View
    }

    var hintsOverlay: FrameLayout? = null
        private set
    var editorOverlay: FrameLayout? = null
        private set
    private var editorGuideLayer: SwipeLineOverlayView? = null
    private var overlapBannerView: TextView? = null

    var editMode: Boolean = false
    var hintsVisible: Boolean = true
    var selectedWidgetTag: String? = null

    private var lastEditorBgTapMs = 0L
    private var lastEditorBgTapX = 0f
    private var lastEditorBgTapY = 0f
    private var editorPaletteX = -1
    private var editorPaletteY = -1
    private var editorPaletteCollapsed = true

    fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int = when {
        pos.sizeRatio > 0f -> (pos.sizeRatio * host.screenWidth).toInt().coerceIn(context.dp(24), 600)
        pos.size > 0 -> pos.size.coerceIn(context.dp(24), 600)
        else -> defaultPx
    }

    fun clearOverlays() {
        hintsOverlay = null
        host.removeViewSafe(editorOverlay)
        editorOverlay = null
        editorGuideLayer = null
    }

    fun updateHintsOverlay() {
        hintsOverlay?.let { host.getHudOverlay()?.removeView(it) }
        hintsOverlay = null
        if (!host.inGame || editMode || !hintsVisible) return

        val opacityPct = AppPreferences.getOverlayOpacity(context, host.targetPackage)
        if (opacityPct <= 0) return

        val root = FrameLayout(context).apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
        }
        val opacity = (opacityPct / 100f).coerceIn(0f, 1.0f)
        val scale = (AppPreferences.getOverlaySize(context, host.targetPackage) / 25f).coerceIn(0.5f, 2.5f)
        root.alpha = opacity

        host.positions.forEach { pos ->
            if (pos.key == "KEY_SWITCH_MAPPING") return@forEach
            val defaultSz = if (pos.key == "KEY_WASD_JOYSTICK") context.dp(130) else context.dp(44)
            val baseSz = resolveWidgetSizePx(pos, defaultSz)
            val sz = (baseSz * scale).toInt().coerceIn(context.dp(20), 600)
            val kv = OverlayKeyView(context).apply {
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
                leftMargin = (AppPreferences.coordToRatioX(pos.x) * host.screenWidth - sz / 2f).toInt()
                topMargin = (AppPreferences.coordToRatioY(pos.y) * host.screenHeight - sz / 2f).toInt()
            }
            root.addView(kv, lp)
        }

        hintsOverlay = root
        host.ensureHudOverlay()?.addView(
            root,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    fun toggleEditMode(enable: Boolean, save: Boolean = true) {
        if (editMode == enable) return
        editMode = enable
        selectedWidgetTag = null
        runCatching { ShizukuServiceManager.service?.setMapperPaused(enable) }

        if (!enable) {
            host.hideSoftKeyboard(editorOverlay)
            host.dismissActiveDialog()
            host.removeViewSafe(editorOverlay)
            editorOverlay = null
            if (save) {
                host.saveSlotData()
            } else {
                host.loadSlotData()
            }
            if (host.inGame) {
                host.onExitEditModeToGame()
                updateHintsOverlay()
                host.restoreKeyboardMapping()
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
        host.updateDisplayMetrics()
        host.onEnterEditMode()
        host.removeViewSafe(hintsOverlay); hintsOverlay = null
        host.removeViewSafe(editorOverlay); editorOverlay = null
        editorGuideLayer = null

        val root = FrameLayout(context).apply {
            setBackgroundColor(0x55000000)
            clipChildren = false
        }
        editorOverlay = root
        val params = host.baseOverlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            notFocusable = true,
            notTouchable = false
        ).apply {
            title = "AF-Editor"
        }
        host.addViewSafe(root, params)
        rebuildEditorViews()
        host.setCursorIconVisibility(!host.isOverlayHidden)
        mainHandler.post { host.ensureCursorOnTop(force = true) }
    }

    private fun currentWasdLabels(): Array<String> {
        val kp = AppPreferences.keyPositionsPrefs(context)
        val u = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyUp(host.targetPackage, host.activeSlot), "KEY_W") ?: "KEY_W")
        val d = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyDown(host.targetPackage, host.activeSlot), "KEY_S") ?: "KEY_S")
        val l = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyLeft(host.targetPackage, host.activeSlot), "KEY_A") ?: "KEY_A")
        val r = EvdevKeyMapper.toShortLabel(kp.getString(KeyPositionManager.joyKeyRight(host.targetPackage, host.activeSlot), "KEY_D") ?: "KEY_D")
        return arrayOf(u, d, l, r)
    }

    private fun addEditorInspectorBar(root: FrameLayout, loc: Context) {
        val tag = selectedWidgetTag ?: return
        var labelText = ""
        var currentSizePx: Int? = null
        var onResizeStep: ((Int) -> Unit)? = null
        var onEditAction: (() -> Unit)? = null
        var onDeleteAction: (() -> Unit)? = null

        when {
            tag.startsWith("pos_") -> {
                val idx = tag.removePrefix("pos_").toIntOrNull() ?: return
                val pos = host.positions.getOrNull(idx) ?: return
                labelText = when (pos.key) {
                    "KEY_WASD_JOYSTICK" -> "WASD"
                    "KEY_FPS_LOOK" -> "Look"
                    "KEY_HIDE_OVERLAY" -> "Hide"
                    else -> EvdevKeyMapper.toShortLabel(pos.key)
                }
                val defaultSz = if (pos.key == "KEY_WASD_JOYSTICK") context.dp(130) else context.dp(52)
                currentSizePx = resolveWidgetSizePx(pos, defaultSz)
                onResizeStep = { deltaPx ->
                    val next = (resolveWidgetSizePx(pos, defaultSz) + deltaPx).coerceIn(context.dp(24), 600)
                    pos.size = 0
                    pos.sizeRatio = next.toFloat() / host.screenWidth.coerceAtLeast(1)
                    rebuildEditorViews()
                }
                onEditAction = {
                    when (pos.key) {
                        "KEY_FPS_LOOK" -> host.showFpsConfigDialog(pos)
                        "KEY_WASD_JOYSTICK" -> host.showJoystickConfigDialog(pos)
                        "KEY_HIDE_OVERLAY" -> host.showKeyCaptureDialog(loc.getString(R.string.menu_hide_overlay), allowLeftClick = false) { newKey ->
                            AppPreferences.keyPositionsPrefs(context).edit()
                                .putString(KeyPositionManager.hideOverlayKey(host.targetPackage, host.activeSlot), newKey)
                                .apply()
                            host.pushProfileToEngine()
                            rebuildEditorViews()
                        }
                        else -> host.showMappedKeyDialog(pos, idx)
                    }
                }
                onDeleteAction = {
                    val removed = host.positions.removeAt(idx)
                    if (removed.key == "KEY_HIDE_OVERLAY") {
                        AppPreferences.keyPositionsPrefs(context).edit()
                            .putString(KeyPositionManager.hideOverlayKey(host.targetPackage, host.activeSlot), "")
                            .apply()
                        host.pushProfileToEngine()
                    }
                    selectedWidgetTag = null
                    rebuildEditorViews()
                }
            }
            tag.startsWith("at_") -> {
                val idx = tag.removePrefix("at_").toIntOrNull() ?: return
                val at = host.autoTaps.getOrNull(idx) ?: return
                labelText = "Auto ${EvdevKeyMapper.toShortLabel(at.key)}"
                onEditAction = { host.showAutoTapDialog(at, idx) }
                onDeleteAction = { host.autoTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
            }
            tag.startsWith("macro_") -> {
                val idx = tag.removePrefix("macro_").toIntOrNull() ?: return
                val m = host.macros.getOrNull(idx) ?: return
                labelText = "Macro ${EvdevKeyMapper.toShortLabel(m.key)}"
                onEditAction = { host.showMacroEditorDialog(m, idx) }
                onDeleteAction = { host.macros.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
            }
            tag.startsWith("radial_") -> {
                val idx = tag.removePrefix("radial_").toIntOrNull() ?: return
                val rd = host.radials.getOrNull(idx) ?: return
                labelText = "Radial ${EvdevKeyMapper.toShortLabel(rd.key)}"
                onEditAction = {
                    host.showDelayEntryDialog("Radial skill", rd.key, rd.delay,
                        onSave = { k, d -> rd.key = k; rd.delay = d; rebuildEditorViews() },
                        onDelete = { host.radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
                onDeleteAction = { host.radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
            }
            tag.startsWith("rt_") -> {
                val idx = tag.removePrefix("rt_").toIntOrNull() ?: return
                val rt = host.releaseTaps.getOrNull(idx) ?: return
                labelText = "Rel ${EvdevKeyMapper.toShortLabel(rt.key)}"
                onEditAction = {
                    host.showDelayEntryDialog("Release tap", rt.key, rt.ms,
                        onSave = { k, d -> rt.key = k; rt.ms = d; rebuildEditorViews() },
                        onDelete = { host.releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
                onDeleteAction = { host.releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
            }
            else -> return
        }

        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(context.dp(8), 0, context.dp(4), 0)
        }
        bar.addView(TextView(context).apply {
            text = labelText
            setTextColor(palette.textPrimary)
            textSize = 12f
            typeface = mediumType
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = context.dp(96)
            setPadding(context.dp(4), 0, context.dp(8), 0)
        })

        fun addSep() {
            bar.addView(View(context).apply {
                setBackgroundColor(palette.strokeSubtle)
                layoutParams = LinearLayout.LayoutParams(context.dp(1), context.dp(20))
            })
        }

        if (currentSizePx != null && onResizeStep != null) {
            val sizeDp = (currentSizePx / context.resources.displayMetrics.density).toInt()
            addSep()
            bar.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_af_minus)
                setColorFilter(palette.textPrimary)
                setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
                contentDescription = loc.getString(R.string.editor_inspector_decrease)
                layoutParams = LinearLayout.LayoutParams(context.dp(36), context.dp(36))
                setOnClickListener { onResizeStep(-context.dp(4)) }
            })
            bar.addView(TextView(context).apply {
                text = "${sizeDp}dp"
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = context.dp(40)
            })
            bar.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_af_plus)
                setColorFilter(palette.textPrimary)
                setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
                contentDescription = loc.getString(R.string.editor_inspector_increase)
                layoutParams = LinearLayout.LayoutParams(context.dp(36), context.dp(36))
                setOnClickListener { onResizeStep(context.dp(4)) }
            })
        }

        if (onEditAction != null) {
            addSep()
            bar.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_af_edit)
                setColorFilter(palette.textPrimary)
                setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
                contentDescription = loc.getString(R.string.editor_inspector_edit)
                layoutParams = LinearLayout.LayoutParams(context.dp(36), context.dp(36))
                setOnClickListener { onEditAction() }
            })
        }

        if (onDeleteAction != null) {
            addSep()
            bar.addView(host.makeSafeHeaderDeleteButton(context, loc) {
                onDeleteAction()
            }.apply {
                contentDescription = loc.getString(R.string.editor_inspector_delete)
            })
        }

        root.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                context.dp(40),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = context.dp(12)
            }
        )
    }

    private fun addHudOverlapWarningBanner(root: FrameLayout, loc: Context) {
        val banner = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.accentPrimary)
            background = palette.makeCardBg(palette.bgSurface, 0, palette.accentPrimary, 1)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            isClickable = false
            isFocusable = false
        }
        overlapBannerView = banner
        root.addView(
            banner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = context.dp(12)
                marginStart = context.dp(16)
                marginEnd = context.dp(16)
            }
        )
        refreshHudOverlapBanner(loc)
    }

    private fun refreshHudOverlapBanner(loc: Context) {
        val banner = overlapBannerView ?: return
        val warning = findHudOverlapWarning(loc)
        if (warning == null) {
            banner.visibility = View.GONE
        } else {
            banner.text = warning
            banner.visibility = View.VISIBLE
        }
    }

    private fun findHudOverlapWarning(loc: Context): String? {
        val w = host.screenWidth.coerceAtLeast(1)
        val h = host.screenHeight.coerceAtLeast(1)
        val joy = host.positions.firstOrNull { it.key == "KEY_WASD_JOYSTICK" }
        val fps = host.positions.firstOrNull { it.key == "KEY_FPS_LOOK" }
        val jx = joy?.let { AppPreferences.coordToRatioX(it.x) * w } ?: 0f
        val jy = joy?.let { AppPreferences.coordToRatioY(it.y) * h } ?: 0f
        val joyLimit = joy?.let { resolveWidgetSizePx(it, context.dp(130)) * 0.45f } ?: 0f
        val fx = fps?.let { AppPreferences.coordToRatioX(it.x) * w } ?: 0f
        val fy = fps?.let { AppPreferences.coordToRatioY(it.y) * h } ?: 0f
        val fpsLimit = context.dp(48).toFloat()

        val joyHits = mutableListOf<String>()
        val fpsHits = mutableListOf<String>()
        for (pos in host.positions) {
            if (pos.key == "KEY_WASD_JOYSTICK" || pos.key == "KEY_FPS_LOOK" ||
                pos.key == "KEY_HIDE_OVERLAY" || pos.key == "KEY_SWITCH_MAPPING"
            ) continue
            val px = AppPreferences.coordToRatioX(pos.x) * w
            val py = AppPreferences.coordToRatioY(pos.y) * h
            val label = EvdevKeyMapper.toShortLabel(pos.key)
            if (joy != null && hypot(px - jx, py - jy) < joyLimit) joyHits += label
            if (fps != null && hypot(px - fx, py - fy) < fpsLimit) fpsHits += label
        }

        val parts = mutableListOf<String>()
        if (joyHits.isNotEmpty()) {
            parts += loc.getString(R.string.editor_overlap_wasd, joyHits.distinct().joinToString(", "))
        }
        if (fpsHits.isNotEmpty()) {
            parts += loc.getString(R.string.editor_overlap_fps, fpsHits.distinct().joinToString(", "))
        }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    @SuppressLint("ClickableViewAccessibility")
    fun rebuildEditorViews() {
        val root = editorOverlay ?: return
        root.removeAllViews()

        // Swipe connector lines & alignment guides layer
        val lineLayer = SwipeLineOverlayView(context, host.positions, host.screenWidth, host.screenHeight, palette.accentPrimary)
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
                        hypot(ev.x - lastEditorBgTapX, ev.y - lastEditorBgTapY) <= context.dp(32)
                    ) {
                        lastEditorBgTapMs = 0L
                        val xPct = AppPreferences.ratioToPercent(ev.x / host.screenWidth.coerceAtLeast(1))
                        val yPct = AppPreferences.ratioToPercent(ev.y / host.screenHeight.coerceAtLeast(1))
                        val newPos = KeyPositionManager.KeyPosition("KEY_SPACE", xPct, yPct, context.dp(52))
                        host.positions.add(newPos)
                        val newIdx = host.positions.lastIndex
                        selectedWidgetTag = "pos_$newIdx"
                        rebuildEditorViews()
                        host.showKeyCaptureDialog(host.localizedContext().getString(R.string.menu_tap)) { k ->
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
        host.positions.toList().forEachIndexed { idx, pos ->
            if (pos.key == "KEY_SWITCH_MAPPING") return@forEachIndexed
            val tag = "pos_$idx"
            val isSelected = (selectedWidgetTag == tag)
            val label = when (pos.key) {
                "KEY_WASD_JOYSTICK" -> "WASD"
                "KEY_FPS_LOOK" -> "Look"
                "KEY_HIDE_OVERLAY" -> "Hide\n[${EvdevKeyMapper.toShortLabel(AppPreferences.keyPositionsPrefs(context).getString(KeyPositionManager.hideOverlayKey(host.targetPackage, host.activeSlot), "").orEmpty())}]"
                "KEY_SWITCH_MAPPING" -> "Swap\n[${EvdevKeyMapper.toShortLabel(AppPreferences.getSwitchKey(context, host.targetPackage))}]"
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
            val defaultSz = if (pos.key == "KEY_WASD_JOYSTICK") context.dp(130) else context.dp(52)
            val sizePx = resolveWidgetSizePx(pos, defaultSz)
            val kv = OverlayKeyView(context).apply {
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
                leftMargin = (AppPreferences.coordToRatioX(pos.x) * host.screenWidth - sizePx / 2f).toInt()
                    .coerceIn(0, (host.screenWidth - sizePx).coerceAtLeast(0))
                topMargin = (AppPreferences.coordToRatioY(pos.y) * host.screenHeight - sizePx / 2f).toInt()
                    .coerceIn(0, (host.screenHeight - sizePx).coerceAtLeast(0))
            }
            attachDraggableKey(
                kv, lp,
                onMove = { cx, cy ->
                    pos.x = AppPreferences.ratioToPercent(cx / host.screenWidth)
                    pos.y = AppPreferences.ratioToPercent(cy / host.screenHeight)
                    lineLayer.invalidate()
                    refreshHudOverlapBanner(host.localizedContext())
                },
                onResize = { newSize ->
                    pos.size = 0
                    pos.sizeRatio = newSize.toFloat() / host.screenWidth.coerceAtLeast(1)
                    refreshHudOverlapBanner(host.localizedContext())
                },
                onDelete = {
                    val removed = host.positions.removeAt(idx)
                    if (removed.key == "KEY_HIDE_OVERLAY") {
                        AppPreferences.keyPositionsPrefs(context).edit()
                            .putString(KeyPositionManager.hideOverlayKey(host.targetPackage, host.activeSlot), "")
                            .apply()
                        host.pushProfileToEngine()
                    } else if (removed.key == "KEY_SWITCH_MAPPING") {
                        AppPreferences.setSwitchKey(context, host.targetPackage, "")
                        host.pushProfileToEngine()
                    }
                    selectedWidgetTag = null
                    rebuildEditorViews()
                },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    when (pos.key) {
                        "KEY_FPS_LOOK" -> host.showFpsConfigDialog(pos)
                        "KEY_WASD_JOYSTICK" -> host.showJoystickConfigDialog(pos)
                        "KEY_HIDE_OVERLAY" -> host.showKeyCaptureDialog("Hide overlay key", allowLeftClick = false) { newKey ->
                            AppPreferences.keyPositionsPrefs(context).edit()
                                .putString(KeyPositionManager.hideOverlayKey(host.targetPackage, host.activeSlot), newKey)
                                .apply()
                            rebuildEditorViews()
                        }
                        "KEY_SWITCH_MAPPING" -> host.showKeyCaptureDialog("Switch mapping key", allowLeftClick = false) { newKey ->
                            AppPreferences.setSwitchKey(context, host.targetPackage, newKey)
                            rebuildEditorViews()
                        }
                        else -> host.showMappedKeyDialog(pos, idx)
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
                val endSz = context.dp(38)
                val endNode = OverlayKeyView(context).apply {
                    keyLabel = "END"
                    showDelete = false
                    resizable = false
                }
                val endLp = FrameLayout.LayoutParams(endSz, endSz).apply {
                    leftMargin = (AppPreferences.coordToRatioX(pos.swipeEndX) * host.screenWidth - endSz / 2f).toInt()
                        .coerceIn(0, (host.screenWidth - endSz).coerceAtLeast(0))
                    topMargin = (AppPreferences.coordToRatioY(pos.swipeEndY) * host.screenHeight - endSz / 2f).toInt()
                        .coerceIn(0, (host.screenHeight - endSz).coerceAtLeast(0))
                }
                attachDraggableKey(
                    endNode, endLp,
                    onMove = { cx, cy ->
                        pos.swipeEndX = AppPreferences.ratioToPercent(cx / host.screenWidth)
                        pos.swipeEndY = AppPreferences.ratioToPercent(cy / host.screenHeight)
                        lineLayer.invalidate()
                    },
                    onResize = {},
                    onDelete = {},
                    onTap = {}
                )
                root.addView(endNode, endLp)
            }
        }

        host.autoTaps.toList().forEachIndexed { idx, at ->
            val tag = "at_$idx"
            addSpecialWidget(
                root, tag, "Auto tap\n[${EvdevKeyMapper.toShortLabel(at.key)}]", at.x, at.y,
                onMove = { cx, cy ->
                    at.x = AppPreferences.ratioToPercent(cx / host.screenWidth)
                    at.y = AppPreferences.ratioToPercent(cy / host.screenHeight)
                },
                onDelete = { host.autoTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = { selectedWidgetTag = tag; rebuildEditorViews(); host.showAutoTapDialog(at, idx) }
            )
        }
        host.macros.toList().forEachIndexed { idx, m ->
            val tag = "macro_$idx"
            addSpecialWidget(
                root, tag, "Macro\n[${EvdevKeyMapper.toShortLabel(m.key)}]", m.x, m.y,
                onMove = { cx, cy ->
                    m.x = AppPreferences.ratioToPercent(cx / host.screenWidth)
                    m.y = AppPreferences.ratioToPercent(cy / host.screenHeight)
                },
                onDelete = { host.macros.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = { selectedWidgetTag = tag; rebuildEditorViews(); host.showMacroEditorDialog(m, idx) }
            )
        }
        host.radials.toList().forEachIndexed { idx, r ->
            val tag = "radial_$idx"
            addSpecialWidget(
                root, tag, "Radial\n[${EvdevKeyMapper.toShortLabel(r.key)}]", r.x, r.y,
                onMove = { cx, cy ->
                    r.x = AppPreferences.ratioToPercent(cx / host.screenWidth)
                    r.y = AppPreferences.ratioToPercent(cy / host.screenHeight)
                },
                onDelete = { host.radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    host.showDelayEntryDialog("Radial", r.key, r.delay,
                        onSave = { k, d -> r.key = k; r.delay = d; rebuildEditorViews() },
                        onDelete = { host.radials.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
            )
        }
        host.releaseTaps.toList().forEachIndexed { idx, rt ->
            val tag = "rt_$idx"
            addSpecialWidget(
                root, tag, "Release tap\n[${EvdevKeyMapper.toShortLabel(rt.key)}]", rt.x, rt.y,
                onMove = { cx, cy ->
                    rt.x = AppPreferences.ratioToPercent(cx / host.screenWidth)
                    rt.y = AppPreferences.ratioToPercent(cy / host.screenHeight)
                },
                onDelete = { host.releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() },
                onTap = {
                    selectedWidgetTag = tag
                    rebuildEditorViews()
                    host.showDelayEntryDialog("Release tap", rt.key, rt.ms,
                        onSave = { k, d -> rt.key = k; rt.ms = d; rebuildEditorViews() },
                        onDelete = { host.releaseTaps.removeAt(idx); selectedWidgetTag = null; rebuildEditorViews() }
                    )
                }
            )
        }

        // Render docked Hallmark Darkroom Selected Widget Inspector Bar (ideal for compact small buttons)
        val loc = host.localizedContext()
        addEditorInspectorBar(root, loc)
        addHudOverlapWarningBanner(root, loc)

        // Draggable, collapsible, localized floating key palette window (2-column descriptive cards)
        val paletteW = context.dp(296).coerceAtMost((host.screenWidth - context.dp(24)).coerceAtLeast(context.dp(220)))
        val paletteView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            elevation = 0f
            setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        }

        // Compute initial/clamped position
        val initX = if (editorPaletteX >= 0) {
            editorPaletteX.coerceIn(0, (host.screenWidth - paletteW).coerceAtLeast(0))
        } else {
            ((host.screenWidth - paletteW) / 2).coerceAtLeast(0)
        }
        val initY = if (editorPaletteY >= 0) {
            editorPaletteY.coerceIn(0, (host.screenHeight - context.dp(96)).coerceAtLeast(0))
        } else {
            context.dp(12)
        }
        val paletteLp = FrameLayout.LayoutParams(
            paletteW,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = initX
            topMargin = initY
        }

        // Draggable header bar: grip + localized title on left, collapse button on right
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                context.dp(38)
            )
        }
        val dragHandle = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            contentDescription = loc.getString(R.string.palette_title)
            addView(ToolIconView(context, "grip", palette.textMuted).apply {
                layoutParams = LinearLayout.LayoutParams(context.dp(18), context.dp(18)).apply { marginEnd = context.dp(8) }
            })
            addView(TextView(context).apply {
                text = loc.getString(R.string.palette_title)
                setTextColor(palette.textPrimary)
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
                    val maxL = (host.screenWidth - paletteView.width.coerceAtLeast(paletteW)).coerceAtLeast(0)
                    val maxT = (host.screenHeight - paletteView.height.coerceAtLeast(context.dp(80))).coerceAtLeast(0)
                    paletteLp.leftMargin = (dragStartL + (ev.rawX - dragDownX).toInt()).coerceIn(0, maxL)
                    paletteLp.topMargin = (dragStartT + (ev.rawY - dragDownY).toInt()).coerceIn(0, maxT)
                    editorPaletteX = paletteLp.leftMargin
                    editorPaletteY = paletteLp.topMargin
                    paletteView.layoutParams = paletteLp
                    true
                }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }
        val activeSlotName = AppPreferences.getSlotName(context, host.targetPackage, host.activeSlot)
        val switchMapBtn = TextView(context).apply {
            text = activeSlotName
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.accentPrimary)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            setPadding(context.dp(8), 0, context.dp(8), 0)
            contentDescription = loc.getString(R.string.menu_switch_mapping)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, context.dp(32)).apply {
                marginEnd = context.dp(6)
            }
            maxWidth = context.dp(116)
            setOnClickListener { host.showMappingListDialog() }
        }
        val collapseBtn = ImageView(context).apply {
            setImageResource(if (editorPaletteCollapsed) R.drawable.ic_af_plus else R.drawable.ic_af_minus)
            setColorFilter(palette.textPrimary)
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            contentDescription = if (editorPaletteCollapsed) loc.getString(R.string.expand_tabs) else loc.getString(R.string.collapse_tabs)
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(context.dp(32), context.dp(32))
            setOnClickListener {
                editorPaletteCollapsed = !editorPaletteCollapsed
                rebuildEditorViews()
            }
        }
        header.addView(dragHandle)
        header.addView(switchMapBtn)
        header.addView(collapseBtn)
        paletteView.addView(header)

        // Collapsible 2-column descriptive card grid wrapped in height-capped ScrollView
        if (!editorPaletteCollapsed) {
            val maxGridH = (host.screenHeight * 0.56f).toInt().coerceAtLeast(context.dp(180))
            val gridScroll = object : ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val cappedSpec = MeasureSpec.makeMeasureSpec(maxGridH, MeasureSpec.AT_MOST)
                    super.onMeasure(widthMeasureSpec, cappedSpec)
                }
            }.apply {
                isVerticalScrollBarEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = context.dp(8) }
            }
            val grid = GridLayout(context).apply {
                columnCount = 2
                useDefaultMargins = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val gap = context.dp(8)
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
                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    contentDescription = "$titleText — $descText"
                    background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                    setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
                    addView(ToolIconView(context, iconKind, palette.textPrimary).apply {
                        layoutParams = LinearLayout.LayoutParams(context.dp(18), context.dp(18)).apply { marginEnd = context.dp(8) }
                    })
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(context).apply {
                            text = titleText
                            textSize = 12f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(palette.textPrimary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            includeFontPadding = false
                        })
                        addView(TextView(context).apply {
                            text = descText
                            textSize = 11f
                            setTextColor(palette.textMuted)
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
                    height = context.dp(52)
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
                host.positions.add(KeyPositionManager.KeyPosition("KEY_SPACE", 50f, 50f, context.dp(52)))
                selectedWidgetTag = "pos_${host.positions.lastIndex}"
                rebuildEditorViews()
            }
            addTile("wasd", R.string.menu_wasd, R.string.palette_desc_wasd, 0xFF4CAF50.toInt(), 0, 1) {
                val existingIdx = host.positions.indexOfFirst { it.key == "KEY_WASD_JOYSTICK" }
                if (existingIdx < 0) {
                    host.positions.add(KeyPositionManager.KeyPosition("KEY_WASD_JOYSTICK", 20f, 72f, context.dp(130)))
                    selectedWidgetTag = "pos_${host.positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            addTile("fps", R.string.menu_fps_view, R.string.palette_desc_fps, 0xFFFF9800.toInt(), 1, 0) {
                val existingIdx = host.positions.indexOfFirst { it.key == "KEY_FPS_LOOK" }
                if (existingIdx < 0) {
                    host.positions.add(KeyPositionManager.KeyPosition("KEY_FPS_LOOK", 72f, 50f, context.dp(56)))
                    selectedWidgetTag = "pos_${host.positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            addTile("auto", R.string.menu_auto_tap, R.string.palette_desc_auto, 0xFF2196F3.toInt(), 1, 1) {
                host.autoTaps.add(KeyPositionManager.AutoTapEntry("KEY_E", 10, 60f, 60f, false))
                selectedWidgetTag = "at_${host.autoTaps.lastIndex}"
                rebuildEditorViews()
            }
            addTile("macro", R.string.menu_macro, R.string.palette_desc_macro, 0xFFEF5350.toInt(), 2, 0) {
                val entry = KeyPositionManager.MacroEntry("KEY_Q", "", 45f, 40f)
                host.macros.add(entry)
                val newIdx = host.macros.lastIndex
                selectedWidgetTag = "macro_$newIdx"
                rebuildEditorViews()
                host.showMacroEditorDialog(entry, newIdx)
            }
            addTile("radial", R.string.menu_radial, R.string.palette_desc_radial, 0xFF94A3B8.toInt(), 2, 1) {
                host.radials.add(KeyPositionManager.RadialEntry("KEY_R", 100, 80f, 70f))
                selectedWidgetTag = "radial_${host.radials.lastIndex}"
                rebuildEditorViews()
            }
            addTile("release", R.string.menu_release_tap, R.string.palette_desc_release, 0xFF00BCD4.toInt(), 3, 0) {
                host.releaseTaps.add(KeyPositionManager.ReleaseTapEntry("KEY_F", 100, 55f, 65f))
                selectedWidgetTag = "rt_${host.releaseTaps.lastIndex}"
                rebuildEditorViews()
            }
            addTile("hide", R.string.menu_hide_overlay, R.string.palette_desc_hide, 0xFFBA68C8.toInt(), 3, 1) {
                val existingIdx = host.positions.indexOfFirst { it.key == "KEY_HIDE_OVERLAY" }
                if (existingIdx < 0) {
                    host.positions.add(KeyPositionManager.KeyPosition("KEY_HIDE_OVERLAY", 25f, 25f, context.dp(52)))
                    selectedWidgetTag = "pos_${host.positions.lastIndex}"
                } else {
                    selectedWidgetTag = "pos_$existingIdx"
                }
                rebuildEditorViews()
            }
            gridScroll.addView(grid)
            paletteView.addView(gridScroll)
        }

        // Pinned footer: Cancel & Save
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(8) }
        }
        footer.addView(
            palette.makePillButton(context, loc.getString(R.string.cancel), palette.bgSecondary, heightDp = 40, radiusDp = 0) {
                toggleEditMode(false, save = false)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, context.dp(40), 1f).apply { marginEnd = context.dp(4) }
            }
        )
        footer.addView(
            palette.makePillButton(context, loc.getString(R.string.save), palette.accentPrimary, heightDp = 40, radiusDp = 0) {
                toggleEditMode(false, save = true)
            }.apply {
                setTextColor(palette.accentInk)
                layoutParams = LinearLayout.LayoutParams(0, context.dp(40), 1f).apply { marginStart = context.dp(4) }
            }
        )
        paletteView.addView(footer)

        root.addView(paletteView, paletteLp)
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
        val sz = context.dp(60)
        val isSelected = (selectedWidgetTag == tag)
        val kv = OverlayKeyView(context).apply {
            keyLabel = label
            showDelete = isSelected
            isSelectedKey = isSelected
            resizable = false
        }
        val lp = FrameLayout.LayoutParams(sz, sz).apply {
            leftMargin = (AppPreferences.coordToRatioX(coordX) * host.screenWidth - sz / 2f).toInt()
                .coerceIn(0, (host.screenWidth - sz).coerceAtLeast(0))
            topMargin = (AppPreferences.coordToRatioY(coordY) * host.screenHeight - sz / 2f).toInt()
                .coerceIn(0, (host.screenHeight - sz).coerceAtLeast(0))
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
                    if (abs(dx) > context.dp(5) || abs(dy) > context.dp(5)) {
                        moved = true
                        if (downInDelete) {
                            downInDelete = false
                            mainHandler.removeCallbacks(disarmDeleteRunnable)
                            view.deleteArmed = false
                        }
                    }
                    if (downInDelete) return@setOnTouchListener true
                    if (resizing) {
                        val nw = (startW + maxOf(dx, dy)).coerceIn(context.dp(24), 600)
                        lp.width = nw; lp.height = nw
                        view.layoutParams = lp
                        onResize(nw)
                    } else {
                        val rawLeft = (startL + dx).coerceIn(0, (host.screenWidth - lp.width).coerceAtLeast(0))
                        val rawTop = (startT + dy).coerceIn(0, (host.screenHeight - lp.height).coerceAtLeast(0))
                        var cx = rawLeft + lp.width / 2f
                        var cy = rawTop + lp.height / 2f
                        val snapThresh = context.dp(8).toFloat()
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
                        testCandidateX(host.screenWidth / 2f)
                        testCandidateY(host.screenHeight / 2f)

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
                        lp.leftMargin = (cx - lp.width / 2f).toInt().coerceIn(0, (host.screenWidth - lp.width).coerceAtLeast(0))
                        lp.topMargin = (cy - lp.height / 2f).toInt().coerceIn(0, (host.screenHeight - lp.height).coerceAtLeast(0))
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
}

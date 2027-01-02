package com.dha.axisforge.ui.overlay

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import java.io.File
import kotlin.math.abs

internal class OverlayQuickMenuController(
    private val serviceContext: Context,
    private val windowManager: WindowManager,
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
        val isEditMode: Boolean
        val isOverlayHidden: Boolean
        val isHintsVisible: Boolean
        fun baseOverlayParams(
            width: Int,
            height: Int,
            notFocusable: Boolean,
            notTouchable: Boolean
        ): WindowManager.LayoutParams
        fun addViewSafe(view: View, params: WindowManager.LayoutParams)
        fun removeViewSafe(view: View?)
        fun onEditClicked()
        fun onSettingsClicked()
        fun onCrosshairClicked()
        fun onMappingsClicked()
        fun onToggleHintsClicked()
        fun onResetAimClicked()
        fun onHideOverlayClicked()
        fun onExitClicked()
    }

    companion object {
        private const val BUBBLE_AUTO_TUCK_MS = 3000L
    }

    var bubbleView: View? = null
        private set
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var menuView: View? = null
    private var bubbleTucked = false
    private val bubbleAutoTuckRunnable = Runnable { tuckFloatingBubble() }

    val isMenuOpen: Boolean get() = menuView != null
    private val dp get() = palette::dp

    fun setupFloatingBubble() {
        host.removeViewSafe(bubbleView)
        if (!host.inGame) {
            bubbleView = null
            bubbleParams = null
            return
        }
        val size = dp(AppPreferences.getFloatIconSizeDp(serviceContext))
        val maxX = (host.screenWidth - size).coerceAtLeast(0)
        val maxY = (host.screenHeight - size).coerceAtLeast(0)
        val savedXRatio = AppPreferences.getBubblePosXRatio(serviceContext, host.targetPackage)
        val savedYRatio = AppPreferences.getBubblePosYRatio(serviceContext, host.targetPackage)
        val params = host.baseOverlayParams(size, size, notFocusable = true, notTouchable = false).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedXRatio >= 0f) (savedXRatio * maxX).toInt().coerceIn(0, maxX) else dp(16).coerceIn(0, maxX)
            y = if (savedYRatio >= 0f) (savedYRatio * maxY).toInt().coerceIn(0, maxY) else (host.screenHeight / 3).coerceIn(0, maxY)
            title = "AF-Logo"
        }
        val baseAlpha = AppPreferences.getFloatIconOpacity(serviceContext) / 100f
        val customIconPath = AppPreferences.getFloatIconPath(serviceContext)
        val customBmp = customIconPath?.takeIf { File(it).exists() }?.let {
            runCatching { BitmapFactory.decodeFile(it) }.getOrNull()
        }
        val bubble = ImageView(serviceContext).apply {
            if (customBmp != null) {
                setImageBitmap(customBmp)
            } else {
                setImageResource(R.mipmap.app_icon_nobg)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = serviceContext.getString(R.string.menu_title)
            elevation = dp(6).toFloat()
            alpha = baseAlpha
            setBackgroundColor(Color.TRANSPARENT)
        }
        var initX = 0
        var initY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        bubble.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    untuckFloatingBubble(reschedule = false)
                    initX = params.x
                    initY = params.y
                    downX = ev.rawX
                    downY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt()
                    val dy = (ev.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = (initX + dx).coerceIn(0, (host.screenWidth - size).coerceAtLeast(0))
                    params.y = (initY + dy).coerceIn(0, (host.screenHeight - size).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(bubble, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleMenu()
                    } else {
                        val curMaxX = (host.screenWidth - size).coerceAtLeast(1)
                        val curMaxY = (host.screenHeight - size).coerceAtLeast(1)
                        AppPreferences.setBubblePosXRatio(serviceContext, host.targetPackage, params.x.toFloat() / curMaxX)
                        AppPreferences.setBubblePosYRatio(serviceContext, host.targetPackage, params.y.toFloat() / curMaxY)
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
        host.addViewSafe(bubble, params)
        scheduleBubbleAutoTuck()
    }

    fun scheduleBubbleAutoTuck() {
        mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        if (host.inGame && !host.isOverlayHidden && !host.isEditMode && menuView == null && bubbleView != null) {
            mainHandler.postDelayed(bubbleAutoTuckRunnable, BUBBLE_AUTO_TUCK_MS)
        }
    }

    private fun tuckFloatingBubble() {
        if (!host.inGame || host.isOverlayHidden || host.isEditMode || menuView != null) return
        val bv = bubbleView ?: return
        val bp = bubbleParams ?: return
        val size = bp.width.coerceAtLeast(dp(44))
        val snapLeft = (bp.x + size / 2) < (host.screenWidth / 2)
        bp.x = if (snapLeft) -(size / 2) else (host.screenWidth - size / 2)
        val baseAlpha = AppPreferences.getFloatIconOpacity(serviceContext) / 100f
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
            val maxX = (host.screenWidth - size).coerceAtLeast(0)
            bp.x = bp.x.coerceIn(0, maxX)
            bubbleTucked = false
            bv.alpha = AppPreferences.getFloatIconOpacity(serviceContext) / 100f
            runCatching { windowManager.updateViewLayout(bv, bp) }
        }
        if (reschedule) scheduleBubbleAutoTuck()
    }

    fun dismissMenu() {
        if (menuView != null) {
            host.removeViewSafe(menuView)
            menuView = null
        }
    }

    fun applyVisibility() {
        val bubbleVis = if (!host.inGame || host.isOverlayHidden) View.GONE else View.VISIBLE
        if (!host.isEditMode) bubbleView?.visibility = bubbleVis
        if (host.inGame && !host.isOverlayHidden && !host.isEditMode) {
            scheduleBubbleAutoTuck()
        } else {
            mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        }
    }

    fun onScreenSizeChanged() {
        val bp = bubbleParams ?: return
        val bv = bubbleView ?: return
        val sz = bp.width.coerceAtLeast(dp(44))
        val maxX = (host.screenWidth - sz).coerceAtLeast(0)
        val maxY = (host.screenHeight - sz).coerceAtLeast(0)
        val rx = AppPreferences.getBubblePosXRatio(serviceContext, host.targetPackage)
        val ry = AppPreferences.getBubblePosYRatio(serviceContext, host.targetPackage)
        bp.x = if (rx >= 0f) (rx * maxX).toInt().coerceIn(0, maxX) else bp.x.coerceIn(0, maxX)
        bp.y = if (ry >= 0f) (ry * maxY).toInt().coerceIn(0, maxY) else bp.y.coerceIn(0, maxY)
        bubbleTucked = false
        bv.alpha = AppPreferences.getFloatIconOpacity(serviceContext) / 100f
        runCatching { windowManager.updateViewLayout(bv, bp) }
        scheduleBubbleAutoTuck()
    }

    fun clearOverlays() {
        host.removeViewSafe(bubbleView)
        host.removeViewSafe(menuView)
        bubbleView = null
        bubbleParams = null
        menuView = null
        mainHandler.removeCallbacks(bubbleAutoTuckRunnable)
        bubbleTucked = false
    }

    fun toggleMenu() {
        if (menuView != null) {
            host.removeViewSafe(menuView)
            menuView = null
            scheduleBubbleAutoTuck()
            return
        }
        if (!host.inGame) return
        untuckFloatingBubble(reschedule = false)
        val panel = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            elevation = 0f
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val header = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val titleCol = LinearLayout(serviceContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(serviceContext).apply {
            text = AppPreferences.getSlotName(serviceContext, host.targetPackage, host.activeSlot)
            setTextColor(palette.textPrimary)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(TextView(serviceContext).apply {
            text = "AxisForge"
            setTextColor(palette.textMuted)
            textSize = 11f
        })
        val closeBtn = ImageView(serviceContext).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = serviceContext.getString(R.string.cancel)
            background = null
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { toggleMenu() }
        }
        header.addView(titleCol)
        header.addView(closeBtn)
        panel.addView(header)
        panel.addView(
            View(serviceContext).apply {
                setBackgroundColor(palette.strokeSubtle)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply { bottomMargin = dp(12) }
            }
        )

        val editBtn = palette.makePillButton(serviceContext, serviceContext.getString(R.string.btn_edit), palette.accentPrimary, heightDp = 40, radiusDp = 0) {
            toggleMenu()
            host.onEditClicked()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { bottomMargin = dp(8) }
        }
        panel.addView(editBtn)

        val grid = GridLayout(serviceContext).apply {
            columnCount = 2
            useDefaultMargins = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val gap = dp(8)
        fun addGridBtn(
            label: String,
            row: Int,
            col: Int,
            bg: Int = palette.bgElevated,
            stroke: Int = palette.strokeSubtle,
            onClick: () -> Unit
        ) {
            val btn = palette.makePillButton(serviceContext, label, bg, heightDp = 40, radiusDp = 0, strokeColor = stroke, onClick = onClick).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, dp(8), 0)
            }
            btn.layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(row),
                GridLayout.spec(col, 1f)
            ).apply {
                width = 0
                height = dp(40)
                setMargins(if (col == 0) 0 else gap / 2, if (row == 0) 0 else gap, if (col == 1) 0 else gap / 2, 0)
            }
            grid.addView(btn)
        }

        addGridBtn(serviceContext.getString(R.string.btn_setting), 0, 0) { toggleMenu(); host.onSettingsClicked() }
        addGridBtn(serviceContext.getString(R.string.btn_crosshair), 0, 1) { toggleMenu(); host.onCrosshairClicked() }
        addGridBtn(serviceContext.getString(R.string.menu_switch_mapping), 1, 0) { toggleMenu(); host.onMappingsClicked() }
        addGridBtn(
            serviceContext.getString(if (host.isHintsVisible) R.string.overlay_hints_on else R.string.overlay_hints_off),
            1, 1,
            bg = if (host.isHintsVisible) 0x26D9923B.toInt() else palette.bgElevated,
            stroke = if (host.isHintsVisible) palette.accentForge else palette.strokeSubtle
        ) {
            toggleMenu()
            host.onToggleHintsClicked()
        }
        addGridBtn(serviceContext.getString(R.string.overlay_hide_button), 2, 0, bg = palette.bgSecondary) {
            toggleMenu()
            host.onHideOverlayClicked()
        }
        val exitBtn = palette.makePillButton(
            serviceContext,
            serviceContext.getString(R.string.exit_app),
            bgColor = 0x1FD95C48.toInt(),
            heightDp = 40,
            radiusDp = 0,
            strokeColor = palette.accentDanger
        ) { host.onExitClicked() }.apply {
            setTextColor(palette.accentDanger)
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

        val resetBtn = palette.makePillButton(
            serviceContext,
            serviceContext.getString(R.string.overlay_quick_reset),
            bgColor = palette.bgElevated,
            heightDp = 40,
            radiusDp = 0,
            strokeColor = palette.strokeSubtle
        ) {
            toggleMenu()
            host.onResetAimClicked()
        }.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(8) }
        }
        panel.addView(resetBtn)

        val menuW = dp(272).coerceAtMost((host.screenWidth - dp(32)).coerceAtLeast(dp(220)))
        val params = host.baseOverlayParams(
            menuW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            notFocusable = true,
            notTouchable = false
        ).apply {
            gravity = Gravity.CENTER
            title = "AF-Menu"
        }
        menuView = panel
        host.addViewSafe(panel, params)
    }
}

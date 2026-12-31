package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.service.ShizukuServiceManager

object OverlayKeyCaptureDialog {

    interface Host {
        val mainHandler: Handler
        val screenWidth: Int
        val screenHeight: Int
        fun getKeyCaptureDialog(): AlertDialog?
        fun setKeyCaptureDialog(dlg: AlertDialog?)
        fun dismissKeyCaptureDialog()
        fun ensureCursorOnTop(force: Boolean)
        fun setMacroPickerOverlay(view: View?, params: WindowManager.LayoutParams?)
        fun clearMacroPickerOverlay()
        fun baseOverlayParams(
            width: Int,
            height: Int,
            notFocusable: Boolean,
            notTouchable: Boolean
        ): WindowManager.LayoutParams
    }

    fun showKeyCaptureDialog(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        title: String,
        allowLeftClick: Boolean = true,
        onClear: (() -> Unit)? = null,
        onCaptured: (String) -> Unit
    ) {
        val dp = palette::dp
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val svc = ShizukuServiceManager.service
        runCatching { svc?.beginRawKeyCapture() }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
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

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = title
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { cancelCapture() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val container = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        container.addView(TextView(ctx).apply {
            text = loc.getString(R.string.press_any_key)
            setTextColor(palette.textSecondary)
            textSize = 13f
            gravity = Gravity.CENTER
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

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
            footer.addView(palette.makePillButton(ctx, loc.getString(R.string.remove), palette.bgElevated, heightDp = 40, radiusDp = 0, strokeColor = palette.accentDanger) {
                completed = true
                runCatching { svc?.cancelRawKeyCapture() }
                dlg.dismiss()
                onClear()
            }.apply {
                setTextColor(palette.accentDanger)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
            })
        }
        footer.addView(palette.makePillButton(ctx, loc.getString(R.string.cancel), palette.bgSecondary, heightDp = 40, radiusDp = 0) {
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
                setTextColor(palette.textPrimary)
                stateListAnimator = null
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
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
                        host.mainHandler.postDelayed(this, 80L)
                        return
                    }
                    finishWith(captured)
                } else {
                    host.mainHandler.postDelayed(this, 80L)
                }
            }
        }
        host.dismissKeyCaptureDialog()
        dlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dlg.setOnDismissListener {
            if (host.getKeyCaptureDialog() === dlg) host.setKeyCaptureDialog(null)
            if (!completed) {
                completed = true
                runCatching { svc?.cancelRawKeyCapture() }
            }
        }
        host.setKeyCaptureDialog(dlg)
        dlg.show()
        host.mainHandler.post { host.ensureCursorOnTop(true) }
        host.mainHandler.postDelayed({
            if (host.getKeyCaptureDialog() === dlg) host.ensureCursorOnTop(true)
        }, 80L)
        host.mainHandler.postDelayed(pollCapture, 80L)
    }

    fun startMacroPositionPicker(
        serviceCtx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        onPicked: (Int, Int) -> Unit,
        onCancelled: () -> Unit
    ) {
        val dp = palette::dp
        host.clearMacroPickerOverlay()

        val overlay = FrameLayout(serviceCtx).apply {
            setBackgroundColor(0x22050914)
        }

        var targetX = -1f
        var targetY = -1f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accentForge
            strokeWidth = dp(2).toFloat()
            style = Paint.Style.STROKE
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accentForge
            style = Paint.Style.FILL
        }

        val canvasView = object : View(serviceCtx) {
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

        val banner = LinearLayout(serviceCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.accentForge, 1)
            setPadding(dp(12), dp(6), dp(6), dp(6))
        }
        val readout = TextView(serviceCtx).apply {
            text = loc.getString(R.string.macro_pick_prompt, loc.getString(R.string.macro_pos_initial))
            setTextColor(palette.textPrimary)
            fontFeatureSettings = "tnum"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(0, 0, dp(10), 0)
        }
        val cancelBtn = ImageView(serviceCtx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textPrimary)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.cancel)
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener {
                host.clearMacroPickerOverlay()
                onCancelled()
            }
        }
        banner.addView(readout)
        banner.addView(cancelBtn)

        canvasView.setOnTouchListener { _, ev ->
            val px = ev.rawX.toInt().coerceIn(0, host.screenWidth)
            val py = ev.rawY.toInt().coerceIn(0, host.screenHeight)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    targetX = px.toFloat()
                    targetY = py.toFloat()
                    readout.text = loc.getString(R.string.macro_pos_format, px, py)
                    canvasView.invalidate()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    host.clearMacroPickerOverlay()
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

        val params = host.baseOverlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            notFocusable = true,
            notTouchable = false
        ).apply { title = "AF-MacroPicker" }
        host.setMacroPickerOverlay(overlay, params)
        host.ensureCursorOnTop(true)
    }
}

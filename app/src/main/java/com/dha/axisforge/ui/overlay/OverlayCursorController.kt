package com.dha.axisforge.ui.overlay

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.service.ShizukuServiceManager
import java.io.File

internal class OverlayCursorController(
    private val serviceContext: Context,
    private val windowManager: WindowManager,
    private val mainHandler: Handler,
    private val host: Host
) {
    interface Host {
        val targetPackage: String
        val inGame: Boolean
        val isMenuOpen: Boolean
        val isEditMode: Boolean
        val topWindowSeq: Long
        fun bumpTopWindowSeq(): Long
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
    }

    companion object {
        private const val TAG = "AxisForgeOverlay"
    }

    var cursorView: FrameLayout? = null
        private set
    private var cursorIcon: ImageView? = null
    private var cursorParams: WindowManager.LayoutParams? = null
    private var lastCursorX = -1f
    private var lastCursorY = -1f
    private var lastCursorVisible = false
    private var lastFpsModeActive = false
    private var cursorChoreoRunning = false
    private var crosshairView: View? = null
    var cursorWindowSeq: Long = -1L
    private var cursorElevateScheduled = false
    private var idlePollScheduled = false

    private val elevateCursorRunnable = Runnable {
        cursorElevateScheduled = false
        ensureCursorOnTop()
    }

    private val idleCursorPollRunnable = Runnable {
        idlePollScheduled = false
        if (!cursorChoreoRunning) return@Runnable
        pollVirtualMouseAndScheduleNext()
    }

    private val cursorFrameCallback = Choreographer.FrameCallback {
        if (!cursorChoreoRunning) return@FrameCallback
        pollVirtualMouseAndScheduleNext()
    }

    private fun pollVirtualMouseAndScheduleNext() {
        var cursorVisible = false
        if (host.inGame) {
            val svc = ShizukuServiceManager.service
            if (svc != null && svc.isActive) {
                runCatching {
                    val vmPacked = svc.takeVirtualMouseStatePacked()
                    val fpsMode = (vmPacked and 1L) != 0L
                    val y = ((vmPacked ushr 1) and 0x7fffffffL).toInt()
                    val x = ((vmPacked ushr 32) and 0x7fffffffL).toInt()
                    cursorVisible = !fpsMode || host.isMenuOpen || host.isEditMode
                    updateCursorPosition(x, y, cursorVisible)
                    if (lastFpsModeActive != fpsMode) {
                        lastFpsModeActive = fpsMode
                        updateCrosshairVisibility()
                    }
                }
            }
        }
        if (!cursorChoreoRunning) return
        if (host.inGame && !cursorVisible) {
            // Cursor is hidden in FPS Look: throttle IPC to ~30Hz while still revealing within <= 33ms
            if (!idlePollScheduled) {
                idlePollScheduled = true
                mainHandler.postDelayed(idleCursorPollRunnable, 33L)
            }
        } else {
            Choreographer.getInstance().postFrameCallback(cursorFrameCallback)
        }
    }

    fun startChoreographer() {
        if (cursorChoreoRunning) return
        cursorChoreoRunning = true
        Choreographer.getInstance().postFrameCallback(cursorFrameCallback)
    }

    fun stopChoreographer() {
        cursorChoreoRunning = false
        idlePollScheduled = false
        mainHandler.removeCallbacks(idleCursorPollRunnable)
        runCatching { Choreographer.getInstance().removeFrameCallback(cursorFrameCallback) }
    }

    fun setupCursorOverlay() {
        host.removeViewSafe(cursorView)
        if (!host.inGame) {
            cursorView = null
            cursorIcon = null
            cursorParams = null
            return
        }
        val sz = AppPreferences.getCursorSizePx(serviceContext)
        val customPath = AppPreferences.getSelectedCursorPath(serviceContext)
        val skinIdx = AppPreferences.getSelectedCursorSkin(serviceContext)
        val iv = ImageView(serviceContext).apply {
            visibility = if (lastCursorVisible) View.VISIBLE else View.GONE
            val customBmp = customPath?.takeIf { File(it).exists() }?.let {
                runCatching { BitmapFactory.decodeFile(it) }.getOrNull()
            }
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
        val container = FrameLayout(serviceContext).apply {
            isClickable = false
            isFocusable = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addView(iv, FrameLayout.LayoutParams(sz, sz, Gravity.TOP or Gravity.START))
        }
        val params = host.baseOverlayParams(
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
        host.addViewSafe(container, params)
    }

    fun updateCursorPosition(x: Int, y: Int, visible: Boolean) {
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

    fun hideCursorImmediate() {
        lastCursorVisible = false
        cursorIcon?.visibility = View.GONE
        cursorView?.visibility = View.GONE
    }

    fun setIconVisibility(visible: Boolean) {
        cursorIcon?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setupCrosshairOverlay() {
        crosshairView?.let { host.getHudOverlay()?.removeView(it) }
        if (!host.inGame) {
            crosshairView = null
            return
        }
        val cfg = AppPreferences.loadCrosshair(serviceContext, host.targetPackage)
        if (!cfg.isAnyEnabled) {
            crosshairView = null
            return
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val density = serviceContext.resources.displayMetrics.density
        val v = object : View(serviceContext) {
            override fun onDraw(canvas: Canvas) {
                val cx = if (cfg.customPosition) width * cfg.posX else width / 2f
                val cy = if (cfg.customPosition) height * cfg.posY else height / 2f
                OverlayKeyView.drawCrosshair(canvas, cx, cy, cfg, density, paint)
            }
        }
        crosshairView = v
        host.ensureHudOverlay()?.addView(
            v,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        updateCrosshairVisibility()
    }

    fun updateCrosshairVisibility() {
        val cv = crosshairView ?: return
        val fpsOnly = AppPreferences.getFpsOnlyCrosshair(serviceContext, host.targetPackage)
        cv.visibility = if (host.inGame && (!fpsOnly || lastFpsModeActive)) View.VISIBLE else View.GONE
    }

    fun scheduleCursorElevate() {
        if (cursorElevateScheduled || cursorView == null || cursorParams == null) return
        if (cursorWindowSeq >= host.topWindowSeq) return
        cursorElevateScheduled = true
        mainHandler.post(elevateCursorRunnable)
    }

    fun ensureCursorOnTop(force: Boolean = false) {
        val container = cursorView ?: return
        val params = cursorParams ?: return
        if (!host.inGame) return
        if (!force && cursorWindowSeq >= host.topWindowSeq) return
        if (force) host.bumpTopWindowSeq()
        if (container.parent != null) {
            runCatching { windowManager.removeView(container) }
        }
        runCatching {
            windowManager.addView(container, params)
            cursorWindowSeq = host.topWindowSeq
        }.onFailure {
            Log.e(TAG, "ensureCursorOnTop failed: ${it.message}")
        }
    }

    fun clearOverlays() {
        host.removeViewSafe(cursorView)
        cursorView = null
        cursorIcon = null
        cursorParams = null
        lastCursorX = -1f
        lastCursorY = -1f
        lastCursorVisible = false
        crosshairView = null
        cursorWindowSeq = -1L
        cursorElevateScheduled = false
        idlePollScheduled = false
        mainHandler.removeCallbacks(elevateCursorRunnable)
        mainHandler.removeCallbacks(idleCursorPollRunnable)
    }
}

package com.dha.axisforge.ui.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.KeyPositionManager

internal class ToolIconView(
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

internal class SwipeLineOverlayView(
    context: Context,
    private val positions: List<KeyPositionManager.KeyPosition>,
    private val w: Int,
    private val h: Int,
    guideColor: Int
) : View(context) {
    var guideX: Float? = null
    var guideY: Float? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF00BCD4.toInt()
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = guideColor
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

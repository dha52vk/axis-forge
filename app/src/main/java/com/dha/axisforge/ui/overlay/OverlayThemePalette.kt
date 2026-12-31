package com.dha.axisforge.ui.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.ui.widget.dp as dpPx

/**
 * Shared Hallmark Darkroom dynamic overlay tokens (Dark amber & Light fibre paper)
 * and primitive view builders for FloatingOverlayService and extracted overlay dialogs.
 */
class OverlayThemePalette(private val context: Context) {

    fun isLight(): Boolean = when (AppPreferences.getThemeMode(context)) {
        "light" -> true
        "dark" -> false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO
    }

    val bgSurface: Int get() = if (isLight()) 0xF5F3EFE6.toInt() else 0xF51A1816.toInt()
    val bgElevated: Int get() = if (isLight()) 0xFFEAE4D8.toInt() else 0xFF221F1C.toInt()
    val bgSecondary: Int get() = if (isLight()) 0xFFE2DBCD.toInt() else 0xFF2B2723.toInt()
    val strokeSubtle: Int get() = if (isLight()) 0xFFC8BFB0.toInt() else 0xFF3E3934.toInt()
    val accentPrimary: Int get() = if (isLight()) 0xFFB8441E.toInt() else 0xFFD9923B.toInt()
    val accentInk: Int get() = if (isLight()) 0xFFF3EFE6.toInt() else 0xFF1A1816.toInt()
    val accentForge: Int get() = if (isLight()) 0xFFB8441E.toInt() else 0xFFD9923B.toInt()
    val accentDanger: Int get() = if (isLight()) 0xFFB83227.toInt() else 0xFFD95C48.toInt()
    val accentOk: Int get() = if (isLight()) 0xFF2F6F3E.toInt() else 0xFF7FB87A.toInt()
    val textPrimary: Int get() = if (isLight()) 0xFF1E1B18.toInt() else 0xFFEBE6DC.toInt()
    val textSecondary: Int get() = if (isLight()) 0xFF4A443D.toInt() else 0xFFC7C0B4.toInt()
    val textMuted: Int get() = if (isLight()) 0xFF70685E.toInt() else 0xFF968E82.toInt()

    fun dp(value: Int): Int = context.dpPx(value)

    fun makeCardBg(
        fillColor: Int,
        @Suppress("UNUSED_PARAMETER") radiusDp: Int = 0,
        strokeColor: Int = strokeSubtle,
        strokeDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = 0f
        if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
    }

    fun makePillButton(
        ctx: Context,
        label: String,
        bgColor: Int = bgElevated,
        heightDp: Int = 44,
        radiusDp: Int = 0,
        strokeColor: Int = strokeSubtle,
        onClick: () -> Unit
    ): Button = Button(ctx).apply {
        text = label
        setTextColor(if (bgColor == accentPrimary) accentInk else textPrimary)
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isAllCaps = false
        includeFontPadding = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(heightDp)
        minimumHeight = dp(heightDp)
        setPadding(dp(12), 0, dp(12), 0)
        background = makeCardBg(bgColor, radiusDp, strokeColor, if (bgColor == accentPrimary || bgColor == accentDanger) 0 else 1)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    class ToggleRow(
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

    fun makeToggleRow(
        ctx: Context,
        label: String,
        initial: Boolean,
        onChanged: ((Boolean) -> Unit)? = null
    ): ToggleRow {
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
            setColorFilter(accentInk)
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
                if (checked) 0x1FD9923B.toInt() else bgElevated,
                0,
                if (checked) accentForge else strokeSubtle,
                1
            )
            labelTv.setTextColor(textPrimary)
            checkBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(if (checked) accentPrimary else bgSurface)
                setStroke(
                    if (checked) dp(1) else (1.5f * context.resources.displayMetrics.density).toInt().coerceAtLeast(2),
                    if (checked) accentPrimary else textMuted
                )
            }
            checkIcon.visibility = if (checked) View.VISIBLE else View.GONE
        }

        val holder = ToggleRow(row, initial, ::render, onChanged)
        render(initial)
        row.setOnClickListener { holder.isChecked = !holder.isChecked }
        return holder
    }

    fun makeSectionHeader(ctx: Context, title: String): TextView = TextView(ctx).apply {
        text = title
        textSize = 12f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(textMuted)
        setPadding(0, dp(12), 0, dp(4))
    }

    fun makeStyledInput(
        ctx: Context,
        value: String,
        hintText: String,
        inputTypeFlags: Int = InputType.TYPE_CLASS_TEXT
    ): EditText = EditText(ctx).apply {
        setText(value)
        hint = hintText
        setTextColor(textPrimary)
        setHintTextColor(textMuted)
        textSize = 14f
        inputType = inputTypeFlags
        minHeight = dp(44)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = makeCardBg(bgElevated, 0, strokeSubtle, 1)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    fun makeSafeHeaderDeleteButton(
        ctx: Context,
        loc: Context,
        handler: Handler,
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
            setColorFilter(textMuted)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
        }
        val confirmTv = TextView(ctx).apply {
            text = loc.getString(R.string.widget_confirm_delete)
            setTextColor(accentDanger)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = makeCardBg(0x26D95C48.toInt(), 0, accentDanger, 1)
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
                handler.removeCallbacks(resetRunnable)
                handler.postDelayed(resetRunnable, 3000L)
            } else {
                handler.removeCallbacks(resetRunnable)
                onConfirmedDelete()
            }
        }
        return container
    }
}

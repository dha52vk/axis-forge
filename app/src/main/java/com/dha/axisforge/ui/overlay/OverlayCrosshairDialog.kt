package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.CrosshairConfig

/**
 * Extracted Hallmark Darkroom 2-tab Crosshair configuration dialog (Shape | Color & pos)
 * with pinned 1:1 true-size live preview.
 */
object OverlayCrosshairDialog {

    fun show(
        serviceContext: Context,
        dialogCtx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        targetPackage: String,
        onSaved: () -> Unit,
        showManagedDialog: (AlertDialog) -> Unit
    ) {
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val cur = AppPreferences.loadCrosshair(serviceContext, targetPackage)
        var dotOn = cur.dotEnabled
        var lineOn = cur.lineEnabled
        var outOn = cur.outlineEnabled
        var chosenColor = cur.color
        var thickVal = cur.thickness.coerceIn(1, 30)
        var sizeVal = cur.lineSize.coerceIn(1, 100)
        var offVal = cur.lineOffset.coerceIn(0, 100)
        var outerVal = cur.outerSize.coerceIn(1, 200)

        fun dp(v: Int) = palette.dp(v)

        val root = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(dialogCtx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tabShape = LinearLayout(dialogCtx).apply { orientation = LinearLayout.VERTICAL }
        val tabColorPos = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        var activeTab = 0
        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabs() {
            tabBtns.forEachIndexed { i, tv ->
                val sel = i == activeTab
                tv.setTextColor(if (sel) palette.accentPrimary else palette.textMuted)
                tv.background = if (sel) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
            tabShape.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
            tabColorPos.visibility = if (activeTab == 1) View.VISIBLE else View.GONE
        }
        listOf(
            loc.getString(R.string.crosshair_tab_shape),
            loc.getString(R.string.crosshair_tab_color_pos)
        ).forEachIndexed { i, label ->
            if (i > 0) {
                tabBar.addView(View(dialogCtx).apply {
                    setBackgroundColor(palette.strokeSubtle)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(dialogCtx).apply {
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

        val header = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(dialogCtx).apply {
            text = loc.getString(R.string.btn_crosshair)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(ImageView(dialogCtx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(dialogCtx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val previewDensity = serviceContext.resources.displayMetrics.density
        val previewBox = object : View(dialogCtx) {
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
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(96))
                .apply { bottomMargin = dp(8) }
        }
        root.addView(previewBox)

        val styleStrip = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        lateinit var btnDot: TextView
        lateinit var btnLine: TextView
        lateinit var btnOut: TextView
        fun refreshStyleButtons() {
            listOf(btnDot to dotOn, btnLine to lineOn, btnOut to outOn).forEach { (tv, active) ->
                tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
        }
        fun makeStyleToggle(labelRes: Int, onToggle: () -> Unit): TextView = TextView(dialogCtx).apply {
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
        styleStrip.addView(View(dialogCtx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        styleStrip.addView(btnLine)
        styleStrip.addView(View(dialogCtx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        styleStrip.addView(btnOut)
        tabShape.addView(styleStrip)

        fun addDimSlider(labelRes: Int, maxVal: Int, initialProgress: Int, format: (Int) -> String, onUpdate: (Int) -> Unit) {
            val row = LinearLayout(dialogCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(4) }
            }
            val valTv = TextView(dialogCtx).apply {
                text = format(initialProgress)
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
            }
            row.addView(TextView(dialogCtx).apply {
                text = loc.getString(labelRes)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(valTv)
            tabShape.addView(row)
            tabShape.addView(SeekBar(dialogCtx).apply {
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

        tabColorPos.addView(TextView(dialogCtx).apply {
            text = loc.getString(R.string.crosshair_color_label)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(6) }
        })
        val colorPalette = intArrayOf(Color.WHITE, Color.GREEN, Color.RED, Color.CYAN, Color.YELLOW, Color.MAGENTA)
        val swatchViews = mutableListOf<Pair<Int, View>>()
        val colorRow = LinearLayout(dialogCtx).apply {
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
                    setStroke(dp(if (c == chosenColor) 2 else 1), if (c == chosenColor) palette.accentPrimary else palette.strokeSubtle)
                }
            }
        }
        colorPalette.forEachIndexed { idx, c ->
            val v = View(dialogCtx).apply {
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

        val posInputsRow = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (cur.customPosition) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) }
        }
        val etPosX = palette.makeStyledInput(
            dialogCtx,
            cur.posX.toString(),
            "X (0.0 – 1.0)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) }
        }
        val etPosY = palette.makeStyledInput(
            dialogCtx,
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

        val swCustom = palette.makeToggleRow(dialogCtx, loc.getString(R.string.crosshair_custom_position), cur.customPosition) { checked ->
            posInputsRow.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabColorPos.addView(swCustom.view)
        tabColorPos.addView(posInputsRow)

        val body = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabShape)
            addView(tabColorPos)
        }
        val scroll = ScrollView(dialogCtx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(dialogCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(palette.makePillButton(dialogCtx, loc.getString(R.string.cancel), palette.bgSecondary, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(palette.makePillButton(dialogCtx, loc.getString(R.string.save), palette.accentPrimary, heightDp = 40, radiusDp = 0) {
            AppPreferences.saveCrosshair(
                serviceContext, targetPackage,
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
            onSaved()
            dlg.dismiss()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        showManagedDialog(dlg)
    }
}

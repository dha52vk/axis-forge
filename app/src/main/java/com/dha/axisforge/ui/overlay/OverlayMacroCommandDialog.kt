package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.MacroBlock

internal object OverlayMacroCommandDialog {

    fun show(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        mediumType: Typeface,
        screenWidth: Int,
        screenHeight: Int,
        blocks: MutableList<MacroBlock>,
        onAdded: () -> Unit
    ) {
        val dp = palette::dp
        val addRoot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val addDlg = AlertDialog.Builder(ctx).setView(addRoot).create()
        addDlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val addHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
        }
        addHeader.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_add_title)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        addHeader.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { addDlg.dismiss() }
        })
        addRoot.addView(addHeader)
        addRoot.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val cx = (screenWidth / 2).coerceAtLeast(100)
        val cy = (screenHeight / 2).coerceAtLeast(100)
        val options: List<Pair<String, () -> Unit>> = listOf(
            loc.getString(R.string.macro_cmd_tap) to { blocks.add(MacroBlock.Tap(cx, cy, 50)) },
            loc.getString(R.string.macro_cmd_swipe) to { blocks.add(MacroBlock.Swipe(cx, cy + 80, cx, (cy - 120).coerceAtLeast(0), 80)) },
            loc.getString(R.string.macro_cmd_sleep) to { blocks.add(MacroBlock.Sleep(50)) },
            loc.getString(R.string.macro_cmd_mouse) to { blocks.add(MacroBlock.Mouse("off", 0)) },
            loc.getString(R.string.macro_cmd_keydown) to { blocks.add(MacroBlock.KeyDown("KEY_SPACE")) },
            loc.getString(R.string.macro_cmd_keyup) to { blocks.add(MacroBlock.KeyUp("KEY_SPACE")) },
            loc.getString(R.string.macro_cmd_loop) to {
                blocks.add(MacroBlock.Loop(0))
                blocks.add(MacroBlock.EndLoop)
            },
            loc.getString(R.string.macro_cmd_swmap) to { blocks.add(MacroBlock.SwitchMap(1)) },
            loc.getString(R.string.macro_cmd_onrelease) to { blocks.add(MacroBlock.OnRelease) }
        )

        var r = 0
        while (r < options.size) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
            }
            for (c in 0..1) {
                val item = options.getOrNull(r + c)
                if (item != null) {
                    val (title, action) = item
                    row.addView(TextView(ctx).apply {
                        text = title
                        setTextColor(palette.textPrimary)
                        textSize = 13f
                        typeface = mediumType
                        gravity = Gravity.CENTER
                        background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                        isClickable = true
                        isFocusable = true
                        layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                            if (c == 0) marginEnd = dp(4) else marginStart = dp(4)
                        }
                        setOnClickListener {
                            action()
                            addDlg.dismiss()
                            onAdded()
                        }
                    })
                } else {
                    row.addView(View(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
                    })
                }
            }
            addRoot.addView(row)
            r += 2
        }

        addDlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        addDlg.show()
    }
}

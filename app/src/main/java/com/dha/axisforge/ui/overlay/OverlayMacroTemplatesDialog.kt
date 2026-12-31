package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dha.axisforge.R

internal object OverlayMacroTemplatesDialog {

    fun show(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        mediumType: Typeface,
        onTemplateSelected: (String) -> Unit
    ) {
        val phFire = loc.getString(R.string.macro_ph_fire)
        val phFireLeft = loc.getString(R.string.macro_ph_fire_left)
        val phSwitch = loc.getString(R.string.macro_ph_switch_gun)
        val phScope = loc.getString(R.string.macro_ph_scope)
        val phGloo = loc.getString(R.string.macro_ph_gloo)
        val phReload = loc.getString(R.string.macro_ph_reload)

        val templates = listOf(
            Triple(
                "0. ${loc.getString(R.string.macro_tpl_reset_mouse)}",
                "mouse off → onrelease → mouse on",
                "mouse off\nonrelease\nmouse on"
            ),
            Triple(
                "1. ${loc.getString(R.string.macro_tpl_sniper_far)}",
                "loop 0 · [$phFire] · 20ms · [$phSwitch] · [$phScope] · 770ms",
                "loop 0\ntap [$phFire]\nsleep 20\ntap [$phSwitch]\ntap [$phScope]\nsleep 770\nendloop"
            ),
            Triple(
                "2. ${loc.getString(R.string.macro_tpl_sniper_close)}",
                "loop 0 · [$phFireLeft] · 200ms · [$phSwitch] · 770ms",
                "loop 0\ntap [$phFireLeft]\nsleep 200\ntap [$phSwitch]\nsleep 770\nendloop"
            ),
            Triple(
                "3. ${loc.getString(R.string.macro_tpl_spam_gloo)}",
                "loop 0 · [$phGloo] · 50ms",
                "loop 0\ntap [$phGloo]\nsleep 50\nendloop"
            ),
            Triple(
                "4. ${loc.getString(R.string.macro_tpl_m590)}",
                "loop 0 · [$phFire] · [$phReload]",
                "loop 0\ntap [$phFire]\ntap [$phReload]\nendloop"
            ),
            Triple(
                "5. ${loc.getString(R.string.macro_tpl_hawk)}",
                "loop 0 · [$phFire] · 250ms · [$phFire] · 50ms · [$phReload] · 20ms · [$phScope] · 1000ms",
                "loop 0\ntap [$phFire]\nsleep 250\ntap [$phFire]\nsleep 50\ntap [$phReload]\nsleep 20\ntap [$phScope]\nsleep 1000\nendloop"
            )
        )

        val dp = palette::dp
        val tplRoot = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val tplDlg = AlertDialog.Builder(ctx).setView(tplRoot).create()
        tplDlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tplHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
        }
        tplHeader.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_templates_title)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tplHeader.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { tplDlg.dismiss() }
        })
        tplRoot.addView(tplHeader)
        tplRoot.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })
        tplRoot.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_templates_hint)
            setTextColor(palette.textMuted)
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        })

        val tplScroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val tplList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        templates.forEach { (title, summary, scriptText) ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
                addView(TextView(ctx).apply {
                    text = title
                    setTextColor(palette.textPrimary)
                    textSize = 13f
                    typeface = mediumType
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    text = summary
                    setTextColor(palette.textMuted)
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    fontFeatureSettings = "tnum"
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
                setOnClickListener {
                    onTemplateSelected(scriptText)
                    tplDlg.dismiss()
                }
            }
            tplList.addView(row)
        }
        tplScroll.addView(tplList)
        tplRoot.addView(tplScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        tplDlg.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        tplDlg.show()
    }
}

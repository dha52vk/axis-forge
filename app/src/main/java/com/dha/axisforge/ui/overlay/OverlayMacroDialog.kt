package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dha.axisforge.model.KeyPositionManager
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.engine.MacroBlock
import com.dha.axisforge.engine.MacroEngine
import com.dha.axisforge.engine.MacroScriptCodec
import com.dha.axisforge.model.AppPreferences

/**
 * Extracted Hallmark Darkroom 2-tab Macro Editor (Visual | Code), Macro Templates dialog,
 * and Add Command dialog.
 */
object OverlayMacroDialog {

    interface Host {
        val screenWidth: Int
        val screenHeight: Int
        val mainHandler: Handler
        fun showManagedDialog(dlg: AlertDialog)
        fun dismissActiveDialog()
        fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit)
        fun startMacroPositionPicker(onPicked: (Int, Int) -> Unit, onCancelled: () -> Unit)
        fun onDeleteMacro(idx: Int)
        fun onMacroSaved()
    }

    fun show(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        entry: KeyPositionManager.MacroEntry,
        idx: Int,
        draftScript: String? = null,
        draftCursorPos: Int? = null,
        draftKey: String? = null,
        draftTab: Int = 0
    ) {
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = draftKey ?: entry.key
        var activeTab = draftTab.coerceIn(0, 1) // 0=Visual, 1=Code
        val initialScript = draftScript ?: entry.text
        val blocks = MacroScriptCodec.parse(initialScript)

        fun dp(v: Int) = palette.dp(v)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val dlg = AlertDialog.Builder(ctx)
            .setView(root)
            .create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val visualPane = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (activeTab == 0) View.VISIBLE else View.GONE
        }
        val codePane = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (activeTab == 1) View.VISIBLE else View.GONE
        }

        val etScript = palette.makeStyledInput(
            ctx,
            initialScript,
            "${loc.getString(R.string.macro_script_label)}…",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            textSize = 12f
            minLines = 6
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
        }
        val initialCursor = (draftCursorPos ?: etScript.text.length).coerceIn(0, etScript.text.length)
        etScript.setSelection(initialCursor)

        lateinit var rebuildVisualBlocks: () -> Unit

        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabStyles() {
            tabBtns.forEachIndexed { i, tv ->
                val selected = i == activeTab
                tv.setTextColor(if (selected) palette.accentPrimary else palette.textMuted)
                tv.background = if (selected) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
        }
        fun switchToTab(targetTab: Int) {
            if (targetTab == activeTab) return
            if (targetTab == 1) {
                val serialized = MacroScriptCodec.serialize(blocks)
                etScript.setText(serialized)
                etScript.setSelection(serialized.length)
            } else {
                blocks.clear()
                blocks.addAll(MacroScriptCodec.parse(etScript.text.toString()))
                rebuildVisualBlocks()
            }
            activeTab = targetTab
            visualPane.visibility = if (activeTab == 0) View.VISIBLE else View.GONE
            codePane.visibility = if (activeTab == 1) View.VISIBLE else View.GONE
            refreshTabStyles()
        }
        listOf(loc.getString(R.string.macro_tab_visual), loc.getString(R.string.macro_tab_code)).forEachIndexed { i, label ->
            if (i > 0) {
                tabBar.addView(View(ctx).apply {
                    setBackgroundColor(palette.strokeSubtle)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, dp(8), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener { switchToTab(i) }
            }
            tabBtns.add(tv)
            tabBar.addView(tv)
        }
        refreshTabStyles()

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_editor)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(palette.makeSafeHeaderDeleteButton(ctx, loc, host.mainHandler) {
            dlg.dismiss()
            host.onDeleteMacro(idx)
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        val keyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        val btnKey = TextView(ctx).apply {
            text = loc.getString(R.string.macro_key_label, EvdevKeyMapper.toShortLabel(chosenKey))
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(R.string.macro_key_capture_title)) { k ->
                    chosenKey = k
                    text = loc.getString(R.string.macro_key_label, EvdevKeyMapper.toShortLabel(k))
                }
            }
        }
        val btnTemplates = TextView(ctx).apply {
            text = loc.getString(R.string.macro_templates)
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                .apply { marginStart = dp(8) }
        }
        keyRow.addView(btnKey)
        keyRow.addView(btnTemplates)
        root.addView(keyRow)

        val visualList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun makeCompactNumberInput(initialVal: Int, widthDp: Int, onChange: (Int) -> Unit): EditText =
            EditText(ctx).apply {
                setText(initialVal.toString())
                setTextColor(palette.textPrimary)
                setHintTextColor(palette.textMuted)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                inputType = InputType.TYPE_CLASS_NUMBER
                gravity = Gravity.CENTER
                isSingleLine = true
                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                setPadding(dp(4), 0, dp(4), 0)
                layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(32))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        s?.toString()?.toIntOrNull()?.let(onChange)
                    }
                })
            }

        fun makeMiniLabel(textStr: String): TextView = TextView(ctx).apply {
            text = textStr
            setTextColor(palette.textMuted)
            textSize = 12f
            setPadding(dp(4), 0, dp(4), 0)
        }

        fun makeInlinePickBtn(onPick: () -> Unit): TextView = TextView(ctx).apply {
            text = loc.getString(R.string.macro_pick_short)
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1)
            setPadding(dp(8), 0, dp(8), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                .apply { marginStart = dp(6) }
            setOnClickListener { onPick() }
        }

        fun launchVisualPicker(onPickedCoords: (Int, Int) -> Unit) {
            host.dismissActiveDialog()
            host.startMacroPositionPicker(
                onPicked = { px, py ->
                    onPickedCoords(px, py)
                    val updated = MacroScriptCodec.serialize(blocks)
                    show(ctx, loc, palette, host, entry, idx, updated, updated.length, chosenKey, draftTab = 0)
                },
                onCancelled = {
                    val cur = MacroScriptCodec.serialize(blocks)
                    show(ctx, loc, palette, host, entry, idx, cur, cur.length, chosenKey, draftTab = 0)
                }
            )
        }

        fun showMacroTemplatesDialog() {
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
                        blocks.clear()
                        blocks.addAll(MacroScriptCodec.parse(scriptText))
                        etScript.setText(scriptText)
                        etScript.setSelection(scriptText.length)
                        rebuildVisualBlocks()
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
        btnTemplates.setOnClickListener { showMacroTemplatesDialog() }

        fun showAddCommandDialog() {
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

            val cx = (host.screenWidth / 2).coerceAtLeast(100)
            val cy = (host.screenHeight / 2).coerceAtLeast(100)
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
                                rebuildVisualBlocks()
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

        rebuildVisualBlocks = {
            visualList.removeAllViews()
            if (blocks.isEmpty()) {
                visualList.addView(TextView(ctx).apply {
                    text = loc.getString(R.string.macro_empty_visual)
                    setTextColor(palette.textMuted)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                    setPadding(dp(16), dp(24), dp(16), dp(24))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(8) }
                })
            } else {
                var depth = 0
                blocks.forEachIndexed { bIdx, block ->
                    if (block is MacroBlock.EndLoop && depth > 0) depth--
                    if (block is MacroBlock.OnRelease) depth = 0
                    val indentPx = (depth.coerceAtMost(3)) * dp(12)

                    val isStructural = block is MacroBlock.Loop || block is MacroBlock.EndLoop || block is MacroBlock.OnRelease
                    val card = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        background = palette.makeCardBg(
                            if (block is MacroBlock.OnRelease) 0x1FD9923B.toInt() else palette.bgElevated,
                            0,
                            if (isStructural) palette.accentForge else palette.strokeSubtle,
                            1
                        )
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply {
                                marginStart = indentPx
                                bottomMargin = dp(6)
                            }
                    }

                    val titleStr = when (block) {
                        is MacroBlock.Tap -> {
                            val h = block.hint?.trim()
                            if (!h.isNullOrEmpty()) "${loc.getString(R.string.macro_cmd_tap)} · [$h]"
                            else loc.getString(R.string.macro_cmd_tap)
                        }
                        is MacroBlock.Swipe -> loc.getString(R.string.macro_cmd_swipe)
                        is MacroBlock.Sleep -> loc.getString(R.string.macro_cmd_sleep)
                        is MacroBlock.Mouse -> loc.getString(R.string.macro_cmd_mouse)
                        is MacroBlock.SwitchMap -> loc.getString(R.string.macro_cmd_swmap)
                        is MacroBlock.KeyDown -> loc.getString(R.string.macro_cmd_keydown)
                        is MacroBlock.KeyUp -> loc.getString(R.string.macro_cmd_keyup)
                        is MacroBlock.Loop -> loc.getString(R.string.macro_cmd_loop)
                        is MacroBlock.EndLoop -> loc.getString(R.string.macro_cmd_endloop)
                        is MacroBlock.OnRelease -> loc.getString(R.string.macro_cmd_onrelease)
                        is MacroBlock.Raw -> loc.getString(R.string.macro_cmd_raw)
                    }

                    val topRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(28))
                    }
                    topRow.addView(TextView(ctx).apply {
                        text = "#${bIdx + 1}"
                        setTextColor(palette.textMuted)
                        textSize = 11f
                        typeface = Typeface.MONOSPACE
                        fontFeatureSettings = "tnum"
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply { marginEnd = dp(6) }
                    })
                    topRow.addView(TextView(ctx).apply {
                        text = titleStr
                        setTextColor(if (isStructural) palette.accentPrimary else palette.textPrimary)
                        textSize = 12f
                        typeface = mediumType
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })

                    topRow.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_chevron_right)
                        rotation = -90f
                        setColorFilter(if (bIdx > 0) palette.textPrimary else palette.textMuted)
                        alpha = if (bIdx > 0) 1f else 0.35f
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_move_up)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                        isEnabled = bIdx > 0
                        setOnClickListener {
                            if (bIdx > 0) {
                                val item = blocks.removeAt(bIdx)
                                blocks.add(bIdx - 1, item)
                                rebuildVisualBlocks()
                            }
                        }
                    })
                    topRow.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_chevron_right)
                        rotation = 90f
                        setColorFilter(if (bIdx < blocks.lastIndex) palette.textPrimary else palette.textMuted)
                        alpha = if (bIdx < blocks.lastIndex) 1f else 0.35f
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_move_down)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                        isEnabled = bIdx < blocks.lastIndex
                        setOnClickListener {
                            if (bIdx < blocks.lastIndex) {
                                val item = blocks.removeAt(bIdx)
                                blocks.add(bIdx + 1, item)
                                rebuildVisualBlocks()
                            }
                        }
                    })
                    topRow.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_af_trash)
                        setColorFilter(palette.accentDanger)
                        setPadding(dp(4), dp(4), dp(4), dp(4))
                        contentDescription = loc.getString(R.string.macro_delete_step)
                        layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(2) }
                        setOnClickListener {
                            blocks.removeAt(bIdx)
                            rebuildVisualBlocks()
                        }
                    })
                    card.addView(topRow)

                    when (block) {
                        is MacroBlock.Tap -> {
                            val isUnfilledHint = !block.hint.isNullOrBlank() && block.x == 0 && block.y == 0
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel("X"))
                            row.addView(makeCompactNumberInput(block.x, 56) {
                                block.x = it
                                if (it > 0) block.hint = null
                            }.apply {
                                if (isUnfilledHint) {
                                    setText("")
                                    hint = "X"
                                }
                            })
                            row.addView(makeMiniLabel("Y"))
                            row.addView(makeCompactNumberInput(block.y, 56) {
                                block.y = it
                                if (it > 0) block.hint = null
                            }.apply {
                                if (isUnfilledHint) {
                                    setText("")
                                    hint = "Y"
                                }
                            })
                            row.addView(makeMiniLabel("ms"))
                            row.addView(makeCompactNumberInput(block.durationMs, 48) { block.durationMs = it.coerceAtLeast(1) })
                            row.addView(makeInlinePickBtn {
                                val targetHint = block.hint?.trim()
                                launchVisualPicker { px, py ->
                                    block.x = px
                                    block.y = py
                                    block.hint = null
                                    if (!targetHint.isNullOrEmpty()) {
                                        blocks.forEach { other ->
                                            if (other is MacroBlock.Tap &&
                                                other.hint?.trim().equals(targetHint, ignoreCase = true) &&
                                                other.x == 0 && other.y == 0
                                            ) {
                                                other.x = px
                                                other.y = py
                                                other.hint = null
                                            }
                                        }
                                    }
                                }
                            })
                            card.addView(row)
                        }
                        is MacroBlock.Swipe -> {
                            val fromRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            fromRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_from)))
                            fromRow.addView(makeCompactNumberInput(block.x1, 56) { block.x1 = it })
                            fromRow.addView(makeMiniLabel(","))
                            fromRow.addView(makeCompactNumberInput(block.y1, 56) { block.y1 = it })
                            fromRow.addView(makeInlinePickBtn {
                                launchVisualPicker { px, py ->
                                    block.x1 = px
                                    block.y1 = py
                                }
                            })
                            card.addView(fromRow)

                            val toRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(4) }
                            }
                            toRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_to)))
                            toRow.addView(makeCompactNumberInput(block.x2, 56) { block.x2 = it })
                            toRow.addView(makeMiniLabel(","))
                            toRow.addView(makeCompactNumberInput(block.y2, 56) { block.y2 = it })
                            toRow.addView(makeMiniLabel("ms"))
                            toRow.addView(makeCompactNumberInput(block.durationMs, 48) { block.durationMs = it.coerceAtLeast(1) })
                            toRow.addView(makeInlinePickBtn {
                                launchVisualPicker { px, py ->
                                    block.x2 = px
                                    block.y2 = py
                                }
                            })
                            card.addView(toRow)
                        }
                        is MacroBlock.Sleep -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeCompactNumberInput(block.ms, 80) { block.ms = it.coerceAtLeast(0) })
                            row.addView(makeMiniLabel("ms"))
                            card.addView(row)
                        }
                        is MacroBlock.Mouse -> {
                            val actions = listOf("on", "off", "switch", "reset")
                            val seg = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
                                    .apply { topMargin = dp(6) }
                            }
                            val segBtns = mutableListOf<TextView>()
                            fun refreshSeg() {
                                segBtns.forEachIndexed { i, tv ->
                                    val sel = actions[i] == block.action
                                    tv.setTextColor(if (sel) palette.accentPrimary else palette.textMuted)
                                    tv.background = if (sel) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
                                }
                            }
                            actions.forEachIndexed { i, act ->
                                if (i > 0) {
                                    seg.addView(View(ctx).apply {
                                        setBackgroundColor(palette.strokeSubtle)
                                        layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                                    })
                                }
                                val tv = TextView(ctx).apply {
                                    text = act
                                    textSize = 12f
                                    typeface = Typeface.MONOSPACE
                                    gravity = Gravity.CENTER
                                    isClickable = true
                                    isFocusable = true
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                                    setOnClickListener {
                                        block.action = act
                                        refreshSeg()
                                    }
                                }
                                segBtns.add(tv)
                                seg.addView(tv)
                            }
                            refreshSeg()
                            card.addView(seg)

                            val delayRow = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(4) }
                            }
                            delayRow.addView(makeMiniLabel(loc.getString(R.string.macro_field_delay)))
                            delayRow.addView(makeCompactNumberInput(block.delayMs, 64) { block.delayMs = it.coerceAtLeast(0) })
                            delayRow.addView(makeMiniLabel("ms"))
                            card.addView(delayRow)
                        }
                        is MacroBlock.SwitchMap -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel(loc.getString(R.string.macro_field_slot)))
                            row.addView(makeCompactNumberInput(block.slot, 64) { block.slot = it.coerceIn(1, AppPreferences.MAX_MAPPING_SLOTS) })
                            card.addView(row)
                        }
                        is MacroBlock.KeyDown -> {
                            card.addView(TextView(ctx).apply {
                                text = EvdevKeyMapper.toShortLabel(block.key)
                                setTextColor(palette.accentPrimary)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                fontFeatureSettings = "tnum"
                                gravity = Gravity.CENTER
                                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                                setPadding(dp(12), 0, dp(12), 0)
                                isClickable = true
                                isFocusable = true
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                setOnClickListener {
                                    host.showKeyCaptureDialog(loc.getString(R.string.macro_cmd_keydown)) { k ->
                                        block.key = k
                                        text = EvdevKeyMapper.toShortLabel(k)
                                    }
                                }
                            })
                        }
                        is MacroBlock.KeyUp -> {
                            card.addView(TextView(ctx).apply {
                                text = EvdevKeyMapper.toShortLabel(block.key)
                                setTextColor(palette.accentPrimary)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                fontFeatureSettings = "tnum"
                                gravity = Gravity.CENTER
                                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                                setPadding(dp(12), 0, dp(12), 0)
                                isClickable = true
                                isFocusable = true
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                setOnClickListener {
                                    host.showKeyCaptureDialog(loc.getString(R.string.macro_cmd_keyup)) { k ->
                                        block.key = k
                                        text = EvdevKeyMapper.toShortLabel(k)
                                    }
                                }
                            })
                        }
                        is MacroBlock.Loop -> {
                            val row = LinearLayout(ctx).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                                    .apply { topMargin = dp(6) }
                            }
                            row.addView(makeMiniLabel(loc.getString(R.string.macro_field_count)))
                            row.addView(makeCompactNumberInput(block.count, 64) { block.count = it.coerceAtLeast(0) })
                            card.addView(row)
                        }
                        is MacroBlock.Raw -> {
                            card.addView(EditText(ctx).apply {
                                setText(block.line)
                                setTextColor(palette.textPrimary)
                                textSize = 12f
                                typeface = Typeface.MONOSPACE
                                isSingleLine = true
                                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                                setPadding(dp(8), 0, dp(8), 0)
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
                                    .apply { topMargin = dp(6) }
                                addTextChangedListener(object : TextWatcher {
                                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                                    override fun afterTextChanged(s: Editable?) {
                                        block.line = s?.toString().orEmpty()
                                    }
                                })
                            })
                        }
                        is MacroBlock.EndLoop, is MacroBlock.OnRelease -> Unit
                    }

                    visualList.addView(card)
                    if (block is MacroBlock.Loop) depth++
                }
            }
        }
        rebuildVisualBlocks()

        val btnAddCmd = TextView(ctx).apply {
            text = loc.getString(R.string.macro_add_command)
            setTextColor(palette.accentPrimary)
            textSize = 13f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { topMargin = dp(4) }
            setOnClickListener { showAddCommandDialog() }
        }
        visualPane.addView(visualList)
        visualPane.addView(btnAddCmd)

        val codeToolsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(8) }
        }
        val syntaxHelpView = TextView(ctx).apply {
            text = loc.getString(R.string.macro_hint)
            setTextColor(palette.textMuted)
            typeface = Typeface.MONOSPACE
            textSize = 11f
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
        }
        codeToolsRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_pick_position)
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                val curText = etScript.text.toString()
                val selStart = etScript.selectionStart.coerceIn(0, curText.length)
                val selEnd = etScript.selectionEnd.coerceIn(selStart, curText.length)
                host.dismissActiveDialog()
                host.startMacroPositionPicker(
                    onPicked = { px, py ->
                        val prefix = if (selStart > 0 && !curText[selStart - 1].isWhitespace()) " " else ""
                        val suffix = if (selEnd < curText.length && !curText[selEnd].isWhitespace()) " " else ""
                        val insert = "$prefix$px $py$suffix"
                        val updated = curText.substring(0, selStart) + insert + curText.substring(selEnd)
                        val newCursor = (selStart + insert.length).coerceIn(0, updated.length)
                        show(ctx, loc, palette, host, entry, idx, updated, newCursor, chosenKey, draftTab = 1)
                    },
                    onCancelled = {
                        show(ctx, loc, palette, host, entry, idx, curText, selStart, chosenKey, draftTab = 1)
                    }
                )
            }
        })
        codeToolsRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.macro_syntax_help)
            setTextColor(palette.textPrimary)
            textSize = 12f
            typeface = mediumType
            gravity = Gravity.CENTER
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(4) }
            setOnClickListener {
                syntaxHelpView.visibility = if (syntaxHelpView.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        })
        codePane.addView(codeToolsRow)

        val sugScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
        }
        val sugRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        MacroEngine.SUGGESTION_COMMANDS.forEach { cmd ->
            sugRow.addView(
                palette.makePillButton(ctx, cmd, palette.bgElevated, heightDp = 32, radiusDp = 0) {
                    val cur = etScript.text.toString()
                    val selStart = etScript.selectionStart.coerceIn(0, cur.length)
                    val selEnd = etScript.selectionEnd.coerceIn(selStart, cur.length)
                    val needsNewline = selStart > 0 && cur[selStart - 1] != '\n'
                    val insert = if (needsNewline) "\n$cmd " else "$cmd "
                    etScript.text.replace(selStart, selEnd, insert)
                    etScript.setSelection((selStart + insert.length).coerceIn(0, etScript.text.length))
                    etScript.requestFocus()
                }.apply {
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32))
                        .apply { marginEnd = dp(4) }
                }
            )
        }
        sugScroll.addView(sugRow)
        codePane.addView(sugScroll)
        codePane.addView(syntaxHelpView)
        codePane.addView(etScript)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(visualPane)
            addView(codePane)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        footer.addView(palette.makePillButton(ctx, loc.getString(R.string.cancel), palette.bgSecondary, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(palette.makePillButton(ctx, loc.getString(R.string.save), palette.accentPrimary, heightDp = 40, radiusDp = 0) {
            entry.key = chosenKey
            entry.text = if (activeTab == 0) MacroScriptCodec.serialize(blocks) else etScript.text.toString()
            dlg.dismiss()
            host.onMacroSaved()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        host.showManagedDialog(dlg)
    }
}

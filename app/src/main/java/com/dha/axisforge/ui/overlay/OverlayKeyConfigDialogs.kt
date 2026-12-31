package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.KeyPositionManager

object OverlayKeyConfigDialogs {

    interface Host {
        val targetPackage: String
        val activeSlot: Int
        val screenWidth: Int
        fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int
        fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onDelete: () -> Unit): View
        fun showManagedDialog(dlg: AlertDialog)
        fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit)
        fun pushProfileToEngine()
        fun onWidgetChanged()
        fun onDeletePositionAt(idx: Int)
        fun onDeletePosition(pos: KeyPositionManager.KeyPosition)
        fun onDeleteAutoTapAt(idx: Int)
    }

    fun showMappedKeyDialog(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        pos: KeyPositionManager.KeyPosition,
        idx: Int
    ) {
        val dp = palette::dp
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = pos.key
        var chosenSize = host.resolveWidgetSizePx(pos, dp(52)).coerceIn(dp(28), 300)
        var selectedActionType = pos.actionType.coerceIn(0, 3)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_tap)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(host.makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            host.onDeletePositionAt(idx)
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
                .apply { bottomMargin = dp(12) }
        })

        val keyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(10) }
        }
        keyRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_key_binding)
            setTextColor(palette.textPrimary)
            textSize = 13f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val keyCap = TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(chosenKey)
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(84)
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(R.string.widget_key_binding)) { k ->
                    chosenKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        }
        keyRow.addView(keyCap)
        root.addView(keyRow)

        root.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_action_mode)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(4) }
        })
        val modeStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(12) }
        }
        val modeLabels = listOf("Tap", "Hold", "Swipe", "Toggle")
        val modeBtns = mutableListOf<TextView>()
        fun refreshModes() {
            modeBtns.forEachIndexed { i, tv ->
                val active = i == selectedActionType
                tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
        }
        modeLabels.forEachIndexed { mIdx, label ->
            if (mIdx > 0) {
                modeStrip.addView(View(ctx).apply {
                    setBackgroundColor(palette.strokeSubtle)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    selectedActionType = mIdx
                    refreshModes()
                }
            }
            modeBtns.add(tv)
            modeStrip.addView(tv)
        }
        refreshModes()
        root.addView(modeStrip)

        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_size_label)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(sizeValTv)
        })
        root.addView(SeekBar(ctx).apply {
            max = (300 - dp(28)).coerceAtLeast(1)
            progress = (chosenSize - dp(28)).coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(28) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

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
            pos.key = chosenKey
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / host.screenWidth.coerceAtLeast(1)
            pos.actionType = selectedActionType
            if (pos.actionType == 2 && (pos.swipeEndX < 0f || pos.swipeEndY < 0f)) {
                val rx = AppPreferences.coordToRatioX(pos.x)
                val ry = AppPreferences.coordToRatioY(pos.y)
                pos.swipeEndX = AppPreferences.ratioToPercent((rx + 0.14f).coerceAtMost(0.95f))
                pos.swipeEndY = AppPreferences.ratioToPercent(ry)
            }
            dlg.dismiss()
            host.onWidgetChanged()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        host.showManagedDialog(dlg)
    }

    fun showJoystickConfigDialog(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        pos: KeyPositionManager.KeyPosition
    ) {
        val appCtx = ctx.applicationContext
        val dp = palette::dp
        val kp = AppPreferences.keyPositionsPrefs(appCtx)
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val pkg = host.targetPackage
        val activeSlot = host.activeSlot

        var kUp = kp.getString(KeyPositionManager.joyKeyUp(pkg, activeSlot), "KEY_W") ?: "KEY_W"
        var kDown = kp.getString(KeyPositionManager.joyKeyDown(pkg, activeSlot), "KEY_S") ?: "KEY_S"
        var kLeft = kp.getString(KeyPositionManager.joyKeyLeft(pkg, activeSlot), "KEY_A") ?: "KEY_A"
        var kRight = kp.getString(KeyPositionManager.joyKeyRight(pkg, activeSlot), "KEY_D") ?: "KEY_D"
        var chosenSize = host.resolveWidgetSizePx(pos, dp(130)).coerceIn(dp(60), 500)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_wasd)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(host.makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            host.onDeletePosition(pos)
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

        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(ctx).apply {
            text = loc.getString(R.string.widget_direction_keys)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(6) }
        })
        val dirGrid = GridLayout(ctx).apply {
            columnCount = 2
            useDefaultMargins = false
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
        val gap = dp(8)
        fun addKeyBtn(dirRes: Int, initial: String, row: Int, col: Int, onSet: (String) -> Unit) {
            val tv = TextView(ctx).apply {
                text = loc.getString(R.string.wasd_key_label, loc.getString(dirRes), EvdevKeyMapper.toShortLabel(initial))
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                isClickable = true
                isFocusable = true
            }
            tv.setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(dirRes)) { k ->
                    onSet(k)
                    tv.text = loc.getString(R.string.wasd_key_label, loc.getString(dirRes), EvdevKeyMapper.toShortLabel(k))
                }
            }
            tv.layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(row),
                GridLayout.spec(col, 1f)
            ).apply {
                width = 0
                height = dp(36)
                setMargins(if (col == 0) 0 else gap / 2, if (row == 0) 0 else gap, if (col == 1) 0 else gap / 2, 0)
            }
            dirGrid.addView(tv)
        }
        addKeyBtn(R.string.wasd_dir_up, kUp, 0, 0) { kUp = it }
        addKeyBtn(R.string.wasd_dir_down, kDown, 0, 1) { kDown = it }
        addKeyBtn(R.string.wasd_dir_left, kLeft, 1, 0) { kLeft = it }
        addKeyBtn(R.string.wasd_dir_right, kRight, 1, 1) { kRight = it }
        body.addView(dirGrid)

        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        }
        body.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_size_label)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(sizeValTv)
        })
        body.addView(SeekBar(ctx).apply {
            max = (500 - dp(60)).coerceAtLeast(1)
            progress = (chosenSize - dp(60)).coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(60) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })

        val etDelay = palette.makeStyledInput(
            ctx,
            kp.getInt(KeyPositionManager.joyDelayKey(pkg, activeSlot), 10).toString(),
            "10",
            InputType.TYPE_CLASS_NUMBER
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        body.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                .apply { topMargin = dp(4) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.joystick_smoothness)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etDelay)
        })
        val cbOpp = palette.makeToggleRow(
            ctx,
            loc.getString(R.string.joystick_opposite_cancel),
            kp.getBoolean(KeyPositionManager.joyOppositeCancellationKey(pkg, activeSlot), false)
        )
        body.addView(cbOpp.view)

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
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / host.screenWidth.coerceAtLeast(1)
            kp.edit()
                .putString(KeyPositionManager.joyKeyUp(pkg, activeSlot), kUp)
                .putString(KeyPositionManager.joyKeyDown(pkg, activeSlot), kDown)
                .putString(KeyPositionManager.joyKeyLeft(pkg, activeSlot), kLeft)
                .putString(KeyPositionManager.joyKeyRight(pkg, activeSlot), kRight)
                .putInt(KeyPositionManager.joyDelayKey(pkg, activeSlot), (etDelay.text.toString().toIntOrNull() ?: 10).coerceIn(0, 100))
                .putBoolean(KeyPositionManager.joyOppositeCancellationKey(pkg, activeSlot), cbOpp.isChecked)
                .apply()
            host.pushProfileToEngine()
            dlg.dismiss()
            host.onWidgetChanged()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        host.showManagedDialog(dlg)
    }

    fun showAutoTapDialog(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        entry: KeyPositionManager.AutoTapEntry,
        idx: Int
    ) {
        val dp = palette::dp
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = entry.key

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_auto_tap)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(host.makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            host.onDeleteAutoTapAt(idx)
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
                .apply { bottomMargin = dp(12) }
        })

        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_key_binding)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = EvdevKeyMapper.toShortLabel(chosenKey)
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = dp(84)
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                setOnClickListener {
                    host.showKeyCaptureDialog(loc.getString(R.string.menu_auto_tap)) { k ->
                        chosenKey = k
                        text = EvdevKeyMapper.toShortLabel(k)
                    }
                }
            })
        })

        val etRate = palette.makeStyledInput(ctx, entry.rate.toString(), "10", InputType.TYPE_CLASS_NUMBER).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                .apply { bottomMargin = dp(4) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_rate_label)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etRate)
        })

        val cbCursor = palette.makeToggleRow(ctx, loc.getString(R.string.click_position_mode), entry.clickAtCursor)
        root.addView(cbCursor.view)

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
            entry.rate = (etRate.text.toString().toIntOrNull() ?: 10).coerceIn(1, 100)
            entry.clickAtCursor = cbCursor.isChecked
            dlg.dismiss()
            host.onWidgetChanged()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        host.showManagedDialog(dlg)
    }

    fun showDelayEntryDialog(
        ctx: Context,
        loc: Context,
        palette: OverlayThemePalette,
        host: Host,
        title: String,
        currentKey: String,
        currentMs: Int,
        onSave: (String, Int) -> Unit,
        onDelete: () -> Unit
    ) {
        val dp = palette::dp
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        var chosenKey = currentKey

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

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
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(host.makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            onDelete()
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
                .apply { bottomMargin = dp(12) }
        })

        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                .apply { bottomMargin = dp(8) }
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.widget_key_binding)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(ctx).apply {
                text = EvdevKeyMapper.toShortLabel(chosenKey)
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = dp(84)
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                setOnClickListener {
                    host.showKeyCaptureDialog(title) { k ->
                        chosenKey = k
                        text = EvdevKeyMapper.toShortLabel(k)
                    }
                }
            })
        })

        val etMs = palette.makeStyledInput(ctx, currentMs.toString(), "100", InputType.TYPE_CLASS_NUMBER).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
            addView(TextView(ctx).apply {
                text = "${loc.getString(R.string.macro_field_delay)} (ms)"
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(etMs)
        })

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
            dlg.dismiss()
            onSave(chosenKey, (etMs.text.toString().toIntOrNull() ?: currentMs).coerceIn(0, 5000))
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)
        host.showManagedDialog(dlg)
    }
}

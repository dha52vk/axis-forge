package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.KeyPositionManager

object OverlayFpsConfigDialog {

    interface Host {
        val targetPackage: String
        val activeSlot: Int
        val screenWidth: Int
        fun resolveWidgetSizePx(pos: KeyPositionManager.KeyPosition, defaultPx: Int): Int
        fun makeSafeHeaderDeleteButton(ctx: Context, loc: Context, onDelete: () -> Unit): TextView
        fun showManagedDialog(dlg: AlertDialog)
        fun showKeyCaptureDialog(title: String, onCaptured: (String) -> Unit)
        fun onDeleteFpsWidget(pos: KeyPositionManager.KeyPosition)
        fun onFpsConfigSaved()
    }

    fun show(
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
        val decimalType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val pkg = host.targetPackage
        val activeSlot = host.activeSlot

        var triggerKey = kp.getString(KeyPositionManager.fpsTriggerKey(pkg, activeSlot), "KEY_RIGHT_MOUSE") ?: "KEY_RIGHT_MOUSE"
        var chosenSize = host.resolveWidgetSizePx(pos, dp(56)).coerceIn(dp(32), 240)
        var invX = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_x", activeSlot), false)
        var invY = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_y", activeSlot), false)
        var adsEnabled = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_ads_enabled", activeSlot), false)
        var adsKey = kp.getString(KeyPositionManager.slotKey(pkg, "fps_ads_key", activeSlot), "BTN_RIGHT") ?: "BTN_RIGHT"
        var adsMode = kp.getInt(KeyPositionManager.slotKey(pkg, "fps_ads_mode", activeSlot), 0).coerceIn(0, 2)
        var resXOn = !kp.getBoolean(KeyPositionManager.fpsResistanceOffKey(pkg, activeSlot), false)
        var resYOn = !kp.getBoolean(KeyPositionManager.fpsResistanceOffYKey(pkg, activeSlot), true)
        var idleRecenter = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_idle_recenter", activeSlot), false)
        val initialIdleMs = kp.getInt(KeyPositionManager.slotKey(pkg, "fps_idle_recenter_ms", activeSlot), 120).coerceIn(50, 5000)
        var fireYEnabled = kp.getBoolean(KeyPositionManager.slotKey(pkg, "fps_fire_y_enabled", activeSlot), false)
        var fpsOnlyCrosshair = AppPreferences.getFpsOnlyCrosshair(appCtx, pkg)
        var edgeMode = kp.getInt(KeyPositionManager.fpsEdgeResetModeKey(pkg, activeSlot), 0).coerceIn(0, 2)
        var restoreMode = kp.getInt(KeyPositionManager.fpsCursorRestoreModeKey(pkg, activeSlot), 0).coerceIn(0, 1)
        var applyAllMappings = false

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun makeSegmentedBar(labels: List<String>, initialIdx: Int, heightDp: Int = 36, onSelected: (Int) -> Unit): LinearLayout {
            var selected = initialIdx.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
            val strip = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp))
                    .apply { topMargin = dp(4); bottomMargin = dp(4) }
            }
            val btns = mutableListOf<TextView>()
            fun refresh() {
                btns.forEachIndexed { i, tv ->
                    val active = i == selected
                    tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                    tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
                }
            }
            labels.forEachIndexed { idx, label ->
                if (idx > 0) {
                    strip.addView(View(ctx).apply {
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
                    setPadding(dp(4), 0, dp(4), 0)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener {
                        selected = idx
                        refresh()
                        onSelected(idx)
                    }
                }
                btns.add(tv)
                strip.addView(tv)
            }
            refresh()
            return strip
        }

        val tabAim = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabResistance = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabBehavior = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabs = listOf(tabAim, tabResistance, tabBehavior)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_fps_view)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_tab_aim),
                    loc.getString(R.string.fps_tab_resistance),
                    loc.getString(R.string.fps_tab_behavior)
                ),
                0,
                heightDp = 32
            ) { idx ->
                tabs.forEachIndexed { i, v -> v.visibility = if (i == idx) View.VISIBLE else View.GONE }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
            }
        )
        header.addView(host.makeSafeHeaderDeleteButton(ctx, loc) {
            dlg.dismiss()
            host.onDeleteFpsWidget(pos)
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

        val triggerSizeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
        }
        triggerSizeRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_trigger_label)
            setTextColor(palette.textPrimary)
            textSize = 13f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(8) }
        })
        val triggerKeyCap = TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(triggerKey)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(76)
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(palette.accentPrimary)
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
                .apply { marginEnd = dp(12) }
            setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(R.string.fps_trigger_key_title)) { k ->
                    triggerKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        }
        triggerSizeRow.addView(triggerKeyCap)
        val sizeValTv = TextView(ctx).apply {
            text = "${chosenSize}px"
            setTextColor(palette.accentPrimary)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(4) }
        }
        val seekSize = SeekBar(ctx).apply {
            max = (240 - dp(32)).coerceAtLeast(1)
            progress = (chosenSize - dp(32)).coerceIn(0, max)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    chosenSize = dp(32) + p
                    sizeValTv.text = "${chosenSize}px"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        triggerSizeRow.addView(seekSize)
        triggerSizeRow.addView(sizeValTv)
        tabAim.addView(triggerSizeRow)

        val etX = palette.makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.fpsSensXKey(pkg, activeSlot), 1.0f).toString(),
            "Sens X",
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        val etY = palette.makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.fpsSensYKey(pkg, activeSlot), 1.0f).toString(),
            "Sens Y",
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        tabAim.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                addView(TextView(ctx).apply { text = "Sens X"; textSize = 12f; setTextColor(palette.textMuted) })
                addView(etX)
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
                addView(TextView(ctx).apply { text = "Sens Y"; textSize = 12f; setTextColor(palette.textMuted) })
                addView(etY)
            })
        })

        val invertStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { topMargin = dp(8); bottomMargin = dp(4) }
        }
        fun makeInvertToggle(label: String, getVal: () -> Boolean, onToggle: () -> Unit): TextView {
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
            fun refresh() {
                val active = getVal()
                tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
            tv.setOnClickListener { onToggle(); refresh() }
            refresh()
            return tv
        }
        invertStrip.addView(makeInvertToggle(loc.getString(R.string.fps_invert_x), { invX }) { invX = !invX })
        invertStrip.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        invertStrip.addView(makeInvertToggle(loc.getString(R.string.fps_invert_y), { invY }) { invY = !invY })
        tabAim.addView(invertStrip)

        lateinit var adsPanel: LinearLayout
        val swAds = palette.makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_ads_enable), adsEnabled) { checked ->
            adsEnabled = checked
            adsPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabAim.addView(swAds.view)

        adsPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (adsEnabled) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4); bottomMargin = dp(4) }
        }
        val adsKeyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
        }
        adsKeyRow.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_ads_key)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        adsKeyRow.addView(TextView(ctx).apply {
            text = EvdevKeyMapper.toShortLabel(adsKey)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            minWidth = dp(84)
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(palette.accentPrimary)
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(R.string.fps_ads_key)) { k ->
                    adsKey = k
                    text = EvdevKeyMapper.toShortLabel(k)
                }
            }
        })
        adsPanel.addView(adsKeyRow)
        adsPanel.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_ads_mode_hold),
                    loc.getString(R.string.fps_ads_mode_toggle),
                    loc.getString(R.string.fps_ads_mode_hybrid)
                ),
                adsMode
            ) { adsMode = it }
        )
        val etAdsX = palette.makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_x", activeSlot), 0.6f).toString(),
            loc.getString(R.string.fps_ads_sens_x),
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        val etAdsY = palette.makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_y", activeSlot), 0.6f).toString(),
            loc.getString(R.string.fps_ads_sens_y),
            decimalType
        ).apply { typeface = Typeface.MONOSPACE; fontFeatureSettings = "tnum" }
        adsPanel.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                addView(TextView(ctx).apply { text = loc.getString(R.string.fps_ads_sens_x); textSize = 12f; setTextColor(palette.textMuted) })
                addView(etAdsX)
            })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) }
                addView(TextView(ctx).apply { text = loc.getString(R.string.fps_ads_sens_y); textSize = 12f; setTextColor(palette.textMuted) })
                addView(etAdsY)
            })
        })
        tabAim.addView(adsPanel)

        lateinit var fireYPanel: LinearLayout
        val swFireY = palette.makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_fire_y_enable), fireYEnabled) { checked ->
            fireYEnabled = checked
            fireYPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabAim.addView(swFireY.view)
        val etFireY = palette.makeStyledInput(
            ctx,
            kp.getFloat(KeyPositionManager.slotKey(pkg, "fps_fire_sens_y", activeSlot), 1.5f).toString(),
            loc.getString(R.string.fps_fire_sens_y),
            decimalType
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(40))
        }
        fireYPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (fireYEnabled) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = loc.getString(R.string.fps_fire_sens_y)
                    textSize = 12f
                    setTextColor(palette.textMuted)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(etFireY)
            })
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.fps_fire_y_hint)
                setTextColor(palette.textMuted)
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
        }
        tabAim.addView(fireYPanel)

        tabResistance.addView(TextView(ctx).apply {
            text = loc.getString(R.string.resistance_description)
            setTextColor(palette.textMuted)
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        })
        fun makeInlineResistanceRow(
            label: String,
            initialOn: Boolean,
            initialVal: Float,
            onToggle: (Boolean) -> Unit
        ): EditText {
            val edit = EditText(ctx).apply {
                setText(initialVal.toString())
                hint = label
                setTextColor(palette.textPrimary)
                setHintTextColor(palette.textMuted)
                textSize = 13f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                inputType = decimalType
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                isSingleLine = true
                background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
                setPadding(dp(8), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(32)).apply { marginEnd = dp(12) }
                visibility = if (initialOn) View.VISIBLE else View.GONE
            }
            val toggleRow = palette.makeDarkroomToggleRow(ctx, label, initialOn) { checked ->
                onToggle(checked)
                edit.visibility = if (checked) View.VISIBLE else View.GONE
            }
            toggleRow.view.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
            val insertIdx = (toggleRow.view.childCount - 1).coerceAtLeast(1)
            toggleRow.view.addView(edit, insertIdx)
            tabResistance.addView(toggleRow.view)
            return edit
        }
        val etResX = makeInlineResistanceRow(
            loc.getString(R.string.fix_x_sensivity),
            resXOn,
            kp.getFloat(KeyPositionManager.fpsResistanceKey(pkg, activeSlot), 0.5f)
        ) { resXOn = it }
        val etResY = makeInlineResistanceRow(
            loc.getString(R.string.fix_y_sensivity),
            resYOn,
            kp.getFloat(KeyPositionManager.fpsResistanceYKey(pkg, activeSlot), 50.0f)
        ) { resYOn = it }

        val swFpsCrosshair = palette.makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_only_crosshair), fpsOnlyCrosshair) { checked ->
            fpsOnlyCrosshair = checked
        }
        tabBehavior.addView(swFpsCrosshair.view)

        var idleDelayMs = initialIdleMs
        var syncingIdleUi = false
        val etIdleMs = palette.makeStyledInput(
            ctx,
            idleDelayMs.toString(),
            "120",
            InputType.TYPE_CLASS_NUMBER
        ).apply {
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(36))
        }
        val seekIdleMs = SeekBar(ctx).apply {
            max = 950
            progress = (idleDelayMs - 50).coerceIn(0, 950)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser || syncingIdleUi) return
                    val v = (50 + p).coerceIn(50, 1000)
                    idleDelayMs = v
                    syncingIdleUi = true
                    etIdleMs.setText(v.toString())
                    etIdleMs.setSelection(etIdleMs.text.length)
                    syncingIdleUi = false
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        etIdleMs.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (syncingIdleUi) return
                val parsed = s?.toString()?.toIntOrNull() ?: return
                idleDelayMs = parsed.coerceIn(50, 5000)
                syncingIdleUi = true
                seekIdleMs.progress = (idleDelayMs - 50).coerceIn(0, 950)
                syncingIdleUi = false
            }
        })
        val idleMsPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (idleRecenter) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(4); bottomMargin = dp(4) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = loc.getString(R.string.fps_idle_recenter_sec)
                    textSize = 12f
                    setTextColor(palette.textMuted)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(etIdleMs)
            })
            addView(seekIdleMs)
            addView(TextView(ctx).apply {
                text = loc.getString(R.string.fps_idle_recenter_hint)
                setTextColor(palette.textMuted)
                textSize = 12f
                setPadding(0, dp(4), 0, 0)
            })
        }
        val swIdleRecenter = palette.makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_idle_recenter), idleRecenter) { checked ->
            idleRecenter = checked
            idleMsPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tabBehavior.addView(swIdleRecenter.view)
        tabBehavior.addView(idleMsPanel)

        tabBehavior.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_edge_reset_label)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        })
        tabBehavior.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.edge_off),
                    loc.getString(R.string.edge_full_screen),
                    loc.getString(R.string.edge_right_screen)
                ),
                edgeMode
            ) { edgeMode = it }
        )

        tabBehavior.addView(TextView(ctx).apply {
            text = loc.getString(R.string.fps_cursor_restore_title)
            setTextColor(palette.textMuted)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        })
        tabBehavior.addView(
            makeSegmentedBar(
                listOf(
                    loc.getString(R.string.fps_cursor_restore_center),
                    loc.getString(R.string.fps_cursor_restore_last)
                ),
                restoreMode
            ) { restoreMode = it }
        )

        val tabContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabAim)
            addView(tabResistance)
            addView(tabBehavior)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            addView(tabContainer)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { topMargin = dp(8); bottomMargin = dp(4) }
        })
        val swApplyAll = palette.makeDarkroomToggleRow(ctx, loc.getString(R.string.fps_apply_all_mappings), false) { checked ->
            applyAllMappings = checked
        }
        root.addView(swApplyAll.view)

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        }
        footer.addView(palette.makePillButton(ctx, loc.getString(R.string.cancel), palette.bgSecondary, heightDp = 40, radiusDp = 0) {
            dlg.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
        })
        footer.addView(palette.makePillButton(ctx, loc.getString(R.string.save), palette.accentPrimary, heightDp = 40, radiusDp = 0) {
            pos.size = 0
            pos.sizeRatio = chosenSize.toFloat() / host.screenWidth.coerceAtLeast(1)
            val parsedSensX = etX.text.toString().toFloatOrNull() ?: 1.0f
            val parsedSensY = etY.text.toString().toFloatOrNull() ?: 1.0f
            val parsedAdsX = etAdsX.text.toString().toFloatOrNull() ?: 0.6f
            val parsedAdsY = etAdsY.text.toString().toFloatOrNull() ?: 0.6f
            val parsedFireY = etFireY.text.toString().toFloatOrNull() ?: 1.5f
            val parsedIdleMs = (etIdleMs.text.toString().toIntOrNull() ?: idleDelayMs).coerceIn(50, 5000)
            val parsedResX = etResX.text.toString().toFloatOrNull() ?: 0.5f
            val parsedResY = etResY.text.toString().toFloatOrNull() ?: 50.0f
            val targetSlots = if (applyAllMappings) {
                (1..AppPreferences.getSlotCount(appCtx, pkg).coerceAtLeast(1)).toList()
            } else {
                listOf(activeSlot)
            }
            val editor = kp.edit()
            targetSlots.forEach { slot ->
                editor
                    .putString(KeyPositionManager.fpsTriggerKey(pkg, slot), triggerKey)
                    .putFloat(KeyPositionManager.fpsSensXKey(pkg, slot), parsedSensX)
                    .putFloat(KeyPositionManager.fpsSensYKey(pkg, slot), parsedSensY)
                    .putBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_x", slot), invX)
                    .putBoolean(KeyPositionManager.slotKey(pkg, "fps_invert_y", slot), invY)
                    .putBoolean(KeyPositionManager.slotKey(pkg, "fps_ads_enabled", slot), adsEnabled)
                    .putString(KeyPositionManager.slotKey(pkg, "fps_ads_key", slot), adsKey)
                    .putInt(KeyPositionManager.slotKey(pkg, "fps_ads_mode", slot), adsMode)
                    .putFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_x", slot), parsedAdsX)
                    .putFloat(KeyPositionManager.slotKey(pkg, "fps_ads_sens_y", slot), parsedAdsY)
                    .putBoolean(KeyPositionManager.slotKey(pkg, "fps_fire_y_enabled", slot), fireYEnabled)
                    .putFloat(KeyPositionManager.slotKey(pkg, "fps_fire_sens_y", slot), parsedFireY)
                    .putBoolean(KeyPositionManager.slotKey(pkg, "fps_idle_recenter", slot), idleRecenter)
                    .putInt(KeyPositionManager.slotKey(pkg, "fps_idle_recenter_ms", slot), parsedIdleMs)
                    .putBoolean(KeyPositionManager.fpsResistanceOffKey(pkg, slot), !resXOn)
                    .putFloat(KeyPositionManager.fpsResistanceKey(pkg, slot), parsedResX)
                    .putBoolean(KeyPositionManager.fpsResistanceOffYKey(pkg, slot), !resYOn)
                    .putFloat(KeyPositionManager.fpsResistanceYKey(pkg, slot), parsedResY)
                    .putInt(KeyPositionManager.fpsEdgeResetModeKey(pkg, slot), edgeMode)
                    .putInt(KeyPositionManager.fpsCursorRestoreModeKey(pkg, slot), restoreMode)
            }
            editor.apply()
            AppPreferences.setFpsOnlyCrosshair(appCtx, pkg, fpsOnlyCrosshair)
            host.onFpsConfigSaved()
            dlg.dismiss()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        host.showManagedDialog(dlg)
    }
}

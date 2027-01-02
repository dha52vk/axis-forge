package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.service.ShizukuServiceManager

object OverlayEngineSettingsDialog {

    interface Host {
        val targetPackage: String
        fun showManagedDialog(dlg: AlertDialog)
        fun showKeyCaptureDialog(title: String, allowLeftClick: Boolean, onCaptured: (String) -> Unit)
        fun setSystemPointerLocation(enabled: Boolean)
        fun onSettingsSaved(hintsVisibleOverride: Boolean?)
    }

    fun show(ctx: Context, loc: Context, palette: OverlayThemePalette, host: Host) {
        val appCtx = ctx.applicationContext
        val dp = palette::dp
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val pkg = host.targetPackage

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tabInput = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val tabDisplay = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabMouse = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabs = listOf(tabInput, tabDisplay, tabMouse)
        var activeTab = 0
        val tabBtns = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        fun refreshTabs() {
            tabBtns.forEachIndexed { i, tv ->
                val active = i == activeTab
                tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
            tabs.forEachIndexed { i, v -> v.visibility = if (i == activeTab) View.VISIBLE else View.GONE }
        }
        listOf(
            loc.getString(R.string.overlay_settings_tab_input),
            loc.getString(R.string.overlay_settings_tab_hud),
            loc.getString(R.string.overlay_settings_tab_mouse)
        ).forEachIndexed { idx, label ->
            if (idx > 0) {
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
                setPadding(dp(4), 0, dp(4), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    activeTab = idx
                    refreshTabs()
                }
            }
            tabBtns.add(tv)
            tabBar.addView(tv)
        }
        refreshTabs()

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.btn_setting)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(12) }
        })
        header.addView(tabBar)
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(8) }
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(View(ctx).apply {
            setBackgroundColor(palette.strokeSubtle)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
                .apply { bottomMargin = dp(8) }
        })

        fun makeSwitchRow(labelRes: Int, initial: Boolean): OverlayThemePalette.ToggleRow =
            palette.makeToggleRow(ctx, loc.getString(labelRes), initial)

        fun addSliderRow(
            container: LinearLayout,
            labelRes: Int,
            maxVal: Int,
            initialProgress: Int,
            formatVal: (Int) -> String
        ): SeekBar {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            val valTv = TextView(ctx).apply {
                text = formatVal(initialProgress)
                setTextColor(palette.accentPrimary)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
            }
            row.addView(TextView(ctx).apply {
                text = loc.getString(labelRes)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(valTv)
            container.addView(row)
            val sb = SeekBar(ctx).apply {
                max = maxVal
                progress = initialProgress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        valTv.text = formatVal(p)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            container.addView(sb)
            return sb
        }

        // TAB 0: INPUT
        val initialRandom = AppPreferences.getRandomMode(appCtx, pkg)
        val joyRandPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (initialRandom) View.VISIBLE else View.GONE
        }
        val seekJoyRand = addSliderRow(
            joyRandPanel,
            R.string.joystick_random_level,
            50,
            AppPreferences.getRandomJoystickLevel(appCtx, pkg)
        ) { "$it" }
        val swRandom = palette.makeToggleRow(ctx, loc.getString(R.string.random_mode), initialRandom) { checked ->
            joyRandPanel.visibility = if (checked) View.VISIBLE else View.GONE
        }
        val swShift = makeSwitchRow(R.string.shift_wasd_mode, AppPreferences.getShiftWasdMode(appCtx, pkg))
        tabInput.addView(swRandom.view)
        tabInput.addView(joyRandPanel)
        tabInput.addView(swShift.view)

        var pendingSwitchKey = AppPreferences.getSwitchKey(appCtx, pkg)
        var pendingResetAimKey = AppPreferences.getResetAimKey(appCtx, pkg)
        fun addKeyBindRow(labelRes: Int, initialKey: String, onChanged: (String) -> Unit) {
            var currentKey = initialKey
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44))
                    .apply { topMargin = dp(4) }
            }
            row.addView(TextView(ctx).apply {
                text = loc.getString(labelRes)
                setTextColor(palette.textPrimary)
                textSize = 13f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val seg = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36))
            }
            val keyBtn = TextView(ctx).apply {
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                minWidth = dp(76)
                setPadding(dp(12), 0, dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            }
            val divider = View(ctx).apply {
                setBackgroundColor(palette.strokeSubtle)
                layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
            }
            val clearBtn = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_af_close)
                setColorFilter(palette.textMuted)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = loc.getString(R.string.remove)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            }
            fun refreshUi() {
                val hasKey = currentKey.isNotEmpty()
                keyBtn.text = if (hasKey) EvdevKeyMapper.toShortLabel(currentKey)
                else loc.getString(R.string.switch_mapping_key_unset)
                keyBtn.setTextColor(if (hasKey) palette.accentPrimary else palette.textMuted)
                divider.visibility = if (hasKey) View.VISIBLE else View.GONE
                clearBtn.visibility = if (hasKey) View.VISIBLE else View.GONE
            }
            keyBtn.setOnClickListener {
                host.showKeyCaptureDialog(loc.getString(labelRes), allowLeftClick = false) { newKey ->
                    currentKey = newKey
                    onChanged(newKey)
                    refreshUi()
                }
            }
            clearBtn.setOnClickListener {
                currentKey = ""
                onChanged("")
                refreshUi()
            }
            refreshUi()
            seg.addView(keyBtn)
            seg.addView(divider)
            seg.addView(clearBtn)
            row.addView(seg)
            tabInput.addView(row)
        }
        addKeyBindRow(R.string.menu_switch_mapping, pendingSwitchKey) { pendingSwitchKey = it }
        addKeyBindRow(R.string.overlay_quick_reset, pendingResetAimKey) { pendingResetAimKey = it }

        // TAB 1: DISPLAY & HUD
        val swFps = makeSwitchRow(R.string.show_fps, AppPreferences.getShowFps(appCtx, pkg))
        val swMappingName = makeSwitchRow(R.string.show_mapping_name, AppPreferences.getShowMappingName(appCtx, pkg))
        val swTemp = makeSwitchRow(R.string.show_battery_temp, AppPreferences.getShowBatteryTemp(appCtx, pkg))
        val swRam = makeSwitchRow(R.string.show_ram, AppPreferences.getShowRam(appCtx, pkg))
        val swCpu = makeSwitchRow(R.string.show_cpu, AppPreferences.getShowCpu(appCtx, pkg))
        val swDebugHud = makeSwitchRow(R.string.show_debug_hud, AppPreferences.getShowDebugHud(appCtx, pkg))
        val systemPtrOn = runCatching {
            Settings.System.getInt(appCtx.contentResolver, "pointer_location", 0) != 0
        }.getOrDefault(false)
        val swPtr = makeSwitchRow(R.string.pointer_location, systemPtrOn)

        fun addTogglePair(
            left: OverlayThemePalette.ToggleRow,
            right: OverlayThemePalette.ToggleRow
        ) {
            left.view.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) }
            right.view.layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
            tabDisplay.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
                addView(left.view)
                addView(right.view)
            })
        }
        addTogglePair(swMappingName, swFps)
        addTogglePair(swTemp, swRam)
        addTogglePair(swCpu, swPtr)
        swDebugHud.view.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(40)
        ).apply { bottomMargin = dp(6) }
        tabDisplay.addView(swDebugHud.view)

        val prevOpacity = AppPreferences.getOverlayOpacity(appCtx, pkg)
        val seekOpacity = addSliderRow(tabDisplay, R.string.overlay_opacity, 100, prevOpacity) { "$it%" }
        val seekSize = addSliderRow(
            tabDisplay,
            R.string.overlay_size,
            90,
            (AppPreferences.getOverlaySize(appCtx, pkg) - 10).coerceIn(0, 90)
        ) { "${10 + it}" }

        // TAB 2: MOUSE
        val seekSens = addSliderRow(
            tabMouse,
            R.string.mouse_sensitivity,
            99,
            AppPreferences.getCursorSensitivity(appCtx, pkg) - 1
        ) { "${1 + it}" }

        tabMouse.addView(TextView(ctx).apply {
            text = loc.getString(R.string.mouse_polling_rate)
            setTextColor(palette.textPrimary)
            textSize = 13f
            typeface = mediumType
            setPadding(0, dp(12), 0, dp(6))
        })
        val curPoll = AppPreferences.getMousePollingRate(appCtx, pkg)
        var selectedPollIdx = AppPreferences.POLLING_RATE_VALUES.indexOf(curPoll).takeIf { it >= 0 } ?: 2
        val pollStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36))
                .apply { bottomMargin = dp(4) }
        }
        val pollLabels = arrayOf("60", "125", "250", "500", "1000", "Max")
        val pollBtns = mutableListOf<TextView>()
        fun refreshPollButtons() {
            pollBtns.forEachIndexed { idx, tv ->
                val active = idx == selectedPollIdx
                tv.setTextColor(if (active) palette.accentPrimary else palette.textMuted)
                tv.background = if (active) palette.makeCardBg(0x26D9923B.toInt(), 0, palette.accentForge, 1) else null
            }
        }
        AppPreferences.POLLING_RATE_VALUES.forEachIndexed { idx, _ ->
            if (idx > 0) {
                pollStrip.addView(View(ctx).apply {
                    setBackgroundColor(palette.strokeSubtle)
                    layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val tv = TextView(ctx).apply {
                text = pollLabels[idx]
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    selectedPollIdx = idx
                    refreshPollButtons()
                }
            }
            pollBtns.add(tv)
            pollStrip.addView(tv)
        }
        refreshPollButtons()
        tabMouse.addView(pollStrip)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(tabInput)
            addView(tabDisplay)
            addView(tabMouse)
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
            val pollHz = AppPreferences.POLLING_RATE_VALUES[selectedPollIdx.coerceIn(0, AppPreferences.POLLING_RATE_VALUES.lastIndex)]
            AppPreferences.setRandomMode(appCtx, pkg, swRandom.isChecked)
            AppPreferences.setRandomJoystickLevel(appCtx, pkg, seekJoyRand.progress)
            AppPreferences.setShiftWasdMode(appCtx, pkg, swShift.isChecked)
            AppPreferences.setSwitchKey(appCtx, pkg, pendingSwitchKey)
            AppPreferences.setResetAimKey(appCtx, pkg, pendingResetAimKey)
            AppPreferences.setShowFps(appCtx, pkg, swFps.isChecked)
            AppPreferences.setShowMappingName(appCtx, pkg, swMappingName.isChecked)
            AppPreferences.setShowBatteryTemp(appCtx, pkg, swTemp.isChecked)
            AppPreferences.setShowRam(appCtx, pkg, swRam.isChecked)
            AppPreferences.setShowCpu(appCtx, pkg, swCpu.isChecked)
            AppPreferences.setShowDebugHud(appCtx, pkg, swDebugHud.isChecked)
            AppPreferences.setPointerLocation(appCtx, pkg, swPtr.isChecked)
            AppPreferences.setOverlayOpacity(appCtx, pkg, seekOpacity.progress)
            AppPreferences.setOverlaySize(appCtx, pkg, 10 + seekSize.progress)
            AppPreferences.setCursorSensitivity(appCtx, pkg, 1 + seekSens.progress)
            AppPreferences.setMousePollingRate(appCtx, pkg, pollHz)

            runCatching {
                val svc = ShizukuServiceManager.service
                svc?.setRandomClickSettings(swRandom.isChecked, 12)
                svc?.setRandomJoystickSettings(swRandom.isChecked && seekJoyRand.progress > 0, seekJoyRand.progress)
                svc?.setShiftWasdMode(swShift.isChecked)
                svc?.setMouseSensitivity(1 + seekSens.progress)
                svc?.setPollingRate(pollHz)
            }
            if (swPtr.isChecked != systemPtrOn) {
                host.setSystemPointerLocation(swPtr.isChecked)
            }
            val hintsOverride = when {
                seekOpacity.progress == 0 -> false
                prevOpacity == 0 -> true
                else -> null
            }
            host.onSettingsSaved(hintsOverride)
            dlg.dismiss()
        }.apply {
            setTextColor(palette.accentInk)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(4) }
        })
        root.addView(footer)

        host.showManagedDialog(dlg)
    }
}

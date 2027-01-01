package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dha.axisforge.R
import com.dha.axisforge.graphics.AngleTextureManager
import com.dha.axisforge.graphics.BypassChargingManager
import com.dha.axisforge.graphics.DisplayColorManager
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.ColorSettings
import com.dha.axisforge.model.GameEntry
import com.dha.axisforge.model.ResolutionPreset
import com.dha.axisforge.model.TextureSettings
import com.dha.axisforge.service.ShizukuServiceManager
import com.dha.axisforge.ui.widget.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal fun simpleSeekListener(onChanged: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = onChanged(progress)
    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
}

object MainGraphicsDialogs {

    fun showPortraitGraphicsDialog(activity: AppCompatActivity, entry: GameEntry) {
        val textPrimary = ContextCompat.getColor(activity, R.color.af_text)
        val textSecondary = ContextCompat.getColor(activity, R.color.af_text_secondary)
        val textMuted = ContextCompat.getColor(activity, R.color.af_text_muted)
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_af_card)
            setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_af_arcade_header)
            setPadding(0, 0, 0, activity.dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(44)
            ).apply { bottomMargin = activity.dp(12) }
        }
        header.addView(TextView(activity).apply {
            text = "${activity.getString(R.string.section_resolution_title)} · ${entry.label}"
            setTextColor(textPrimary)
            textSize = 16f
            typeface = mediumType
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = ImageView(activity).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(textSecondary)
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            contentDescription = activity.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(activity.dp(32), activity.dp(32))
        }
        header.addView(closeBtn)
        root.addView(header)

        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }

        fun addOptionRow(labelRes: Int, bottomMarginDp: Int, onClick: () -> Unit) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_af_arcade_row)
                setPadding(activity.dp(16), 0, activity.dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    activity.dp(48)
                ).apply { bottomMargin = activity.dp(bottomMarginDp) }
                setOnClickListener {
                    dlg.dismiss()
                    onClick()
                }
            }
            row.addView(TextView(activity).apply {
                text = activity.getString(labelRes)
                setTextColor(textPrimary)
                textSize = 14f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_af_chevron_right)
                setColorFilter(textMuted)
                layoutParams = LinearLayout.LayoutParams(activity.dp(16), activity.dp(16))
            })
            root.addView(row)
        }

        addOptionRow(R.string.texture_downscale, 8) { showTextureSettingsDialog(activity, entry.packageName) }
        addOptionRow(R.string.color_settings_button, 8) { showColorSettingsDialog(activity, entry.packageName) }
        addOptionRow(R.string.select_resolution, 0) { showResolutionPickerDialog(activity, entry.packageName) }

        dlg.show()
    }

    fun showResolutionPickerDialog(activity: AppCompatActivity, pkg: String) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_resolution_picker, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val group = v.findViewById<RadioGroup>(R.id.resolutionOptions)
        val current = AppPreferences.getResolutionPreset(activity, pkg)
        val presets = mutableListOf<ResolutionPreset?>().apply {
            add(null) // Default
            add(ResolutionPreset(1280, 720, 320))
            add(ResolutionPreset(1600, 900, 320))
            add(ResolutionPreset(1920, 1080, 420))
            addAll(AppPreferences.loadCustomResolutions(activity))
        }
        var selectedIdx = presets.indexOfFirst { it == current }.coerceAtLeast(0)
        val rowViews = mutableListOf<TextView>()
        val monoType = Typeface.MONOSPACE
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fun refreshRows() {
            rowViews.forEachIndexed { idx, tv ->
                val active = idx == selectedIdx
                tv.setBackgroundResource(if (active) R.drawable.bg_af_slot_active else R.drawable.bg_af_btn)
                tv.setTextColor(ContextCompat.getColor(activity, if (active) R.color.af_accent else R.color.af_text))
            }
        }
        presets.forEachIndexed { idx, p ->
            val tv = TextView(activity).apply {
                text = if (p == null) activity.getString(R.string.default_option)
                else activity.getString(R.string.resolution_option_format, p.width, p.height, p.density)
                textSize = 13f
                typeface = if (p == null) mediumType else monoType
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(activity.dp(12), 0, activity.dp(12), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    activity.dp(40)
                ).apply { bottomMargin = activity.dp(6) }
                setOnClickListener {
                    selectedIdx = idx
                    refreshRows()
                }
            }
            rowViews.add(tv)
            group.addView(tv)
        }
        refreshRows()
        v.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnAdd).setOnClickListener {
            dialog.dismiss()
            showAddResolutionDialog(activity, pkg) { showResolutionPickerDialog(activity, pkg) }
        }
        v.findViewById<View>(R.id.btnDelete).setOnClickListener {
            if (selectedIdx >= 4) {
                val custom = AppPreferences.loadCustomResolutions(activity)
                val customIdx = selectedIdx - 4
                if (customIdx in custom.indices) {
                    custom.removeAt(customIdx)
                    AppPreferences.saveCustomResolutions(activity, custom)
                    Toast.makeText(activity, R.string.resolution_deleted, Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    showResolutionPickerDialog(activity, pkg)
                }
            }
        }
        v.findViewById<View>(R.id.btnSave).setOnClickListener {
            val chosen = presets.getOrNull(selectedIdx)
            AppPreferences.setResolutionPreset(activity, pkg, chosen)
            if (chosen == null) {
                Toast.makeText(activity, R.string.resolution_set_default, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.resolution_saved, chosen.width, chosen.height, chosen.density),
                    Toast.LENGTH_SHORT
                ).show()
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showAddResolutionDialog(activity: AppCompatActivity, pkg: String, onAdded: () -> Unit) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_resolution, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val resPresetGroup = v.findViewById<GridLayout>(R.id.resolutionPresetGroup)
        val customResFields = v.findViewById<View>(R.id.customResolutionFields)
        val customDensityRow = v.findViewById<View>(R.id.customDensityRow)
        val etW = v.findViewById<EditText>(R.id.etWidth)
        val etH = v.findViewById<EditText>(R.id.etHeight)
        val etD = v.findViewById<EditText>(R.id.etDensity)

        val ratioButtons = listOf(
            v.findViewById<AppCompatRadioButton>(R.id.rbRatio4x3) to (4 to 3),
            v.findViewById<AppCompatRadioButton>(R.id.rbRatio16x9) to (16 to 9),
            v.findViewById<AppCompatRadioButton>(R.id.rbRatio20x9) to (20 to 9),
            v.findViewById<AppCompatRadioButton>(R.id.rbRatio22x9) to (22 to 9),
            v.findViewById<AppCompatRadioButton>(R.id.rbRatioCustom) to null
        )

        val resWidths = intArrayOf(960, 1280, 1600, 1920, 2560, 3840)
        val resButtons = listOf(
            v.findViewById<AppCompatRadioButton>(R.id.rbRes960),
            v.findViewById<AppCompatRadioButton>(R.id.rbRes1280),
            v.findViewById<AppCompatRadioButton>(R.id.rbRes1600),
            v.findViewById<AppCompatRadioButton>(R.id.rbRes1920),
            v.findViewById<AppCompatRadioButton>(R.id.rbRes2560),
            v.findViewById<AppCompatRadioButton>(R.id.rbRes3840)
        )

        var selectedW = 1920
        var selectedH = 1080
        var useCustomRatio = false

        fun updateResLabels(num: Int, den: Int) {
            resButtons.forEachIndexed { idx, rb ->
                val w = resWidths[idx]
                val h = ((w * den / num) / 2) * 2
                rb.text = activity.getString(R.string.resolution_size_format, w, h)
                rb.tag = w to h
                if (rb.isChecked) {
                    selectedW = w
                    selectedH = h
                }
            }
        }

        resButtons.forEach { rb ->
            rb.setOnClickListener {
                resButtons.forEach { other -> other.isChecked = (other === rb) }
                val pair = rb.tag as? Pair<*, *>
                if (pair != null) {
                    selectedW = pair.first as Int
                    selectedH = pair.second as Int
                }
            }
        }
        resButtons[3].isChecked = true

        ratioButtons.forEach { (rb, ratio) ->
            rb.setOnClickListener {
                ratioButtons.forEach { (other, _) -> other.isChecked = (other === rb) }
                if (ratio == null) {
                    useCustomRatio = true
                    resPresetGroup.visibility = View.GONE
                    customResFields.visibility = View.VISIBLE
                } else {
                    useCustomRatio = false
                    resPresetGroup.visibility = View.VISIBLE
                    customResFields.visibility = View.GONE
                    updateResLabels(ratio.first, ratio.second)
                }
            }
        }
        ratioButtons[1].first.isChecked = true
        updateResLabels(16, 9)

        val rbD240 = v.findViewById<AppCompatRadioButton>(R.id.rbDensity240)
        val rbD320 = v.findViewById<AppCompatRadioButton>(R.id.rbDensity320)
        val rbD480 = v.findViewById<AppCompatRadioButton>(R.id.rbDensity480)
        val rbDCustom = v.findViewById<AppCompatRadioButton>(R.id.rbDensityCustom)
        val densityButtons = listOf(rbD240, rbD320, rbD480, rbDCustom)
        densityButtons.forEach { rb ->
            rb.setOnClickListener {
                densityButtons.forEach { other -> other.isChecked = (other === rb) }
                customDensityRow.visibility = if (rb === rbDCustom) View.VISIBLE else View.GONE
            }
        }
        rbD320.isChecked = true

        v.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnOk).setOnClickListener {
            val w = if (useCustomRatio) etW.text.toString().toIntOrNull() ?: 0 else selectedW
            val h = if (useCustomRatio) etH.text.toString().toIntOrNull() ?: 0 else selectedH
            val d = when {
                rbD240.isChecked -> 240
                rbD320.isChecked -> 320
                rbD480.isChecked -> 480
                else -> etD.text.toString().toIntOrNull() ?: 0
            }
            if (w < 320 || h < 240 || d < 100) {
                Toast.makeText(activity, R.string.resolution_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val custom = AppPreferences.loadCustomResolutions(activity)
            custom.add(ResolutionPreset(w, h, d))
            AppPreferences.saveCustomResolutions(activity, custom)
            AppPreferences.setResolutionPreset(activity, pkg, ResolutionPreset(w, h, d))
            Toast.makeText(activity, activity.getString(R.string.resolution_added, w, h, d), Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            onAdded()
        }
        dialog.show()
    }

    fun showTextureSettingsDialog(activity: AppCompatActivity, pkg: String) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_texture_settings, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val cur = AppPreferences.getTextureSettings(activity, pkg)
        val swEnabled = v.findViewById<SwitchCompat>(R.id.switchDownscaleEnabled)
        val seekScale = v.findViewById<SeekBar>(R.id.seekResolutionScale)
        val tvScale = v.findViewById<TextView>(R.id.tvResolutionScaleValue)
        val seekLod = v.findViewById<SeekBar>(R.id.seekTextureLod)
        val tvLod = v.findViewById<TextView>(R.id.tvTextureLodValue)
        val swSharp = v.findViewById<SwitchCompat>(R.id.switchSharpPixels)
        val swHard = v.findViewById<SwitchCompat>(R.id.switchHardDistanceSteps)

        val lodNames = listOf(
            activity.getString(R.string.texture_lod_off),
            activity.getString(R.string.texture_detail_medium),
            activity.getString(R.string.texture_detail_low),
            activity.getString(R.string.texture_detail_light),
            activity.getString(R.string.texture_detail_extremely_low)
        )

        val scaleSteps = intArrayOf(30, 35, 40, 45, 50, 55, 60, 65, 70, 75, 80, 85, 90, 100)
        fun nearestScaleIdx(pct: Int): Int =
            scaleSteps.indices.minByOrNull { abs(scaleSteps[it] - pct) } ?: scaleSteps.lastIndex

        swEnabled.isChecked = cur.enabled
        seekScale.max = scaleSteps.lastIndex
        seekScale.progress = nearestScaleIdx(cur.resolutionScalePercent)
        tvScale.text = activity.getString(R.string.resolution_scale_value, scaleSteps[seekScale.progress])
        seekScale.setOnSeekBarChangeListener(simpleSeekListener { p ->
            tvScale.text = activity.getString(R.string.resolution_scale_value, scaleSteps[p.coerceIn(0, scaleSteps.lastIndex)])
        })

        seekLod.max = 4
        seekLod.progress = cur.lodLevel.coerceIn(0, 4)
        tvLod.text = lodNames[seekLod.progress]
        seekLod.setOnSeekBarChangeListener(simpleSeekListener { p ->
            tvLod.text = lodNames[p.coerceIn(0, 4)]
        })

        swSharp.isChecked = cur.sharpPixels
        swHard.isChecked = cur.hardDistanceSteps

        fun updateEnabledState(enabled: Boolean) {
            val a = if (enabled) 1f else 0.45f
            seekScale.isEnabled = enabled; seekScale.alpha = a
            seekLod.isEnabled = enabled; seekLod.alpha = a
            swSharp.isEnabled = enabled; swSharp.alpha = a
            swHard.isEnabled = enabled; swHard.alpha = a
            tvScale.alpha = a
            tvLod.alpha = a
        }
        updateEnabledState(cur.enabled)
        swEnabled.setOnCheckedChangeListener { _, isChecked -> updateEnabledState(isChecked) }

        v.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnSave).setOnClickListener {
            val s = TextureSettings(
                enabled = swEnabled.isChecked,
                resolutionScalePercent = scaleSteps[seekScale.progress.coerceIn(0, scaleSteps.lastIndex)],
                lodLevel = seekLod.progress,
                sharpPixels = swSharp.isChecked,
                hardDistanceSteps = swHard.isChecked
            )
            AppPreferences.setTextureSettings(activity, pkg, s)
            activity.lifecycleScope.launch {
                val msgRes = withContext(Dispatchers.IO) {
                    val svc = ShizukuServiceManager.awaitService(activity, 2500L)
                    if (svc == null) R.string.shizuku_not_connected
                    else when (AngleTextureManager.applyDetailed(activity, pkg, s)) {
                        AngleTextureManager.ApplyResult.OK -> R.string.texture_settings_saved
                        AngleTextureManager.ApplyResult.DOWNSCALE_FAILED -> R.string.texture_apply_downscale_failed
                        AngleTextureManager.ApplyResult.ANGLE_FAILED -> R.string.texture_apply_angle_failed
                    }
                }
                Toast.makeText(
                    activity,
                    msgRes,
                    if (msgRes == R.string.texture_settings_saved) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
                ).show()
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showLaunchOptionsDialog(activity: AppCompatActivity, pkg: String) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_launch_options, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val current = AppPreferences.getLaunchOptions(activity, pkg)
        val swAutoBrightness = v.findViewById<SwitchCompat>(R.id.swAutoBrightness)
        val swDnd = v.findViewById<SwitchCompat>(R.id.swDnd)
        val swClearMemory = v.findViewById<SwitchCompat>(R.id.swClearMemory)
        val swHeadsUp = v.findViewById<SwitchCompat>(R.id.swHeadsUp)
        val swGamePerf = v.findViewById<SwitchCompat>(R.id.swGamePerf)
        val swAnimations = v.findViewById<SwitchCompat>(R.id.swAnimations)
        val bypassStrip = v.findViewById<View>(R.id.bypassModeStrip)
        val bypassBtns = listOf(
            v.findViewById<TextView>(R.id.btnBypassOff),
            v.findViewById<TextView>(R.id.btnBypassCool),
            v.findViewById<TextView>(R.id.btnBypassCutoff)
        )
        val coolPresetGroup = v.findViewById<View>(R.id.coolChargePresetGroup)
        val presetBtns = listOf(
            v.findViewById<TextView>(R.id.btnPresetLight),
            v.findViewById<TextView>(R.id.btnPresetBalanced),
            v.findViewById<TextView>(R.id.btnPresetMax)
        )
        val tvBypassDesc = v.findViewById<TextView>(R.id.tvBypassRootHint)
        val rootReady = BypassChargingManager.isRootAvailable()
        var selectedBypassMode = if (rootReady) current.bypassChargingMode.coerceIn(0, 2) else 0
        var selectedCoolPreset = current.bypassCoolPreset.coerceIn(0, 2)

        fun renderStrip(btns: List<TextView>, selectedIdx: Int) {
            btns.forEachIndexed { idx, tv ->
                val active = idx == selectedIdx
                tv.setBackgroundResource(if (active) R.drawable.bg_af_slot_active else 0)
                tv.setTextColor(
                    ContextCompat.getColor(
                        activity,
                        if (active) R.color.af_accent else R.color.af_text_muted
                    )
                )
            }
        }

        fun refreshChargingUi() {
            renderStrip(bypassBtns, selectedBypassMode)
            renderStrip(presetBtns, selectedCoolPreset)
            coolPresetGroup.visibility = if (rootReady && selectedBypassMode == BypassChargingManager.MODE_COOL_CHARGE) {
                View.VISIBLE
            } else {
                View.GONE
            }
            val descRes = when {
                !rootReady -> R.string.launch_opt_bypass_root_only
                selectedBypassMode == BypassChargingManager.MODE_COOL_CHARGE -> when (selectedCoolPreset) {
                    BypassChargingManager.PRESET_LIGHT -> R.string.launch_opt_bypass_desc_light
                    BypassChargingManager.PRESET_MAX_COOL -> R.string.launch_opt_bypass_desc_max
                    else -> R.string.launch_opt_bypass_desc_balanced
                }
                selectedBypassMode == BypassChargingManager.MODE_BYPASS_CUTOFF -> R.string.launch_opt_bypass_desc_cutoff
                else -> R.string.launch_opt_bypass_desc_off
            }
            tvBypassDesc.setText(descRes)
        }

        bypassBtns.forEachIndexed { idx, tv ->
            tv.isEnabled = rootReady
            tv.setOnClickListener {
                if (!rootReady) return@setOnClickListener
                selectedBypassMode = idx
                refreshChargingUi()
            }
        }
        presetBtns.forEachIndexed { idx, tv ->
            tv.isEnabled = rootReady
            tv.setOnClickListener {
                if (!rootReady) return@setOnClickListener
                selectedCoolPreset = idx
                refreshChargingUi()
            }
        }
        if (!rootReady) bypassStrip.alpha = 0.5f
        refreshChargingUi()

        swAutoBrightness.isChecked = current.disableAutoBrightness
        swDnd.isChecked = current.enableDnd
        swClearMemory.isChecked = current.clearMemory
        swHeadsUp.isChecked = current.disableHeadsUp
        swGamePerf.isEnabled = Build.VERSION.SDK_INT >= 31
        swGamePerf.isChecked = current.gamePerformanceMode && Build.VERSION.SDK_INT >= 31
        if (Build.VERSION.SDK_INT < 31) swGamePerf.alpha = 0.5f
        swAnimations.isChecked = current.disableSystemAnimations

        v.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnSave).setOnClickListener {
            AppPreferences.setLaunchOptions(
                activity,
                pkg,
                AppPreferences.LaunchOptions(
                    disableAutoBrightness = swAutoBrightness.isChecked,
                    enableDnd = swDnd.isChecked,
                    clearMemory = swClearMemory.isChecked,
                    disableHeadsUp = swHeadsUp.isChecked,
                    gamePerformanceMode = swGamePerf.isChecked && Build.VERSION.SDK_INT >= 31,
                    disableSystemAnimations = swAnimations.isChecked,
                    bypassChargingMode = if (rootReady) selectedBypassMode else 0,
                    bypassCoolPreset = selectedCoolPreset
                )
            )
            Toast.makeText(activity, R.string.launch_options_saved, Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }

    fun showColorSettingsDialog(activity: AppCompatActivity, pkg: String) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_color_settings, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val cur = AppPreferences.getColorSettings(activity, pkg)
        val sw = v.findViewById<SwitchCompat>(R.id.switchColorEnabled)
        val seekSat = v.findViewById<SeekBar>(R.id.seekColorSaturation)
        val tvSat = v.findViewById<TextView>(R.id.tvColorSaturationValue)
        val seekHue = v.findViewById<SeekBar>(R.id.seekColorHue)
        val tvHue = v.findViewById<TextView>(R.id.tvColorHueValue)
        val seekCon = v.findViewById<SeekBar>(R.id.seekColorContrast)
        val tvCon = v.findViewById<TextView>(R.id.tvColorContrastValue)

        sw.isChecked = cur.enabled
        seekSat.max = 200
        seekSat.progress = cur.saturation
        tvSat.text = activity.getString(R.string.color_percent_value, cur.saturation)
        seekSat.setOnSeekBarChangeListener(simpleSeekListener { tvSat.text = activity.getString(R.string.color_percent_value, it) })

        seekHue.max = 360
        seekHue.progress = cur.hue
        tvHue.text = activity.getString(R.string.color_hue_value, cur.hue)
        seekHue.setOnSeekBarChangeListener(simpleSeekListener { tvHue.text = activity.getString(R.string.color_hue_value, it) })

        seekCon.max = 100
        seekCon.progress = (cur.contrast - 50).coerceIn(0, 100)
        tvCon.text = activity.getString(R.string.color_percent_value, cur.contrast.coerceIn(50, 150))
        seekCon.setOnSeekBarChangeListener(simpleSeekListener { tvCon.text = activity.getString(R.string.color_percent_value, 50 + it) })

        fun updateEnabledState(enabled: Boolean) {
            val a = if (enabled) 1f else 0.45f
            seekSat.isEnabled = enabled; seekSat.alpha = a
            seekHue.isEnabled = enabled; seekHue.alpha = a
            seekCon.isEnabled = enabled; seekCon.alpha = a
            tvSat.alpha = a
            tvHue.alpha = a
            tvCon.alpha = a
        }
        updateEnabledState(cur.enabled)
        sw.setOnCheckedChangeListener { _, isChecked -> updateEnabledState(isChecked) }

        v.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnSave).setOnClickListener {
            val s = ColorSettings(
                enabled = sw.isChecked,
                saturation = seekSat.progress,
                hue = seekHue.progress,
                contrast = 50 + seekCon.progress
            )
            AppPreferences.setColorSettings(activity, pkg, s)
            activity.lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val svc = ShizukuServiceManager.awaitService(activity, 2500L)
                    if (svc == null) false
                    else DisplayColorManager.apply(activity, s)
                }
                Toast.makeText(
                    activity,
                    if (ok) R.string.color_settings_saved else R.string.shizuku_not_connected,
                    Toast.LENGTH_SHORT
                ).show()
            }
            dialog.dismiss()
        }
        dialog.show()
    }
}

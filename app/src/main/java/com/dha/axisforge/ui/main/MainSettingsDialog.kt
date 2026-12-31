package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatRadioButton
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.dha.axisforge.FloatingOverlayService
import com.dha.axisforge.R
import com.dha.axisforge.graphics.AngleTextureManager
import com.dha.axisforge.graphics.DisplayColorManager
import com.dha.axisforge.graphics.ResolutionDpiManager
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.service.ShizukuServiceManager
import com.dha.axisforge.ui.widget.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MainSettingsDialog {

    interface Host {
        fun onExportDebugLog()
        fun onExportFullBackup(fileName: String)
        fun onImportFullBackup()
        fun onImportCursor(grid: GridLayout)
        fun onImportFloatIcon(grid: GridLayout)
        fun onApplyUiPreferences()
        fun onDismiss()
    }

    fun show(activity: AppCompatActivity, host: Host) {
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val v = activity.layoutInflater.inflate(R.layout.inline_cursor_settings, null)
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
        val titleTv = TextView(activity).apply {
            text = activity.getString(R.string.section_setting_title)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = ImageView(activity).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(ContextCompat.getColor(activity, R.color.af_text_secondary))
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            contentDescription = activity.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(activity.dp(32), activity.dp(32))
        }
        header.addView(titleTv)
        header.addView(closeBtn)

        val scrollContent = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(v)
        }

        scrollContent.addView(TextView(activity).apply {
            text = activity.getString(R.string.backup_section_title)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text_muted))
            textSize = 12f
            typeface = mediumType
            setPadding(0, activity.dp(12), 0, activity.dp(6))
        })
        val backupStrip = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_af_btn)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(36)
            )
        }
        val btnFullBackup = TextView(activity).apply {
            text = activity.getString(R.string.backup_full_btn)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 13f
            typeface = mediumType
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                host.onExportFullBackup("AxisForge-backup-$stamp.zip")
            }
        }
        val btnRestoreBackup = TextView(activity).apply {
            text = activity.getString(R.string.backup_restore_btn)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 13f
            typeface = mediumType
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { host.onImportFullBackup() }
        }
        backupStrip.addView(btnFullBackup)
        backupStrip.addView(View(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.af_stroke))
            layoutParams = LinearLayout.LayoutParams(activity.dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
        })
        backupStrip.addView(btnRestoreBackup)
        scrollContent.addView(backupStrip)

        val exitBtn = AppCompatButton(activity).apply {
            text = activity.getString(R.string.exit_app)
            isAllCaps = false
            setTextColor(ContextCompat.getColor(activity, R.color.af_danger))
            textSize = 13f
            typeface = mediumType
            stateListAnimator = null
            setBackgroundResource(R.drawable.bg_af_arcade_row_danger)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(40)
            ).apply { topMargin = activity.dp(12) }
        }
        scrollContent.addView(exitBtn)

        root.addView(header)
        root.addView(
            ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                addView(scrollContent)
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }

        val themeGroup = v.findViewById<RadioGroup>(R.id.themeMode)
        when (AppPreferences.getThemeMode(activity)) {
            "dark" -> themeGroup.check(R.id.themeDark)
            "light" -> themeGroup.check(R.id.themeLight)
            else -> themeGroup.check(R.id.themeSystem)
        }
        themeGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.themeDark -> "dark"
                R.id.themeLight -> "light"
                else -> "system"
            }
            AppPreferences.setThemeMode(activity, mode)
            host.onApplyUiPreferences()
        }

        val orientGroup = v.findViewById<RadioGroup>(R.id.orientationMode)
        when (AppPreferences.getOrientationMode(activity)) {
            "portrait" -> orientGroup.check(R.id.orientationPortrait)
            "landscape" -> orientGroup.check(R.id.orientationLandscape)
            else -> orientGroup.check(R.id.orientationSystem)
        }
        orientGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.orientationPortrait -> "portrait"
                R.id.orientationLandscape -> "landscape"
                else -> "system"
            }
            AppPreferences.setOrientationMode(activity, mode)
            host.onApplyUiPreferences()
        }

        val langPairs = listOf(
            v.findViewById<AppCompatRadioButton>(R.id.languageSystem) to "system",
            v.findViewById<AppCompatRadioButton>(R.id.languageVietnamese) to "vi",
            v.findViewById<AppCompatRadioButton>(R.id.languageEnglish) to "en",
            v.findViewById<AppCompatRadioButton>(R.id.languagePortugueseBrazil) to "pt-BR",
            v.findViewById<AppCompatRadioButton>(R.id.languageIndonesian) to "id",
            v.findViewById<AppCompatRadioButton>(R.id.languageSpanish) to "es",
            v.findViewById<AppCompatRadioButton>(R.id.languageThai) to "th"
        )
        val savedLang = AppPreferences.getLanguageMode(activity).let { if (it == "in") "id" else it }
        langPairs.forEach { (rb, code) ->
            rb.isChecked = (code == savedLang)
            rb.setOnClickListener {
                langPairs.forEach { (other, c) -> other.isChecked = (c == code) }
                AppPreferences.setLanguageMode(activity, code)
                val tag = if (code == "system") "" else code
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
            }
        }

        val sizeLabel = v.findViewById<TextView>(R.id.sizeLabel)
        fun refreshCursorSizeLabel() {
            sizeLabel.text = activity.getString(R.string.size_format, AppPreferences.getCursorSizePx(activity))
        }
        refreshCursorSizeLabel()
        v.findViewById<View>(R.id.btnSizeMinus).setOnClickListener {
            AppPreferences.setCursorSizePx(activity, AppPreferences.getCursorSizePx(activity) - 4)
            refreshCursorSizeLabel()
        }
        v.findViewById<View>(R.id.btnSizePlus).setOnClickListener {
            AppPreferences.setCursorSizePx(activity, AppPreferences.getCursorSizePx(activity) + 4)
            refreshCursorSizeLabel()
        }

        val cursorGrid = v.findViewById<GridLayout>(R.id.cursorLibrary)
        setupCursorLibraryGrid(activity, cursorGrid, host)

        val floatSizeLabel = v.findViewById<TextView>(R.id.floatSizeLabel)
        fun refreshFloatSizeLabel() {
            floatSizeLabel.text = activity.getString(R.string.float_icon_size_format, AppPreferences.getFloatIconSizeDp(activity))
        }
        refreshFloatSizeLabel()
        v.findViewById<View>(R.id.btnFloatSizeMinus).setOnClickListener {
            AppPreferences.setFloatIconSizeDp(activity, AppPreferences.getFloatIconSizeDp(activity) - 4)
            refreshFloatSizeLabel()
        }
        v.findViewById<View>(R.id.btnFloatSizePlus).setOnClickListener {
            AppPreferences.setFloatIconSizeDp(activity, AppPreferences.getFloatIconSizeDp(activity) + 4)
            refreshFloatSizeLabel()
        }

        val floatOpacityLabel = v.findViewById<TextView>(R.id.floatOpacityLabel)
        fun refreshFloatOpacityLabel() {
            floatOpacityLabel.text = activity.getString(R.string.float_icon_opacity_format, AppPreferences.getFloatIconOpacity(activity))
        }
        refreshFloatOpacityLabel()
        v.findViewById<View>(R.id.btnFloatOpacityMinus).setOnClickListener {
            AppPreferences.setFloatIconOpacity(activity, AppPreferences.getFloatIconOpacity(activity) - 10)
            refreshFloatOpacityLabel()
        }
        v.findViewById<View>(R.id.btnFloatOpacityPlus).setOnClickListener {
            AppPreferences.setFloatIconOpacity(activity, AppPreferences.getFloatIconOpacity(activity) + 10)
            refreshFloatOpacityLabel()
        }

        val floatIconGrid = v.findViewById<GridLayout>(R.id.floatIconLibrary)
        setupFloatIconLibraryGrid(activity, floatIconGrid, host)

        val debugSwitch = v.findViewById<SwitchCompat>(R.id.debugModeSwitch)
        debugSwitch.isChecked = AppPreferences.isDiagnosticsEnabled(activity)
        debugSwitch.setOnCheckedChangeListener { _, checked ->
            AppPreferences.setDiagnosticsEnabled(activity, checked)
            runCatching { ShizukuServiceManager.service?.setSupportDiagnosticsEnabled(checked) }
        }
        v.findViewById<View>(R.id.btnExportDebug).setOnClickListener {
            host.onExportDebugLog()
        }

        exitBtn.setOnClickListener {
            dlg.dismiss()
            activity.stopService(Intent(activity, FloatingOverlayService::class.java))
            activity.lifecycleScope.launch(Dispatchers.IO) {
                DisplayColorManager.reset(activity)
                AngleTextureManager.restore(activity)
                ResolutionDpiManager.reset()
                ShizukuServiceManager.unbind(activity)
            }
            activity.finishAffinity()
        }
        dlg.setOnDismissListener { host.onDismiss() }
        dlg.show()
    }

    fun setupCursorLibraryGrid(activity: AppCompatActivity, grid: GridLayout, host: Host) {
        grid.removeAllViews()
        val selectedSkin = AppPreferences.getSelectedCursorSkin(activity)
        val selectedPath = AppPreferences.getSelectedCursorPath(activity)
        val builtInDrawables = listOf(
            R.drawable.cursor_default,
            R.drawable.ic_cursor_amber_dart,
            R.drawable.ic_cursor_reticle,
            R.drawable.ic_cursor_inverted
        )
        builtInDrawables.forEachIndexed { idx, drawableRes ->
            val isSelected = selectedPath == null && idx == selectedSkin
            val cell = ImageView(activity).apply {
                setImageResource(drawableRes)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(activity.dp(10), activity.dp(10), activity.dp(10), activity.dp(10))
                setBackgroundResource(if (isSelected) R.drawable.bg_cursor_selected else R.drawable.bg_cursor_unselected)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = activity.dp(52)
                    height = activity.dp(52)
                    setMargins(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
                }
                setOnClickListener {
                    AppPreferences.setSelectedCursorPath(activity, null)
                    AppPreferences.setSelectedCursorSkin(activity, idx)
                    setupCursorLibraryGrid(activity, grid, host)
                }
            }
            grid.addView(cell)
        }

        val customPaths = AppPreferences.loadCursorLibrary(activity).filter { File(it).exists() }
        val secondaryColor = ContextCompat.getColor(activity, R.color.af_text_secondary)

        customPaths.forEach { path ->
            val isSelected = selectedPath == path
            val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            fun deleteCursor() {
                val updated = AppPreferences.loadCursorLibrary(activity).filter { it != path }
                AppPreferences.saveCursorLibrary(activity, updated)
                runCatching { File(path).delete() }
                if (AppPreferences.getSelectedCursorPath(activity) == path) {
                    AppPreferences.setSelectedCursorPath(activity, null)
                }
                setupCursorLibraryGrid(activity, grid, host)
            }
            val tile = FrameLayout(activity).apply {
                setBackgroundResource(if (isSelected) R.drawable.bg_cursor_selected else R.drawable.bg_cursor_unselected)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = activity.dp(52)
                    height = activity.dp(52)
                    setMargins(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
                }
            }
            tile.addView(ImageView(activity).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(activity.dp(6), activity.dp(6), activity.dp(6), activity.dp(6))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setOnClickListener {
                    AppPreferences.setSelectedCursorPath(activity, path)
                    setupCursorLibraryGrid(activity, grid, host)
                }
                setOnLongClickListener {
                    deleteCursor()
                    true
                }
            })
            tile.addView(makeCustomDeleteBadge(activity) { deleteCursor() })
            grid.addView(tile)
        }

        grid.addView(makeAddTile(activity, secondaryColor) { host.onImportCursor(grid) })
    }

    fun setupFloatIconLibraryGrid(activity: AppCompatActivity, grid: GridLayout, host: Host) {
        grid.removeAllViews()
        val selectedPath = AppPreferences.getFloatIconPath(activity)
        val secondaryColor = ContextCompat.getColor(activity, R.color.af_text_secondary)

        val defaultIv = ImageView(activity).apply {
            setImageResource(R.mipmap.app_icon_nobg)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(activity.dp(6), activity.dp(6), activity.dp(6), activity.dp(6))
            setBackgroundResource(if (selectedPath == null) R.drawable.bg_cursor_selected else R.drawable.bg_cursor_unselected)
            layoutParams = GridLayout.LayoutParams().apply {
                width = activity.dp(52)
                height = activity.dp(52)
                setMargins(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
            }
            setOnClickListener {
                AppPreferences.setFloatIconPath(activity, null)
                setupFloatIconLibraryGrid(activity, grid, host)
            }
        }
        grid.addView(defaultIv)

        val customPaths = AppPreferences.loadFloatIconLibrary(activity).filter { File(it).exists() }
        customPaths.forEach { path ->
            val isSelected = selectedPath == path
            val bmp = runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            fun deleteFloatIcon() {
                val updated = AppPreferences.loadFloatIconLibrary(activity).filter { it != path }
                AppPreferences.saveFloatIconLibrary(activity, updated)
                runCatching { File(path).delete() }
                if (AppPreferences.getFloatIconPath(activity) == path) {
                    AppPreferences.setFloatIconPath(activity, null)
                }
                setupFloatIconLibraryGrid(activity, grid, host)
            }
            val tile = FrameLayout(activity).apply {
                setBackgroundResource(if (isSelected) R.drawable.bg_cursor_selected else R.drawable.bg_cursor_unselected)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = activity.dp(52)
                    height = activity.dp(52)
                    setMargins(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
                }
            }
            tile.addView(ImageView(activity).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(activity.dp(6), activity.dp(6), activity.dp(6), activity.dp(6))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                setOnClickListener {
                    AppPreferences.setFloatIconPath(activity, path)
                    setupFloatIconLibraryGrid(activity, grid, host)
                }
                setOnLongClickListener {
                    deleteFloatIcon()
                    true
                }
            })
            tile.addView(makeCustomDeleteBadge(activity) { deleteFloatIcon() })
            grid.addView(tile)
        }

        grid.addView(makeAddTile(activity, secondaryColor) { host.onImportFloatIcon(grid) })
    }

    private fun makeCustomDeleteBadge(activity: AppCompatActivity, onDelete: () -> Unit): ImageView {
        val dangerColor = ContextCompat.getColor(activity, R.color.af_danger)
        val surfaceColor = ContextCompat.getColor(activity, R.color.af_surface)
        return ImageView(activity).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(dangerColor)
            setPadding(activity.dp(3), activity.dp(3), activity.dp(3), activity.dp(3))
            contentDescription = activity.getString(R.string.remove)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(surfaceColor)
                setStroke(activity.dp(1), dangerColor)
            }
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(activity.dp(18), activity.dp(18), Gravity.TOP or Gravity.END)
            setOnClickListener { onDelete() }
        }
    }

    private fun makeAddTile(activity: AppCompatActivity, tintColor: Int, onClick: () -> Unit): ImageView =
        ImageView(activity).apply {
            setImageResource(R.drawable.ic_af_plus)
            setColorFilter(tintColor)
            setPadding(activity.dp(14), activity.dp(14), activity.dp(14), activity.dp(14))
            contentDescription = activity.getString(R.string.add_game)
            setBackgroundResource(R.drawable.bg_cursor_unselected)
            isClickable = true
            isFocusable = true
            layoutParams = GridLayout.LayoutParams().apply {
                width = activity.dp(52)
                height = activity.dp(52)
                setMargins(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(4))
            }
            setOnClickListener { onClick() }
        }
}

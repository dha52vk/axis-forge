package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dha.axisforge.BuildConfig
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.GameEntry
import com.dha.axisforge.service.UpdateChecker
import com.dha.axisforge.ui.widget.GameListScrollbar
import com.dha.axisforge.ui.widget.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object MainUtilityDialogs {

    fun showConfirmDeleteDialog(
        activity: AppCompatActivity,
        title: String,
        message: String,
        onConfirm: () -> Unit
    ) {
        val textPrimary = ContextCompat.getColor(activity, R.color.af_text)
        val textSecondary = ContextCompat.getColor(activity, R.color.af_text_secondary)
        val dangerColor = ContextCompat.getColor(activity, R.color.af_danger)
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
            text = title
            setTextColor(textPrimary)
            textSize = 16f
            typeface = mediumType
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

        root.addView(TextView(activity).apply {
            text = message
            setTextColor(textSecondary)
            textSize = 14f
            setPadding(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(16))
        })

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }

        btnRow.addView(AppCompatButton(activity).apply {
            setText(R.string.cancel)
            isAllCaps = false
            setTextColor(textPrimary)
            textSize = 13f
            typeface = mediumType
            stateListAnimator = null
            setBackgroundResource(R.drawable.bg_af_btn)
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply { marginEnd = activity.dp(4) }
            setOnClickListener { dlg.dismiss() }
        })
        btnRow.addView(AppCompatButton(activity).apply {
            setText(R.string.remove)
            isAllCaps = false
            setTextColor(dangerColor)
            textSize = 13f
            typeface = mediumType
            stateListAnimator = null
            setBackgroundResource(R.drawable.bg_af_arcade_row_danger)
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply { marginStart = activity.dp(4) }
            setOnClickListener {
                dlg.dismiss()
                onConfirm()
            }
        })
        root.addView(btnRow)
        dlg.show()
    }

    fun showAppPickerDialog(
        activity: AppCompatActivity,
        loadAppIcon: (String) -> Drawable?,
        onPicked: (GameEntry) -> Unit
    ) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_app_picker, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val list = v.findViewById<ListView>(R.id.pickerList)
        val search = v.findViewById<EditText>(R.id.pickerSearch)
        val empty = v.findViewById<TextView>(R.id.pickerEmpty)
        v.findViewById<GameListScrollbar>(R.id.pickerScrollbar).attachTo(list)
        v.findViewById<View>(R.id.pickerCancel).setOnClickListener { dialog.dismiss() }

        activity.lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) {
                val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val pm = activity.packageManager
                pm.queryIntentActivities(mainIntent, 0)
                    .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                    .distinctBy { it.first }
                    .filter { it.first != activity.packageName }
                    .sortedBy { it.second.lowercase() }
            }
            val shown = installed.toMutableList()
            val adapter = object : BaseAdapter() {
                override fun getCount(): Int = shown.size
                override fun getItem(position: Int): Pair<String, String> = shown[position]
                override fun getItemId(position: Int): Long = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                    val row = convertView ?: LayoutInflater.from(activity).inflate(R.layout.item_app_picker, parent, false)
                    val (pkg, label) = shown[position]
                    row.findViewById<TextView>(R.id.appName).text = label
                    row.findViewById<ImageView>(R.id.appIcon).setImageDrawable(loadAppIcon(pkg))
                    return row
                }
            }
            list.adapter = adapter
            list.setOnItemClickListener { _, _, position, _ ->
                val (pkg, label) = shown[position]
                onPicked(GameEntry(pkg, label))
                dialog.dismiss()
            }
            empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim()?.lowercase().orEmpty()
                    shown.clear()
                    shown.addAll(installed.filter { it.second.lowercase().contains(q) || it.first.lowercase().contains(q) })
                    empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
                    adapter.notifyDataSetChanged()
                }
            })
        }
        dialog.show()
    }

    fun showAboutDialog(activity: AppCompatActivity) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_about, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        v.findViewById<TextView>(R.id.aboutVersion).text = activity.getString(R.string.about_version, BuildConfig.VERSION_NAME)
        val btnCheck = v.findViewById<TextView>(R.id.btnAboutCheckUpdate)
        btnCheck.setOnClickListener {
            checkForUpdates(activity, manual = true, triggerButton = btnCheck)
        }
        v.findViewById<View>(R.id.btnAboutClose).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    fun checkForUpdates(
        activity: AppCompatActivity,
        manual: Boolean,
        triggerButton: TextView? = null
    ) {
        if (!manual && !UpdateChecker.shouldAutoCheck(activity)) return
        val originalLabel = triggerButton?.text
        if (manual && triggerButton != null) {
            triggerButton.isEnabled = false
            triggerButton.text = activity.getString(R.string.update_checking)
        }
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val result = UpdateChecker.checkLatest(BuildConfig.VERSION_NAME)
            if (result !is UpdateChecker.CheckResult.Error) {
                UpdateChecker.markChecked(activity)
            }
            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (manual && triggerButton != null) {
                    triggerButton.isEnabled = true
                    triggerButton.text = originalLabel
                }
                when (result) {
                    is UpdateChecker.CheckResult.UpdateAvailable ->
                        showUpdateAvailableDialog(activity, result.release)
                    is UpdateChecker.CheckResult.UpToDate ->
                        if (manual) {
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.update_up_to_date, BuildConfig.VERSION_NAME),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    is UpdateChecker.CheckResult.Error ->
                        if (manual) {
                            if (result.message.contains("UnknownHostException", ignoreCase = true)) {
                                showNetworkBlockedDialog(activity)
                            } else {
                                Toast.makeText(
                                    activity,
                                    "${activity.getString(R.string.update_check_failed)} (${result.message})",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                }
            }
        }
    }

    private fun showUpdateAvailableDialog(
        activity: AppCompatActivity,
        release: UpdateChecker.ReleaseInfo
    ) {
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_popup_panel)
            setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16))
        }
        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.update_available_title, release.tagName)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 16f
            typeface = medium
            setPadding(0, 0, 0, activity.dp(8))
        })
        root.addView(View(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.af_stroke))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(1)
            ).apply { bottomMargin = activity.dp(12) }
        })
        root.addView(TextView(activity).apply {
            text = activity.getString(
                R.string.update_available_current,
                BuildConfig.VERSION_NAME,
                release.tagName
            )
            setTextColor(ContextCompat.getColor(activity, R.color.af_accent))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            fontFeatureSettings = "tnum"
        })

        if (release.notes.isNotEmpty()) {
            val scroll = ScrollView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    activity.dp(200)
                ).apply { topMargin = activity.dp(12) }
            }
            scroll.addView(TextView(activity).apply {
                text = release.notes
                setTextColor(ContextCompat.getColor(activity, R.color.af_text_secondary))
                textSize = 12f
                setLineSpacing(activity.dp(2).toFloat(), 1f)
            })
            root.addView(scroll)
        }

        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = activity.dp(16) }
        }
        val btnLater = AppCompatButton(activity).apply {
            text = activity.getString(R.string.update_later)
            isAllCaps = false
            typeface = medium
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            setBackgroundResource(R.drawable.bg_af_btn)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply {
                marginEnd = activity.dp(8)
            }
            setOnClickListener { dlg.dismiss() }
        }
        val btnDownload = AppCompatButton(activity).apply {
            text = activity.getString(R.string.update_download)
            isAllCaps = false
            typeface = medium
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.vdm_on_accent))
            setBackgroundResource(R.drawable.bg_af_btn_primary)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f)
            setOnClickListener {
                val targetUrl = release.apkUrl ?: release.htmlUrl
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                }
                dlg.dismiss()
            }
        }
        footer.addView(btnLater)
        footer.addView(btnDownload)
        root.addView(footer)
        dlg.show()
    }

    private fun showNetworkBlockedDialog(activity: AppCompatActivity) {
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_popup_panel)
            setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16))
        }
        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.update_network_blocked_title)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 16f
            typeface = medium
            setPadding(0, 0, 0, activity.dp(8))
        })
        root.addView(View(activity).apply {
            setBackgroundColor(ContextCompat.getColor(activity, R.color.af_stroke))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(1)
            ).apply { bottomMargin = activity.dp(12) }
        })
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.update_network_blocked_message)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text_secondary))
            textSize = 13f
            setLineSpacing(activity.dp(2).toFloat(), 1f)
        })

        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = activity.dp(16) }
        }
        val btnClose = AppCompatButton(activity).apply {
            text = activity.getString(R.string.close)
            isAllCaps = false
            typeface = medium
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            setBackgroundResource(R.drawable.bg_af_btn)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply {
                marginEnd = activity.dp(8)
            }
            setOnClickListener { dlg.dismiss() }
        }
        val btnSettings = AppCompatButton(activity).apply {
            text = activity.getString(R.string.open_app_settings)
            isAllCaps = false
            typeface = medium
            textSize = 13f
            setTextColor(ContextCompat.getColor(activity, R.color.vdm_on_accent))
            setBackgroundResource(R.drawable.bg_af_btn_primary)
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f)
            setOnClickListener {
                runCatching {
                    activity.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", activity.packageName, null)
                        )
                    )
                }
                dlg.dismiss()
            }
        }
        footer.addView(btnClose)
        footer.addView(btnSettings)
        root.addView(footer)
        dlg.show()
    }

    fun showInputDevicesDialog(activity: AppCompatActivity, devs: List<InputDevice>) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_input_devices, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        val container = v.findViewById<LinearLayout>(R.id.inputDevicesContainer)
        val empty = v.findViewById<View>(R.id.inputDevicesEmptyView)
        val badge = v.findViewById<TextView>(R.id.inputDeviceBadge)
        badge.text = if (devs.isEmpty()) activity.getString(R.string.input_device_disconnected)
        else activity.getString(R.string.input_device_connected_count, devs.size)
        empty.visibility = if (devs.isEmpty()) View.VISIBLE else View.GONE
        devs.forEach { d ->
            val tv = TextView(activity).apply {
                text = activity.getString(R.string.input_device_list_item, d.name, d.id)
                setTextColor(ContextCompat.getColor(activity, R.color.vdm_text))
                setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            }
            container.addView(tv)
        }
        v.findViewById<View>(R.id.btnCloseInputDevices).setOnClickListener { dialog.dismiss() }
        attachLiveInputTester(dialog, v)
        dialog.show()
    }

    private fun attachLiveInputTester(dialog: AlertDialog, rootView: View) {
        val tvLastKey = rootView.findViewById<TextView>(R.id.tvTesterLastKey)
        val tvPolling = rootView.findViewById<TextView>(R.id.tvTesterPollingHz)
        val timestamps = ArrayDeque<Long>()

        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN) {
                val label = EvdevKeyMapper.androidKeyCodeToKeyName(keyCode)
                    ?.let(EvdevKeyMapper::toShortLabel)
                    ?: KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_")
                tvLastKey.text = label
                return@setOnKeyListener true
            }
            false
        }

        rootView.setOnGenericMotionListener { _, ev ->
            val isMouse = (ev.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
            if (!isMouse) return@setOnGenericMotionListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until ev.historySize) {
                        timestamps.addLast(ev.getHistoricalEventTime(i))
                    }
                    timestamps.addLast(ev.eventTime)
                    val cutoff = ev.eventTime - 500L
                    while (timestamps.isNotEmpty() && timestamps.first() < cutoff) {
                        timestamps.removeFirst()
                    }
                    if (timestamps.size >= 2) {
                        val spanMs = (timestamps.last() - timestamps.first()).coerceAtLeast(1L)
                        val hz = ((timestamps.size - 1) * 1000L / spanMs).toInt().coerceIn(0, 8000)
                        tvPolling.text = "$hz Hz"
                    }
                }
                MotionEvent.ACTION_BUTTON_PRESS -> {
                    val btn = when (ev.actionButton) {
                        MotionEvent.BUTTON_PRIMARY -> "M-L"
                        MotionEvent.BUTTON_SECONDARY -> "M-R"
                        MotionEvent.BUTTON_TERTIARY -> "M-M"
                        MotionEvent.BUTTON_BACK -> "M-S"
                        MotionEvent.BUTTON_FORWARD -> "M-E"
                        else -> null
                    }
                    if (btn != null) tvLastKey.text = btn
                }
            }
            false
        }
    }
}

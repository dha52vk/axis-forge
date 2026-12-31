package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dha.axisforge.BuildConfig
import com.dha.axisforge.R
import com.dha.axisforge.model.GameEntry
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
        v.findViewById<View>(R.id.btnAboutClose).setOnClickListener { dialog.dismiss() }
        dialog.show()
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
        dialog.show()
    }
}

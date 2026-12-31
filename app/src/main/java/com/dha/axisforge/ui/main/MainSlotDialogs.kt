package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.ui.widget.dp
import org.json.JSONObject

object MainSlotDialogs {

    interface Host {
        fun onRequestExport(pkg: String, slots: List<Int>)
        fun onRequestImport(pkg: String)
        fun onSlotsChanged(pkg: String)
        fun showConfirmDelete(title: String, message: String, onConfirm: () -> Unit)
    }

    fun showSlotManagerDialog(activity: AppCompatActivity, pkg: String, host: Host) {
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
            text = activity.getString(R.string.section_config_title)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = ImageView(activity).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(ContextCompat.getColor(activity, R.color.af_text_secondary))
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            contentDescription = activity.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(activity.dp(32), activity.dp(32))
        }
        header.addView(closeBtn)
        root.addView(header)

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(container)
        })

        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }

        val textPrimary = ContextCompat.getColor(activity, R.color.af_text)
        val textSecondary = ContextCompat.getColor(activity, R.color.af_text_secondary)
        val textMuted = ContextCompat.getColor(activity, R.color.af_text_muted)
        val onAccent = ContextCompat.getColor(activity, R.color.vdm_on_accent)
        val strokeColor = ContextCompat.getColor(activity, R.color.af_stroke)
        val dangerColor = ContextCompat.getColor(activity, R.color.af_danger)

        fun refresh() {
            container.removeAllViews()
            val count = AppPreferences.getSlotCount(activity, pkg)
            val active = AppPreferences.getActiveSlot(activity, pkg)

            for (slot in 1..count) {
                val slotName = AppPreferences.getSlotName(activity, pkg, slot)
                val isActive = (slot == active)
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = activity.dp(8) }
                }
                val selectBtn = AppCompatButton(activity).apply {
                    text = "$slot. $slotName"
                    isAllCaps = false
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setPadding(activity.dp(12), 0, activity.dp(12), 0)
                    setTextColor(if (isActive) textPrimary else textSecondary)
                    textSize = 13f
                    typeface = mediumType
                    stateListAnimator = null
                    setBackgroundResource(if (isActive) R.drawable.bg_af_slot_active else R.drawable.bg_af_btn)
                    layoutParams = LinearLayout.LayoutParams(0, activity.dp(44), 1f)
                    setOnClickListener {
                        AppPreferences.setActiveSlot(activity, pkg, slot)
                        host.onSlotsChanged(pkg)
                        refresh()
                    }
                }
                val renameBtn = ImageView(activity).apply {
                    setImageResource(R.drawable.ic_af_edit)
                    setColorFilter(textSecondary)
                    setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
                    setBackgroundResource(R.drawable.bg_af_btn)
                    contentDescription = activity.getString(R.string.mapping_rename)
                    layoutParams = LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)).apply { marginStart = activity.dp(8) }
                    setOnClickListener {
                        val et = EditText(activity).apply {
                            setText(slotName)
                            hint = activity.getString(R.string.mapping_name_hint)
                            setTextColor(textPrimary)
                            setHintTextColor(textMuted)
                            setPadding(activity.dp(12), activity.dp(10), activity.dp(12), activity.dp(10))
                            setBackgroundResource(R.drawable.bg_af_btn)
                            isSingleLine = true
                        }
                        val wrap = LinearLayout(activity).apply {
                            setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(4))
                            addView(et, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, activity.dp(44)))
                        }
                        AlertDialog.Builder(activity)
                            .setTitle(R.string.mapping_rename)
                            .setView(wrap)
                            .setPositiveButton(R.string.save) { _, _ ->
                                val newName = et.text.toString().trim()
                                if (newName.isNotEmpty()) {
                                    AppPreferences.setSlotName(activity, pkg, slot, newName)
                                    host.onSlotsChanged(pkg)
                                    refresh()
                                }
                            }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                }
                row.addView(selectBtn)
                row.addView(renameBtn)
                if (count > 1) {
                    val delBtn = ImageView(activity).apply {
                        setImageResource(R.drawable.ic_af_trash)
                        setColorFilter(dangerColor)
                        setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
                        setBackgroundResource(R.drawable.bg_af_arcade_row_danger)
                        contentDescription = activity.getString(R.string.remove)
                        layoutParams = LinearLayout.LayoutParams(activity.dp(44), activity.dp(44)).apply { marginStart = activity.dp(8) }
                        setOnClickListener {
                            host.showConfirmDelete(
                                activity.getString(R.string.remove),
                                activity.getString(R.string.mapping_delete_confirm, slotName)
                            ) {
                                AppPreferences.deleteSlot(activity, pkg, slot)
                                host.onSlotsChanged(pkg)
                                refresh()
                            }
                        }
                    }
                    row.addView(delBtn)
                }
                container.addView(row)
            }

            container.addView(
                View(activity).apply {
                    setBackgroundColor(strokeColor)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        activity.dp(1)
                    ).apply { topMargin = activity.dp(4); bottomMargin = activity.dp(12) }
                }
            )

            val createRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val btnNew = AppCompatButton(activity).apply {
                text = activity.getString(R.string.mapping_new)
                isAllCaps = false
                setTextColor(onAccent)
                textSize = 13f
                typeface = mediumType
                stateListAnimator = null
                setBackgroundResource(R.drawable.bg_af_btn_primary)
                layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply { marginEnd = activity.dp(4) }
                setOnClickListener {
                    val created = AppPreferences.createSlot(activity, pkg)
                    if (created == null) {
                        Toast.makeText(activity, activity.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS), Toast.LENGTH_SHORT).show()
                    } else {
                        AppPreferences.setActiveSlot(activity, pkg, created)
                        host.onSlotsChanged(pkg)
                        refresh()
                    }
                }
            }
            val btnDup = AppCompatButton(activity).apply {
                text = activity.getString(R.string.mapping_duplicate)
                isAllCaps = false
                setTextColor(textPrimary)
                textSize = 13f
                typeface = mediumType
                stateListAnimator = null
                setBackgroundResource(R.drawable.bg_af_btn)
                layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply { marginStart = activity.dp(4) }
                setOnClickListener {
                    val created = AppPreferences.duplicateSlot(activity, pkg, AppPreferences.getActiveSlot(activity, pkg))
                    if (created == null) {
                        Toast.makeText(activity, activity.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS), Toast.LENGTH_SHORT).show()
                    } else {
                        AppPreferences.setActiveSlot(activity, pkg, created)
                        host.onSlotsChanged(pkg)
                        refresh()
                    }
                }
            }
            createRow.addView(btnNew)
            createRow.addView(btnDup)
            container.addView(createRow)

            val ioRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_af_btn)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    activity.dp(36)
                ).apply { topMargin = activity.dp(8) }
            }
            val btnImport = AppCompatButton(activity).apply {
                setText(R.string.import_setting)
                isAllCaps = false
                setTextColor(textSecondary)
                textSize = 12f
                typeface = mediumType
                stateListAnimator = null
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    dlg.dismiss()
                    host.onRequestImport(pkg)
                }
            }
            val ioDivider = View(activity).apply {
                setBackgroundColor(strokeColor)
                layoutParams = LinearLayout.LayoutParams(activity.dp(1), activity.dp(20))
            }
            val btnExport = AppCompatButton(activity).apply {
                setText(R.string.export_setting)
                isAllCaps = false
                setTextColor(textSecondary)
                textSize = 12f
                typeface = mediumType
                stateListAnimator = null
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    dlg.dismiss()
                    showExportMappingsDialog(activity, pkg, host)
                }
            }
            ioRow.addView(btnImport)
            ioRow.addView(ioDivider)
            ioRow.addView(btnExport)
            container.addView(ioRow)
        }
        refresh()
        dlg.show()
    }

    fun showExportMappingsDialog(activity: AppCompatActivity, pkg: String, host: Host) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_export_mappings, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val list = v.findViewById<LinearLayout>(R.id.exportMappingList)
        v.findViewById<TextView>(R.id.exportMappingTitle).setText(R.string.select_mappings_to_export)
        val count = AppPreferences.getSlotCount(activity, pkg)
        val selected = mutableSetOf<Int>()
        for (slot in 1..count) {
            selected.add(slot)
            val row = activity.layoutInflater.inflate(R.layout.item_export_mapping, list, false)
            val name = row.findViewById<TextView>(R.id.exportMappingName)
            val checkBox = row.findViewById<View>(R.id.exportMappingCheckBox)
            val check = row.findViewById<ImageView>(R.id.exportMappingCheck)
            name.text = AppPreferences.getSlotName(activity, pkg, slot)
            fun syncCheck() {
                val isChecked = selected.contains(slot)
                checkBox.isSelected = isChecked
                check.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
            syncCheck()
            row.setOnClickListener {
                if (selected.contains(slot)) selected.remove(slot) else selected.add(slot)
                syncCheck()
            }
            list.addView(row)
        }
        v.findViewById<View>(R.id.exportMappingCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.exportMappingConfirm).setOnClickListener {
            if (selected.isEmpty()) {
                Toast.makeText(activity, R.string.select_at_least_one_mapping, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.dismiss()
            host.onRequestExport(pkg, selected.sorted())
        }
        dialog.show()
    }

    fun showImportSelectionDialog(
        activity: AppCompatActivity,
        pkg: String,
        rootJson: JSONObject,
        slots: List<Pair<Int, JSONObject>>,
        host: Host
    ) {
        if (slots.isEmpty()) {
            Toast.makeText(activity, R.string.import_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val v = activity.layoutInflater.inflate(R.layout.dialog_export_mappings, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val list = v.findViewById<LinearLayout>(R.id.exportMappingList)
        v.findViewById<TextView>(R.id.exportMappingTitle).setText(R.string.select_mappings_to_import)
        v.findViewById<Button>(R.id.exportMappingConfirm).setText(R.string.import_setting)
        val selected = mutableSetOf<Int>()
        slots.forEachIndexed { idx, (_, obj) ->
            selected.add(idx)
            val row = activity.layoutInflater.inflate(R.layout.item_export_mapping, list, false)
            val slotName = obj.optString("slot_name", "").trim().ifEmpty { "mapping" }.take(16)
            row.findViewById<TextView>(R.id.exportMappingName).text = "${idx + 1}. $slotName"
            val checkBox = row.findViewById<View>(R.id.exportMappingCheckBox)
            val check = row.findViewById<ImageView>(R.id.exportMappingCheck)
            fun syncCheck() {
                val isChecked = selected.contains(idx)
                checkBox.isSelected = isChecked
                check.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
            syncCheck()
            row.setOnClickListener {
                if (selected.contains(idx)) selected.remove(idx) else selected.add(idx)
                syncCheck()
            }
            list.addView(row)
        }
        v.findViewById<View>(R.id.exportMappingCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.exportMappingConfirm).setOnClickListener {
            if (selected.isEmpty()) {
                Toast.makeText(activity, R.string.select_at_least_one_mapping, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val existingCount = if (AppPreferences.hasAnySlotData(activity, pkg)) AppPreferences.getSlotCount(activity, pkg) else 0
            if (existingCount + selected.size > AppPreferences.MAX_MAPPING_SLOTS) {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS),
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            AppPreferences.importSettingsFromJson(activity, pkg, rootJson)
            var count = existingCount
            var firstImportedSlot = 0
            selected.sorted().forEach { idx ->
                val obj = slots[idx].second
                count++
                AppPreferences.importSlotFromJson(activity, pkg, obj, count)
                if (firstImportedSlot == 0) firstImportedSlot = count
            }
            AppPreferences.setSlotCount(activity, pkg, count)
            if (existingCount == 0 && firstImportedSlot > 0) {
                AppPreferences.setActiveSlot(activity, pkg, firstImportedSlot)
            }
            host.onSlotsChanged(pkg)
            Toast.makeText(activity, R.string.import_done, Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }
}

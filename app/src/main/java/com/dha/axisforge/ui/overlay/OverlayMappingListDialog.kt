package com.dha.axisforge.ui.overlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dha.axisforge.R
import com.dha.axisforge.engine.EvdevKeyMapper
import com.dha.axisforge.model.AppPreferences

object OverlayMappingListDialog {

    interface Host {
        val targetPackage: String
        val activeSlot: Int
        fun showManagedDialog(dlg: AlertDialog)
        fun dismissActiveDialog()
        fun showKeyCaptureDialog(
            title: String,
            allowLeftClick: Boolean,
            onClear: (() -> Unit)?,
            onCaptured: (String) -> Unit
        )
        fun switchSlot(slot: Int)
        fun pushProfileToEngine()
        fun onActiveSlotRenamed()
        fun onSlotDeleted(slot: Int)
        fun showOverlayToast(message: String)
    }

    fun show(ctx: Context, loc: Context, palette: OverlayThemePalette, host: Host) {
        val appCtx = ctx.applicationContext
        val mediumType = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val dp = palette::dp

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.makeCardBg(palette.bgSurface, 0, palette.strokeSubtle, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val dlg = AlertDialog.Builder(ctx).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44)
            )
        }
        header.addView(TextView(ctx).apply {
            text = loc.getString(R.string.menu_switch_mapping)
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_af_close)
            setColorFilter(palette.textMuted)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = loc.getString(R.string.close)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)
        root.addView(
            View(ctx).apply {
                setBackgroundColor(palette.strokeSubtle)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply { bottomMargin = dp(12) }
            }
        )

        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val layout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val pkg = host.targetPackage
        val count = AppPreferences.getSlotCount(appCtx, pkg)
        for (slot in 1..count) {
            val slotName = AppPreferences.getSlotName(appCtx, pkg, slot)
            val isActive = (slot == host.activeSlot)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val selectBtn = palette.makePillButton(
                ctx,
                "$slot. $slotName",
                if (isActive) 0x26D9923B.toInt() else palette.bgElevated,
                heightDp = 44,
                radiusDp = 0,
                strokeColor = if (isActive) palette.accentForge else palette.strokeSubtle
            ) {
                host.dismissActiveDialog()
                host.switchSlot(slot)
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(if (isActive) palette.textPrimary else palette.textMuted)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            }
            row.addView(selectBtn)

            val slotHotkey = AppPreferences.getSlotSwitchKey(appCtx, pkg, slot)
            val hasHotkey = slotHotkey.isNotEmpty()
            val hotkeyBtn = TextView(ctx).apply {
                text = if (hasHotkey) {
                    EvdevKeyMapper.toShortLabel(slotHotkey)
                } else {
                    loc.getString(R.string.mapping_hotkey_unset)
                }
                textSize = 12f
                typeface = Typeface.MONOSPACE
                fontFeatureSettings = "tnum"
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (hasHotkey) palette.accentPrimary else palette.textMuted)
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                setPadding(dp(8), 0, dp(8), 0)
                minWidth = dp(56)
                contentDescription = loc.getString(R.string.mapping_hotkey_title, slotName)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(44)
                ).apply { leftMargin = dp(8) }
                setOnClickListener {
                    val onClearAction: (() -> Unit)? = if (hasHotkey) {
                        {
                            AppPreferences.setSlotSwitchKey(appCtx, pkg, slot, "")
                            host.pushProfileToEngine()
                            host.showOverlayToast(loc.getString(R.string.mapping_hotkey_cleared, slotName))
                            show(ctx, loc, palette, host)
                        }
                    } else null
                    host.showKeyCaptureDialog(
                        title = loc.getString(R.string.mapping_hotkey_title, slotName),
                        allowLeftClick = false,
                        onClear = onClearAction
                    ) { newKey ->
                        AppPreferences.setSlotSwitchKey(appCtx, pkg, slot, newKey)
                        host.pushProfileToEngine()
                        show(ctx, loc, palette, host)
                    }
                }
                setOnLongClickListener {
                    if (hasHotkey) {
                        AppPreferences.setSlotSwitchKey(appCtx, pkg, slot, "")
                        host.pushProfileToEngine()
                        host.showOverlayToast(loc.getString(R.string.mapping_hotkey_cleared, slotName))
                        show(ctx, loc, palette, host)
                    }
                    true
                }
            }
            row.addView(hotkeyBtn)

            val renameBtn = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_af_edit)
                setColorFilter(palette.textMuted)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = palette.makeCardBg(palette.bgElevated, 0, palette.strokeSubtle, 1)
                contentDescription = loc.getString(R.string.mapping_rename)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) }
                setOnClickListener {
                    val input = palette.makeStyledInput(ctx, slotName, loc.getString(R.string.mapping_name_hint)).apply {
                        maxLines = 1
                        isSingleLine = true
                    }
                    val container = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(4))
                        addView(input)
                    }
                    val renameDlg = AlertDialog.Builder(ctx)
                        .setTitle(loc.getString(R.string.mapping_rename))
                        .setView(container)
                        .setPositiveButton(loc.getString(R.string.save)) { _, _ ->
                            val newName = input.text.toString().trim()
                            if (newName.isNotEmpty()) {
                                AppPreferences.setSlotName(appCtx, pkg, slot, newName)
                                if (slot == host.activeSlot) host.onActiveSlotRenamed()
                                host.showOverlayToast(loc.getString(R.string.mapping_renamed, newName))
                            }
                            show(ctx, loc, palette, host)
                        }
                        .setNegativeButton(loc.getString(R.string.cancel)) { _, _ ->
                            show(ctx, loc, palette, host)
                        }
                        .create()
                    host.showManagedDialog(renameDlg)
                }
            }
            row.addView(renameBtn)

            if (count > 1) {
                val deleteBtn = ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_af_trash)
                    setColorFilter(palette.accentDanger)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = palette.makeCardBg(0x1FD95C48.toInt(), 0, 0x4DD95C48.toInt(), 1)
                    contentDescription = loc.getString(R.string.remove)
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) }
                    setOnClickListener {
                        val confirmDlg = AlertDialog.Builder(ctx)
                            .setTitle(loc.getString(R.string.remove))
                            .setMessage(loc.getString(R.string.mapping_delete_confirm, slotName))
                            .setPositiveButton(loc.getString(R.string.remove)) { _, _ ->
                                AppPreferences.deleteSlot(appCtx, pkg, slot)
                                host.onSlotDeleted(slot)
                                host.showOverlayToast(loc.getString(R.string.mapping_deleted, slotName))
                                show(ctx, loc, palette, host)
                            }
                            .setNegativeButton(loc.getString(R.string.cancel)) { _, _ ->
                                show(ctx, loc, palette, host)
                            }
                            .create()
                        host.showManagedDialog(confirmDlg)
                    }
                }
                row.addView(deleteBtn)
            }
            layout.addView(row)
        }

        if (count < AppPreferences.MAX_MAPPING_SLOTS) {
            layout.addView(
                View(ctx).apply {
                    setBackgroundColor(palette.strokeSubtle)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(1)
                    ).apply { topMargin = dp(4); bottomMargin = dp(12) }
                }
            )
            val actionRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val addBtn = palette.makePillButton(
                ctx,
                loc.getString(R.string.mapping_new),
                palette.accentPrimary,
                heightDp = 40,
                radiusDp = 0
            ) {
                val newSlot = AppPreferences.createSlot(appCtx, pkg)
                if (newSlot != null) {
                    host.switchSlot(newSlot)
                    show(ctx, loc, palette, host)
                } else {
                    host.showOverlayToast(loc.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS))
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) }
            }
            val dupBtn = palette.makePillButton(
                ctx,
                loc.getString(R.string.mapping_duplicate),
                palette.bgElevated,
                heightDp = 40,
                radiusDp = 0
            ) {
                val dupSlot = AppPreferences.duplicateSlot(appCtx, pkg, host.activeSlot)
                if (dupSlot == null) {
                    host.showOverlayToast(loc.getString(R.string.mapping_limit, AppPreferences.MAX_MAPPING_SLOTS))
                } else {
                    host.switchSlot(dupSlot)
                    val dupName = AppPreferences.getSlotName(appCtx, pkg, dupSlot)
                    host.showOverlayToast(loc.getString(R.string.mapping_duplicated, dupName))
                    show(ctx, loc, palette, host)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(4) }
            }
            actionRow.addView(addBtn)
            actionRow.addView(dupBtn)
            layout.addView(actionRow)
        }
        scroll.addView(layout)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        host.showManagedDialog(dlg)
    }
}

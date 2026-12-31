package com.dha.axisforge.ui.main

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.dha.axisforge.R
import com.dha.axisforge.model.AppPreferences
import com.dha.axisforge.model.GameEntry
import com.dha.axisforge.service.ShizukuServiceManager
import com.dha.axisforge.ui.widget.dp

object MainPermissionsDialogs {

    const val REQUEST_NOTIFICATIONS = 2001
    private const val SHIZUKU_PLAY_URL = "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api"
    private var gameSpaceNoticeShownThisSession = false
    private val GAME_SPACE_PACKAGES = listOf(
        "com.coloros.gamespace" to "Game Space",
        "com.oplus.games" to "Games",
        "com.oneplus.gamespace" to "Game Space",
        "com.heytap.games" to "Games",
        "com.vivo.gamecube" to "Ultra Game Mode",
        "com.iqoo.gamecube" to "Ultra Game Mode",
        "com.samsung.android.game.gametools" to "Game Booster",
        "com.samsung.android.game.gamehome" to "Gaming Hub",
        "com.asus.gamewidget" to "Game Genie",
        "com.asus.rog.armourycrate" to "Armoury Crate",
        "cn.nubia.gamelauncher" to "Game Space",
        "com.blackshark.gamespace" to "Shark Space",
        "com.lenovo.legion.gamespace" to "Legion Realm",
        "com.huawei.gameassistant" to "AppAssistant",
        "com.hihonor.gameassistant" to "Game Manager"
    )

    fun detectInstalledGameSpace(activity: AppCompatActivity): String? {
        val pm = activity.packageManager
        for ((pkg, fallbackName) in GAME_SPACE_PACKAGES) {
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            if (appInfo != null) {
                val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                    .getOrNull()?.takeIf { it.isNotBlank() }
                return label ?: fallbackName
            }
        }
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        if (brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")) {
            val hasMiuiSec = runCatching { pm.getApplicationInfo("com.miui.securitycenter", 0) }.isSuccess
            if (hasMiuiSec) return "Game Turbo"
        }
        return null
    }

    fun maybeShowGameSpaceNotice(activity: AppCompatActivity) {
        if (gameSpaceNoticeShownThisSession || AppPreferences.isGameSpaceNoticeDismissed(activity)) return
        val gameSpaceName = detectInstalledGameSpace(activity) ?: return
        gameSpaceNoticeShownThisSession = true
        activity.window.decorView.post {
            if (!activity.isFinishing && !activity.isDestroyed) {
                showGameSpaceNoticeDialog(activity, gameSpaceName)
            }
        }
    }

    fun showGameSpaceNoticeDialog(activity: AppCompatActivity, gameSpaceName: String) {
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
        val titleTv = TextView(activity).apply {
            text = activity.getString(R.string.gamespace_notice_title)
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

        val messageTv = TextView(activity).apply {
            text = activity.getString(R.string.gamespace_notice_message, gameSpaceName)
            setTextColor(ContextCompat.getColor(activity, R.color.af_text_secondary))
            textSize = 14f
            setLineSpacing(activity.dp(4).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dp(16) }
        }

        val actionsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val dontShowBtn = AppCompatButton(activity).apply {
            text = activity.getString(R.string.gamespace_notice_dont_show)
            isAllCaps = false
            textSize = 13f
            typeface = mediumType
            setTextColor(ContextCompat.getColor(activity, R.color.af_text))
            setBackgroundResource(R.drawable.bg_af_btn)
            stateListAnimator = null
            setPadding(activity.dp(12), 0, activity.dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f).apply {
                marginEnd = activity.dp(8)
            }
        }
        val okBtn = AppCompatButton(activity).apply {
            text = activity.getString(R.string.gamespace_notice_ok)
            isAllCaps = false
            textSize = 13f
            typeface = mediumType
            setTextColor(ContextCompat.getColor(activity, R.color.vdm_on_accent))
            setBackgroundResource(R.drawable.bg_af_btn_primary)
            stateListAnimator = null
            setPadding(activity.dp(12), 0, activity.dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(0, activity.dp(40), 1f)
        }
        actionsRow.addView(dontShowBtn)
        actionsRow.addView(okBtn)

        root.addView(header)
        root.addView(messageTv)
        root.addView(actionsRow)

        val dlg = AlertDialog.Builder(activity)
            .setView(root)
            .setCancelable(true)
            .create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }
        okBtn.setOnClickListener { dlg.dismiss() }
        dontShowBtn.setOnClickListener {
            AppPreferences.setGameSpaceNoticeDismissed(activity, true)
            dlg.dismiss()
        }
        dlg.show()
    }

    fun showPermissionsDialog(
        activity: AppCompatActivity,
        onUpdatePermissionUi: () -> Unit,
        onOpenUrl: (String) -> Unit
    ) {
        val textPrimary = ContextCompat.getColor(activity, R.color.af_text)
        val textSecondary = ContextCompat.getColor(activity, R.color.af_text_secondary)
        val textMuted = ContextCompat.getColor(activity, R.color.af_text_muted)
        val accentColor = ContextCompat.getColor(activity, R.color.af_accent)
        val strokeColor = ContextCompat.getColor(activity, R.color.af_stroke)
        val surfaceColor = ContextCompat.getColor(activity, R.color.af_surface)
        val okColor = ContextCompat.getColor(activity, R.color.af_ok)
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
            text = activity.getString(R.string.permission_label)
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

        val dlg = AlertDialog.Builder(activity).setView(root).create()
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        closeBtn.setOnClickListener { dlg.dismiss() }

        val pkgName = activity.packageName
        val hasOverlay = Settings.canDrawOverlays(activity)
        val hasNotif = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(activity, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val hasBattery = (activity.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(pkgName)
        val currentMode = AppPreferences.getPrivilegedMode(activity)
        val hasRoot = ShizukuServiceManager.isRootGranted()
        val hasShizuku = ShizukuServiceManager.hasShizukuPermission()
        val hasPrivileged = ShizukuServiceManager.hasPermission(activity)

        fun addPermRow(labelText: String, granted: Boolean, onClick: () -> Unit) {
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
                ).apply { bottomMargin = activity.dp(8) }
                setOnClickListener {
                    dlg.dismiss()
                    onClick()
                }
            }
            row.addView(TextView(activity).apply {
                text = labelText
                setTextColor(textPrimary)
                textSize = 14f
                typeface = mediumType
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(activity).apply {
                text = if (granted) "✓" else "!"
                setTextColor(if (granted) okColor else dangerColor)
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                setBackgroundResource(if (granted) R.drawable.bg_pill_ok else R.drawable.bg_pill_danger)
                layoutParams = LinearLayout.LayoutParams(activity.dp(28), activity.dp(24))
            })
            root.addView(row)
        }

        addPermRow(activity.getString(R.string.permission_overlay), hasOverlay) {
            if (!hasOverlay) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkgName")))
            }
        }
        addPermRow(activity.getString(R.string.permission_notification), hasNotif) {
            if (!hasNotif && Build.VERSION.SDK_INT >= 33) {
                ActivityCompat.requestPermissions(activity, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            }
        }
        addPermRow(activity.getString(R.string.permission_battery), hasBattery) {
            if (!hasBattery) {
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkgName")))
                }
            }
        }

        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.privileged_mode_label)
            setTextColor(textMuted)
            textSize = 12f
            typeface = mediumType
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = activity.dp(4)
                bottomMargin = activity.dp(4)
            }
        })

        val segStrip = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(surfaceColor)
                setStroke(activity.dp(1), strokeColor)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dp(36)
            ).apply { bottomMargin = activity.dp(8) }
        }

        val modeItems = listOf(
            AppPreferences.PRIVILEGED_MODE_AUTO to R.string.privileged_mode_auto,
            AppPreferences.PRIVILEGED_MODE_ROOT to R.string.privileged_mode_root,
            AppPreferences.PRIVILEGED_MODE_SHIZUKU to R.string.privileged_mode_shizuku
        )
        modeItems.forEachIndexed { idx, (mode, labelRes) ->
            if (idx > 0) {
                segStrip.addView(View(activity).apply {
                    setBackgroundColor(strokeColor)
                    layoutParams = LinearLayout.LayoutParams(activity.dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
                })
            }
            val selected = currentMode == mode
            val segBtn = TextView(activity).apply {
                text = activity.getString(labelRes)
                textSize = 12f
                typeface = mediumType
                gravity = Gravity.CENTER
                setTextColor(if (selected) accentColor else textSecondary)
                if (selected) {
                    setBackgroundResource(R.drawable.bg_af_slot_active)
                }
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    if (currentMode != mode) {
                        ShizukuServiceManager.switchMode(activity, mode)
                        dlg.dismiss()
                        onUpdatePermissionUi()
                        showPermissionsDialog(activity, onUpdatePermissionUi, onOpenUrl)
                    }
                }
            }
            segStrip.addView(segBtn)
        }
        root.addView(segStrip)

        val privLabel = when (currentMode) {
            AppPreferences.PRIVILEGED_MODE_ROOT -> activity.getString(R.string.permission_root_label)
            AppPreferences.PRIVILEGED_MODE_SHIZUKU -> activity.getString(R.string.shizuku)
            else -> when {
                hasRoot -> activity.getString(R.string.permission_root_active)
                hasShizuku -> activity.getString(R.string.shizuku)
                else -> activity.getString(R.string.permission_auto_label)
            }
        }
        addPermRow(privLabel, hasPrivileged) {
            triggerPrivilegedFlow(activity, currentMode, onUpdatePermissionUi, onOpenUrl)
        }
        dlg.show()
    }

    fun showMissingPermissionsDialog(
        activity: AppCompatActivity,
        entry: GameEntry,
        onUpdatePermissionUi: () -> Unit,
        onOpenUrl: (String) -> Unit,
        onLaunchAllowed: (GameEntry) -> Unit
    ) {
        val v = activity.layoutInflater.inflate(R.layout.dialog_missing_permissions, null)
        val dialog = AlertDialog.Builder(activity).setView(v).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val container = v.findViewById<LinearLayout>(R.id.missingPermContainer)
        val miuiBox = v.findViewById<View>(R.id.miuiWarningBox)
        if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
            Build.MANUFACTURER.equals("Redmi", ignoreCase = true) ||
            Build.MANUFACTURER.equals("POCO", ignoreCase = true)
        ) {
            miuiBox.visibility = View.VISIBLE
        }
        fun addRow(name: String, desc: String, granted: Boolean, onClick: () -> Unit) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
                gravity = Gravity.CENTER_VERTICAL
            }
            val info = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(activity).apply {
                text = name
                setTextColor(ContextCompat.getColor(activity, R.color.vdm_text))
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
            })
            info.addView(TextView(activity).apply {
                text = desc
                setTextColor(ContextCompat.getColor(activity, R.color.vdm_text_dim))
                textSize = 12f
            })
            val btn = Button(activity).apply {
                text = activity.getString(if (granted) R.string.permission_status_granted else R.string.permission_grant_action)
                setBackgroundResource(if (granted) R.drawable.bg_pill_ok else R.drawable.bg_pill_accent)
                setTextColor(ContextCompat.getColor(activity, R.color.vdm_on_accent))
                isEnabled = !granted
                setOnClickListener { onClick() }
            }
            row.addView(info)
            row.addView(btn)
            container.addView(row)
        }
        addRow(activity.getString(R.string.permission_overlay), activity.getString(R.string.permission_overlay_desc), Settings.canDrawOverlays(activity)) {
            if (!Settings.canDrawOverlays(activity)) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")))
            }
            dialog.dismiss()
        }
        val privMode = AppPreferences.getPrivilegedMode(activity)
        val privTitle = when (privMode) {
            AppPreferences.PRIVILEGED_MODE_ROOT -> activity.getString(R.string.permission_root_label)
            AppPreferences.PRIVILEGED_MODE_SHIZUKU -> activity.getString(R.string.shizuku)
            else -> activity.getString(R.string.permission_auto_label)
        }
        val privDesc = when (privMode) {
            AppPreferences.PRIVILEGED_MODE_ROOT -> activity.getString(R.string.permission_root_desc)
            else -> activity.getString(R.string.permission_shizuku_desc)
        }
        addRow(privTitle, privDesc, ShizukuServiceManager.hasPermission(activity)) {
            triggerPrivilegedFlow(activity, privMode, onUpdatePermissionUi, onOpenUrl)
            dialog.dismiss()
        }
        v.findViewById<View>(R.id.btnDismissMissingPerm).setOnClickListener { dialog.dismiss() }
        v.findViewById<View>(R.id.btnLaunchMissingPerm).setOnClickListener {
            dialog.dismiss()
            if (Settings.canDrawOverlays(activity) && ShizukuServiceManager.hasPermission(activity)) {
                onLaunchAllowed(entry)
            } else {
                Toast.makeText(activity, R.string.permission_need_required_toast, Toast.LENGTH_SHORT).show()
            }
        }
        dialog.show()
    }

    private fun triggerPrivilegedFlow(
        activity: AppCompatActivity,
        mode: String,
        onUpdatePermissionUi: () -> Unit,
        onOpenUrl: (String) -> Unit
    ) {
        when (mode) {
            AppPreferences.PRIVILEGED_MODE_ROOT -> {
                ShizukuServiceManager.requestRootPermission(activity) { granted ->
                    activity.runOnUiThread {
                        onUpdatePermissionUi()
                        if (!granted) {
                            Toast.makeText(activity, R.string.permission_root_denied, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            AppPreferences.PRIVILEGED_MODE_SHIZUKU -> runShizukuFlow(activity, onOpenUrl)
            else -> {
                ShizukuServiceManager.requestRootPermission(activity) { granted ->
                    activity.runOnUiThread {
                        onUpdatePermissionUi()
                        if (!granted) {
                            runShizukuFlow(activity, onOpenUrl)
                        }
                    }
                }
            }
        }
    }

    private fun runShizukuFlow(activity: AppCompatActivity, onOpenUrl: (String) -> Unit) {
        when {
            !ShizukuServiceManager.isShizukuInstalled(activity) -> {
                AlertDialog.Builder(activity)
                    .setTitle(R.string.shizuku_not_installed)
                    .setMessage(R.string.shizuku_install_message)
                    .setPositiveButton(R.string.ok) { _, _ -> onOpenUrl(SHIZUKU_PLAY_URL) }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            !ShizukuServiceManager.isShizukuRunning() -> {
                Toast.makeText(activity, R.string.permission_shizuku_not_running, Toast.LENGTH_LONG).show()
            }
            !ShizukuServiceManager.hasShizukuPermission() -> {
                ShizukuServiceManager.requestPermission()
            }
            else -> ShizukuServiceManager.bind(activity)
        }
    }
}

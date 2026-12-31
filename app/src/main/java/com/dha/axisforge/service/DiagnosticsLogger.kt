package com.dha.axisforge.service

import android.content.Context
import com.dha.axisforge.model.AppPreferences
import java.io.File

/**
 * Debug log manager matching nb.smali (support_debug.log with 128 KB rotation).
 */
object DiagnosticsLogger {
    private const val FILE_NAME = "support_debug.log"
    private const val MAX_BYTES = 131_072L

    fun append(context: Context, tag: String, message: String) {
        if (!AppPreferences.isDiagnosticsEnabled(context)) return
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            if (file.exists() && file.length() >= MAX_BYTES) {
                val content = file.readText()
                val mid = content.length / 2
                val nl = content.indexOf('\n', mid)
                file.writeText(if (nl >= 0) content.substring(nl + 1) else content.substring(mid))
            }
            file.appendText("${System.currentTimeMillis()} [$tag] $message\n")
        }
    }

    fun readFullReport(context: Context): String {
        val local = runCatching {
            val f = File(context.filesDir, FILE_NAME)
            if (f.exists()) f.readText() else "(no app logs)"
        }.getOrDefault("(failed to read app logs)")
        val remote = runCatching {
            ShizukuServiceManager.service?.supportDiagnosticsSnapshot ?: "(shizuku disconnected)"
        }.getOrDefault("(remote error)")
        return buildString {
            appendLine("=== AxisForge Diagnostics ===")
            appendLine("Time: ${System.currentTimeMillis()}")
            appendLine()
            appendLine("--- App Log (support_debug.log) ---")
            appendLine(local)
            appendLine()
            appendLine("--- Shizuku Engine Log ---")
            appendLine(remote)
        }
    }
}

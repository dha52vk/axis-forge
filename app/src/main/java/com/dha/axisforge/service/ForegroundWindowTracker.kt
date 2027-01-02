package com.dha.axisforge.service

import android.app.ActivityManager
import android.content.Context
import java.util.regex.Pattern

internal class ForegroundWindowTracker(
    private val serviceContextProvider: () -> Context?,
    private val executeShell: (String) -> String
) {
    companion object {
        private val IME_SHOWN_PATTERN = Pattern.compile(
            "(?:mInputShown|isInputViewShown)\\s*=\\s*true",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        )
        private val IME_VIS_PATTERN = Pattern.compile("mImeWindowVis\\s*=\\s*(0x[0-9a-fA-F]+|\\d+)")
        private val FG_COMPONENT_PATTERN = Pattern.compile("([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/")
    }

    fun getForegroundPackage(displayId: Int): String {
        // 1. Primary: ActivityManager.getRunningTasks (direct Binder call, zero shell fork overhead)
        val taskPkg = runCatching {
            val sysCtx = getSystemContext() ?: return@runCatching ""
            val am = sysCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            @Suppress("DEPRECATION")
            val tasks = am.getRunningTasks(if (displayId == 0) 1 else 20)
            tasks?.firstOrNull { task ->
                displayId == 0 || getTaskDisplayId(task) == displayId
            }?.topActivity?.packageName.orEmpty()
        }.getOrDefault("")
        if (taskPkg.isNotEmpty()) return taskPkg

        // 2. Fallback: dumpsys activity activities (topResumedActivity stays on the game even while overlay is shown)
        val actDump = executeShell("dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity|mResumedActivity'")
        if (actDump.isNotBlank() && !actDump.startsWith("ERROR:")) {
            val lines = actDump.lineSequence().toList()
            val ordered = lines.filter { it.contains("topResumedActivity") } +
                lines.filterNot { it.contains("topResumedActivity") }
            for (line in ordered) {
                val m = FG_COMPONENT_PATTERN.matcher(line)
                if (m.find()) {
                    val pkg = m.group(1).orEmpty()
                    if (pkg.isNotEmpty()) return pkg
                }
            }
        }

        // 3. Fallback: dumpsys window windows (mFocusedApp only — ignores overlay windows)
        val winDump = executeShell("dumpsys window windows | grep -E 'mFocusedApp'")
        if (winDump.isNotBlank() && !winDump.startsWith("ERROR:")) {
            for (line in winDump.lineSequence()) {
                val m = FG_COMPONENT_PATTERN.matcher(line)
                if (m.find()) {
                    val pkg = m.group(1).orEmpty()
                    if (pkg.isNotEmpty()) return pkg
                }
            }
        }
        return ""
    }

    fun getForegroundDisplayId(pkg: String?): Int {
        if (pkg.isNullOrBlank()) return -1
        return runCatching {
            val sysCtx = getSystemContext() ?: return -1
            val am = sysCtx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            @Suppress("DEPRECATION")
            val tasks = am.getRunningTasks(50) ?: return -1
            tasks.firstOrNull { it.topActivity?.packageName == pkg }?.let { getTaskDisplayId(it) } ?: -1
        }.getOrDefault(-1)
    }

    fun detectImeVisible(): Boolean {
        val out = executeShell("dumpsys input_method | grep -E 'mInputShown|isInputViewShown|mImeWindowVis'")
        if (out.isBlank() || out.startsWith("ERROR:")) return false
        if (IME_SHOWN_PATTERN.matcher(out).find()) return true
        val m = IME_VIS_PATTERN.matcher(out)
        while (m.find()) {
            val raw = m.group(1) ?: continue
            val vis = if (raw.startsWith("0x", ignoreCase = true)) {
                raw.substring(2).toIntOrNull(16) ?: 0
            } else {
                raw.toIntOrNull(10) ?: 0
            }
            if ((vis and 0x2) != 0) return true
        }
        return false
    }

    private fun getSystemContext(): Context? {
        serviceContextProvider()?.let { return it }
        return runCatching {
            val at = Class.forName("android.app.ActivityThread")
            val current = at.getMethod("currentActivityThread").invoke(null)
                ?: at.getMethod("systemMain").invoke(null)
            at.getMethod("getSystemContext").invoke(current) as? Context
        }.getOrNull()
    }

    private fun getTaskDisplayId(task: ActivityManager.RunningTaskInfo): Int = runCatching {
        val f = task.javaClass.getField("displayId")
        f.getInt(task)
    }.getOrDefault(0)
}

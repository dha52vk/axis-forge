package com.dha.axisforge.service

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/dha52vk/axis-forge/releases/latest"
    const val LATEST_RELEASE_WEB = "https://github.com/dha52vk/axis-forge/releases/latest"
    private const val PREFS_NAME = "axisforge_update"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val TIMEOUT_MS = 10_000

    data class ReleaseInfo(
        val tagName: String,
        val versionName: String,
        val htmlUrl: String,
        val apkUrl: String?,
        val notes: String
    )

    sealed class CheckResult {
        data class UpdateAvailable(val release: ReleaseInfo) : CheckResult()
        data class UpToDate(val latestTag: String) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    fun shouldAutoCheck(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK_MS, 0L)
        return nowMs - last >= CHECK_INTERVAL_MS
    }

    fun markChecked(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_CHECK_MS, nowMs)
            .apply()
    }

    fun checkLatest(currentVersion: String): CheckResult {
        val apiError = when (val res = fetchFromApi(currentVersion)) {
            is CheckResult.Error -> res.message
            else -> return res
        }
        Log.w(TAG, "GitHub API check failed ($apiError), trying redirect fallback")
        return when (val fallback = fetchFromRedirect(currentVersion)) {
            is CheckResult.Error -> {
                Log.w(TAG, "Redirect fallback failed (${fallback.message})")
                CheckResult.Error(apiError)
            }
            else -> fallback
        }
    }

    private fun fetchFromApi(currentVersion: String): CheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "AxisForge-Android")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return CheckResult.Error("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val release = parseReleaseJson(body) ?: return CheckResult.Error("Invalid release JSON")
            if (isNewerVersion(release.versionName, currentVersion)) {
                CheckResult.UpdateAvailable(release)
            } else {
                CheckResult.UpToDate(release.tagName)
            }
        } catch (t: Throwable) {
            CheckResult.Error("${t.javaClass.simpleName}: ${t.message ?: "network error"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchFromRedirect(currentVersion: String): CheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(LATEST_RELEASE_WEB).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "AxisForge-Android")
            }
            val location = conn.getHeaderField("Location").orEmpty()
            val release = parseReleaseFromRedirectUrl(location)
                ?: return CheckResult.Error("HTTP ${conn.responseCode}")
            if (isNewerVersion(release.versionName, currentVersion)) {
                CheckResult.UpdateAvailable(release)
            } else {
                CheckResult.UpToDate(release.tagName)
            }
        } catch (t: Throwable) {
            CheckResult.Error("${t.javaClass.simpleName}: ${t.message ?: "network error"}")
        } finally {
            conn?.disconnect()
        }
    }

    fun parseReleaseFromRedirectUrl(locationUrl: String): ReleaseInfo? {
        val marker = "/releases/tag/"
        val idx = locationUrl.indexOf(marker)
        if (idx < 0) return null
        val tag = locationUrl.substring(idx + marker.length)
            .substringBefore('?')
            .substringBefore('#')
            .trim()
        if (tag.isEmpty()) return null
        return ReleaseInfo(
            tagName = tag,
            versionName = tag.removePrefix("v").removePrefix("V").trim(),
            htmlUrl = locationUrl,
            apkUrl = null,
            notes = ""
        )
    }

    fun parseReleaseJson(jsonText: String): ReleaseInfo? = runCatching {
        val obj = JSONObject(jsonText)
        val tag = obj.optString("tag_name", "").trim()
        val htmlUrl = obj.optString("html_url", "").trim()
        if (tag.isEmpty() || htmlUrl.isEmpty()) return null
        val versionName = tag.removePrefix("v").removePrefix("V").trim()
        val notes = obj.optString("body", "").trim()
        val assets = obj.optJSONArray("assets")
        var apkUrl: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                    apkUrl = url
                    break
                }
            }
        }
        ReleaseInfo(
            tagName = tag,
            versionName = versionName,
            htmlUrl = htmlUrl,
            apkUrl = apkUrl,
            notes = notes
        )
    }.getOrNull()

    fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = parseVersionParts(remote)
        val cParts = parseVersionParts(current)
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split(".")
            .map { seg -> seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}

package com.dha.axisforge.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Domain preference facade for the saved game library, virtual cursor assets/library,
 * and floating overlay icon assets/library.
 */
object GameLibraryPrefs {

    fun loadGames(context: Context): MutableList<GameEntry> {
        val raw = AppPreferences.gamesPrefs(context).getString("list", "[]") ?: "[]"
        val result = mutableListOf<GameEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                when (val item = arr.opt(i)) {
                    is JSONObject -> {
                        val pkg = item.optString("packageName", item.optString("pkg", ""))
                        if (pkg.isNotEmpty()) {
                            result.add(GameEntry(pkg, item.optString("label", item.optString("name", pkg))))
                        }
                    }
                    is String -> if (item.isNotEmpty()) result.add(GameEntry(item, item))
                }
            }
        }
        return result
    }

    fun saveGames(context: Context, games: List<GameEntry>) {
        val arr = JSONArray()
        games.forEach {
            arr.put(JSONObject().apply {
                put("packageName", it.packageName)
                put("label", it.label)
            })
        }
        AppPreferences.gamesPrefs(context).edit().putString("list", arr.toString()).apply()
    }

    fun loadCursorLibrary(context: Context): MutableList<String> {
        val raw = AppPreferences.cursorPrefs(context).getString("cursor_library", "[]") ?: "[]"
        val set = LinkedHashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val p = arr.optString(i, "")
                if (p.isNotEmpty()) set.add(p)
            }
        }
        return set.toMutableList()
    }

    fun saveCursorLibrary(context: Context, paths: List<String>) {
        val arr = JSONArray()
        paths.distinct().forEach { arr.put(it) }
        AppPreferences.cursorPrefs(context).edit().putString("cursor_library", arr.toString()).apply()
    }

    fun getSelectedCursorSkin(context: Context): Int =
        AppPreferences.cursorPrefs(context).getInt("cursor_skin_index", 0)

    fun setSelectedCursorSkin(context: Context, index: Int) {
        AppPreferences.cursorPrefs(context).edit().putInt("cursor_skin_index", index).apply()
    }

    fun getSelectedCursorPath(context: Context): String? =
        AppPreferences.cursorPrefs(context).getString("cursor_machine_path", null)?.takeIf { it.isNotEmpty() }

    fun setSelectedCursorPath(context: Context, path: String?) {
        val ed = AppPreferences.cursorPrefs(context).edit()
        if (path.isNullOrEmpty()) ed.remove("cursor_machine_path")
        else ed.putString("cursor_machine_path", path)
        ed.apply()
    }

    fun getFloatIconSizeDp(context: Context): Int =
        AppPreferences.cursorPrefs(context).getInt("float_icon_size_dp", 44).coerceIn(28, 72)

    fun setFloatIconSizeDp(context: Context, sizeDp: Int) {
        AppPreferences.cursorPrefs(context).edit().putInt("float_icon_size_dp", sizeDp.coerceIn(28, 72)).apply()
    }

    fun getFloatIconOpacity(context: Context): Int =
        AppPreferences.cursorPrefs(context).getInt("float_icon_opacity", 100).coerceIn(20, 100)

    fun setFloatIconOpacity(context: Context, opacity: Int) {
        AppPreferences.cursorPrefs(context).edit().putInt("float_icon_opacity", opacity.coerceIn(20, 100)).apply()
    }

    fun getFloatIconPath(context: Context): String? =
        AppPreferences.cursorPrefs(context).getString("float_icon_path", null)?.takeIf { it.isNotEmpty() }

    fun setFloatIconPath(context: Context, path: String?) {
        val ed = AppPreferences.cursorPrefs(context).edit()
        if (path.isNullOrEmpty()) ed.remove("float_icon_path")
        else ed.putString("float_icon_path", path)
        ed.apply()
    }

    fun loadFloatIconLibrary(context: Context): MutableList<String> {
        val raw = AppPreferences.cursorPrefs(context).getString("float_icon_library", "[]") ?: "[]"
        val set = LinkedHashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val p = arr.optString(i, "")
                if (p.isNotEmpty()) set.add(p)
            }
        }
        return set.toMutableList()
    }

    fun saveFloatIconLibrary(context: Context, paths: List<String>) {
        val arr = JSONArray()
        paths.distinct().forEach { arr.put(it) }
        AppPreferences.cursorPrefs(context).edit().putString("float_icon_library", arr.toString()).apply()
    }
}

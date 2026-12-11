package com.pdfku.app.data

import android.content.Context
import com.pdfku.app.model.AppThemeMode
import com.pdfku.app.model.RecentFile
import org.json.JSONArray
import org.json.JSONObject

class RecentFilesRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getRecentFiles(): List<RecentFile> {
        val raw = prefs.getString(KEY_RECENT_FILES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        RecentFile(
                            uriString = obj.getString("uriString"),
                            displayName = obj.getString("displayName"),
                            lastPage = obj.optInt("lastPage", 0),
                            pageCount = obj.optInt("pageCount", 1),
                            lastOpenedAt = obj.optLong("lastOpenedAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.lastOpenedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getLastPageForUri(uriString: String): Int {
        return getRecentFiles().firstOrNull { it.uriString == uriString }?.lastPage ?: 0
    }

    fun upsertRecentFile(file: RecentFile) {
        val current = getRecentFiles().filterNot { it.uriString == file.uriString }.toMutableList()
        current.add(0, file)
        saveRecentFiles(current.take(MAX_RECENT))
    }

    fun updateLastPage(uriString: String, lastPage: Int, pageCount: Int) {
        val current = getRecentFiles().toMutableList()
        val idx = current.indexOfFirst { it.uriString == uriString }
        if (idx >= 0) {
            val existing = current[idx]
            current[idx] = existing.copy(
                lastPage = lastPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
                pageCount = pageCount,
                lastOpenedAt = System.currentTimeMillis()
            )
            saveRecentFiles(current)
        }
    }

    fun removeRecentFile(uriString: String) {
        val updated = getRecentFiles().filterNot { it.uriString == uriString }
        saveRecentFiles(updated)
    }

    fun getThemeMode(): AppThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
        return runCatching { AppThemeMode.valueOf(raw ?: AppThemeMode.SYSTEM.name) }
            .getOrDefault(AppThemeMode.SYSTEM)
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    private fun saveRecentFiles(list: List<RecentFile>) {
        val array = JSONArray()
        list.forEach { file ->
            array.put(
                JSONObject().apply {
                    put("uriString", file.uriString)
                    put("displayName", file.displayName)
                    put("lastPage", file.lastPage)
                    put("pageCount", file.pageCount)
                    put("lastOpenedAt", file.lastOpenedAt)
                }
            )
        }
        prefs.edit().putString(KEY_RECENT_FILES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "pdfku_prefs"
        private const val KEY_RECENT_FILES = "recent_files"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val MAX_RECENT = 25
    }
}


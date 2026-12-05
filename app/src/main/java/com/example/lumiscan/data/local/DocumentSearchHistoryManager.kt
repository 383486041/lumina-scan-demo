package com.example.lumiscan.data.local

import android.content.Context
import org.json.JSONArray

/**
 * 简单的文档搜索历史存储，基于 SharedPreferences 持久化最近的关键字。
 */
class DocumentSearchHistoryManager(context: Context) {

    private val preferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getHistory(): List<String> {
        val stored = preferences.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val jsonArray = JSONArray(stored)
            buildList {
                for (index in 0 until jsonArray.length()) {
                    val keyword = jsonArray.optString(index).trim()
                    if (keyword.isNotEmpty()) {
                        add(keyword)
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveKeyword(keyword: String) {
        val normalized = keyword.trim()
        if (normalized.isEmpty()) return

        val history = getHistory().toMutableList()
        history.remove(normalized)
        history.add(0, normalized)

        if (history.size > MAX_SIZE) {
            history.subList(MAX_SIZE, history.size).clear()
        }

        persist(history)
    }

    fun clearHistory() {
        preferences.edit().remove(KEY_HISTORY).apply()
    }

    private fun persist(history: List<String>) {
        val jsonArray = JSONArray()
        history.forEach { jsonArray.put(it) }
        preferences.edit().putString(KEY_HISTORY, jsonArray.toString()).apply()
    }

    companion object {
        private const val PREF_NAME = "document_search_history"
        private const val KEY_HISTORY = "history"
        private const val MAX_SIZE = 10
    }
}

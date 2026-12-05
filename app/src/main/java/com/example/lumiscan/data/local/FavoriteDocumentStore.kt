package com.example.lumiscan.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 收藏文档存储，负责在本地记录收藏的文档ID，并提供状态流给UI层使用
 */
class FavoriteDocumentStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    @Volatile
    private var activeKey: String = buildKey()

    private val _favoriteIds = MutableStateFlow(loadFavoritesForKey(activeKey))
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

    /**
     * 当前文档是否已收藏
     */
    fun isFavorite(documentId: String?): Boolean {
        if (documentId.isNullOrBlank()) return false
        ensureUserScope()
        return _favoriteIds.value.contains(documentId)
    }

    /**
     * 强制设置收藏状态
     */
    fun setFavorite(documentId: String, favorite: Boolean) {
        synchronized(lock) {
            ensureUserScopeLocked()
            val updated = _favoriteIds.value.toMutableSet()
            if (favorite) {
                updated.add(documentId)
            } else {
                updated.remove(documentId)
            }
            persistFavorites(updated)
        }
    }

    /**
     * 本地切换收藏状态（离线或本地文档场景）
     */
    fun toggleLocalFavorite(documentId: String): Boolean {
        synchronized(lock) {
            ensureUserScopeLocked()
            val updated = _favoriteIds.value.toMutableSet()
            val newState = if (updated.contains(documentId)) {
                updated.remove(documentId)
                false
            } else {
                updated.add(documentId)
                true
            }
            persistFavorites(updated)
            return newState
        }
    }

    /**
     * 当用户切换账号时，需要同步最新收藏集
     */
    private fun ensureUserScope() {
        if (activeKey != buildKey()) {
            synchronized(lock) {
                ensureUserScopeLocked()
            }
        }
    }

    private fun ensureUserScopeLocked() {
        val expectedKey = buildKey()
        if (activeKey != expectedKey) {
            activeKey = expectedKey
            _favoriteIds.value = loadFavoritesForKey(activeKey)
        }
    }

    private fun persistFavorites(ids: Set<String>) {
        prefs.edit().putStringSet(activeKey, ids.toSet()).apply()
        _favoriteIds.value = ids.toSet()
    }

    private fun loadFavoritesForKey(key: String): Set<String> {
        return prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
    }

    private fun buildKey(): String {
        val userId = SessionManager.getUserId(appContext)
        return if (userId > 0) {
            "${KEY_FAVORITES}_$userId"
        } else {
            "${KEY_FAVORITES}_guest"
        }
    }

    /**
     * 登出后重置为游客作用域，避免看到上一账号的收藏状态
     */
    fun resetForLogout() {
        synchronized(lock) {
            activeKey = buildKey()
            _favoriteIds.value = loadFavoritesForKey(activeKey)
        }
    }

    /**
     * 同步版本的登出重置，确保立即清空收藏状态
     */
    fun resetForLogoutSync() {
        synchronized(lock) {
            // 清空当前收藏状态
            _favoriteIds.value = emptySet()
            // 重置为游客作用域
            activeKey = "${KEY_FAVORITES}_guest"
            android.util.Log.d("FavoriteDocumentStore", "✅ 同步重置收藏状态完成")
        }
    }

    companion object {
        private const val PREFS_NAME = "favorite_documents"
        private const val KEY_FAVORITES = "favorite_ids"

        @Volatile
        private var instance: FavoriteDocumentStore? = null

        fun getInstance(context: Context): FavoriteDocumentStore {
            return instance ?: synchronized(this) {
                instance ?: FavoriteDocumentStore(context).also { instance = it }
            }
        }
    }
}

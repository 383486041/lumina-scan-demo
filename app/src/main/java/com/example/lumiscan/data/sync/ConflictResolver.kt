package com.example.lumiscan.data.sync

import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity

/**
 * 简单的冲突解决策略：以更新时间为准，若本地被标记为 dirty 则优先本地。
 */
class ConflictResolver {

    fun resolveDocument(local: DocumentEntity?, remote: DocumentEntity?): DocumentEntity? {
        if (local == null) return remote
        if (remote == null) return local

        // 本地有修改优先
        if (local.isDirty || local.syncStatus == "pending") {
            return local
        }

        // 否则取更新时间更新的版本
        val localUpdated = local.cloudUpdatedAt ?: local.updatedAt
        val remoteUpdated = remote.cloudUpdatedAt ?: remote.updatedAt
        return if (remoteUpdated > localUpdated) remote else local
    }

    fun resolvePages(local: List<PageEntity>, remote: List<PageEntity>): List<PageEntity> {
        if (remote.isEmpty()) return local
        if (local.isEmpty()) return remote

        val remoteMap = remote.associateBy { it.id }
        val merged = mutableListOf<PageEntity>()
        local.forEach { page ->
            val remotePage = remoteMap[page.id]
            merged += when {
                page.isDirty || page.syncStatus == "pending" -> page
                remotePage == null -> page
                else -> {
                    val localUpdated = page.cloudUpdatedAt ?: 0
                    val remoteUpdated = remotePage.cloudUpdatedAt ?: 0
                    if (remoteUpdated > localUpdated) remotePage else page
                }
            }
        }
        // 添加本地缺失的远程页面
        remote.forEach { remotePage ->
            if (merged.none { it.id == remotePage.id }) {
                merged += remotePage
            }
        }
        return merged.sortedBy { it.order }
    }
}

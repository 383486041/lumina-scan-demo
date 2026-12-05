package com.example.lumiscan.data.local

/**
 * 微信导入状态管理
 * 用于保存待导入的文件夹信息，以便在接收分享时判断是"导入到文件夹"还是"导入转换"
 *
 * 工作流程：
 * 1. 用户在 FolderDetailActivity 点击"微信导入"按钮
 * 2. 调用 setPendingFolder() 保存当前文件夹ID
 * 3. 显示 WechatImportGuideDialog 引导用户去微信分享
 * 4. 用户从微信分享文件到应用，系统启动 DocumentConvertActivity
 * 5. DocumentConvertActivity 检查 hasPendingFolder()
 * 6. 如果有待导入的文件夹，则导入到该文件夹；否则走正常转换流程
 * 7. 处理完成后调用 clearPendingFolder() 清除状态
 */
object WechatImportState {

    // 待导入的文件夹ID
    private var pendingFolderId: String? = null

    // 待导入的文件夹名称（用于显示）
    private var pendingFolderName: String? = null

    // 设置待导入的文件夹
    // 有效期为5分钟，超过后自动失效
    private var pendingTimestamp: Long = 0
    private const val PENDING_TIMEOUT_MS = 5 * 60 * 1000L // 5分钟

    /**
     * 设置待导入的文件夹
     * @param folderId 文件夹ID
     * @param folderName 文件夹名称
     */
    @Synchronized
    fun setPendingFolder(folderId: String?, folderName: String?) {
        pendingFolderId = folderId
        pendingFolderName = folderName
        pendingTimestamp = System.currentTimeMillis()
    }

    /**
     * 检查是否有待导入的文件夹
     */
    @Synchronized
    fun hasPendingFolder(): Boolean {
        // 检查是否超时
        if (System.currentTimeMillis() - pendingTimestamp > PENDING_TIMEOUT_MS) {
            clearPendingFolder()
            return false
        }
        return pendingFolderId != null
    }

    /**
     * 获取待导入的文件夹ID
     */
    @Synchronized
    fun getPendingFolderId(): String? {
        if (!hasPendingFolder()) return null
        return pendingFolderId
    }

    /**
     * 获取待导入的文件夹名称
     */
    @Synchronized
    fun getPendingFolderName(): String? {
        if (!hasPendingFolder()) return null
        return pendingFolderName
    }

    /**
     * 清除待导入的文件夹状态
     * 在成功导入或用户取消时调用
     */
    @Synchronized
    fun clearPendingFolder() {
        pendingFolderId = null
        pendingFolderName = null
        pendingTimestamp = 0
    }
}

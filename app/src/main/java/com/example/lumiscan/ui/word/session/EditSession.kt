package com.example.lumiscan.ui.word.session

/**
 * 编辑会话管理
 * 用于追踪当前正在编辑的块/单元格，防止编辑冲突
 */
class EditSession {
    private var _currentBlockId: String? = null
    val currentBlockId: String? get() = _currentBlockId

    private var _sessionId: Int = 0
    val sessionId: Int get() = _sessionId

    var currentText: String = ""
        private set

    /**
     * 开始编辑会话
     */
    fun begin(blockId: String) {
        _currentBlockId = blockId
        _sessionId++
        currentText = ""
    }

    /**
     * 结束编辑会话
     */
    fun end() {
        _currentBlockId = null
        _sessionId++
        currentText = ""
    }

    /**
     * 更新当前编辑的文本
     */
    fun updateText(text: String) {
        currentText = text
    }

    /**
     * 验证会话是否有效
     */
    fun isValid(sessionId: Int, blockId: String): Boolean {
        return this._sessionId == sessionId && this._currentBlockId == blockId
    }

    /**
     * 检查是否正在编辑指定的块
     */
    fun isEditing(blockId: String): Boolean {
        return _currentBlockId == blockId
    }

    /**
     * 检查是否有活动的编辑会话
     */
    val isActive: Boolean
        get() = _currentBlockId != null
}

package com.example.lumiscan.core.camera

/**
 * 相机模式枚举
 * 定义统一相机界面支持的所有扫描模式
 */
enum class CameraMode(val index: Int) {
    DOCUMENT_SCAN(0),      // 文档扫描
    ID_CARD_SCAN(1),       // 证件扫描
    QR_SCAN(2),            // 二维码扫描
    TEXT_EXTRACT(3),       // 文字提取
    EXAM_ERASE(4),         // 试卷擦除
    WATERMARK_REMOVE(5),   // 去除水印
    ID_PHOTO(6),           // 证件照
    PPT_SCAN(7),           // 拍PPT
    WHITEBOARD_SCAN(8),    // 拍白板
    HANDWRITING_SCAN(9);   // 拍手写板

    companion object {
        fun fromIndex(index: Int): CameraMode {
            return entries.find { it.index == index } ?: DOCUMENT_SCAN
        }
    }
}

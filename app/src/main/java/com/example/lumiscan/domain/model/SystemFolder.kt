package com.example.lumiscan.domain.model

import androidx.annotation.DrawableRes
import com.example.lumiscan.R

/**
 * 系统预设文件夹
 */
data class SystemFolder(
    val id: String,
    val name: String,
    val description: String,
    @DrawableRes val iconRes: Int,
    val iconTint: Int,
    val isSystem: Boolean = true,
    var documentCount: Int = 0
) {
    companion object {
        // 未分类文件夹 ID
        const val UNCATEGORIZED_ID = "uncategorized"

        /**
         * 获取所有系统预设文件夹
         */
        fun getSystemFolders(): List<SystemFolder> = listOf(
            SystemFolder(
                id = UNCATEGORIZED_ID,
                name = "未分类",
                description = "",
                iconRes = R.drawable.ic_folder,
                iconTint = 0xFF999999.toInt(),
                isSystem = false
            ),
            SystemFolder(
                id = "my_documents",
                name = "我的文档",
                description = "默认文件夹，存放未分类文档",
                iconRes = R.drawable.ic_folder,
                iconTint = 0xFF666666.toInt()
            ),
            SystemFolder(
                id = "contracts",
                name = "合同文件",
                description = "各类合同、协议文件",
                iconRes = R.drawable.ic_folder_contract,
                iconTint = 0xFF2196F3.toInt()
            ),
            SystemFolder(
                id = "invoices",
                name = "发票文件",
                description = "发票、票据、报销凭证",
                iconRes = R.drawable.ic_folder_invoice,
                iconTint = 0xFFFF5722.toInt()
            ),
            SystemFolder(
                id = "certificates",
                name = "证明文件",
                description = "各类证明、证书文件",
                iconRes = R.drawable.ic_folder_certificate,
                iconTint = 0xFF4CAF50.toInt()
            ),
            SystemFolder(
                id = "homework",
                name = "作业文件",
                description = "学习资料、课堂作业",
                iconRes = R.drawable.ic_folder_homework,
                iconTint = 0xFF009688.toInt()
            ),
            SystemFolder(
                id = "meetings",
                name = "会议记录",
                description = "会议纪要、讨论记录",
                iconRes = R.drawable.ic_folder_meeting,
                iconTint = 0xFF03A9F4.toInt()
            ),
            SystemFolder(
                id = "text_extract",
                name = "提取文字",
                description = "OCR 识别结果与文字类文档",
                iconRes = R.drawable.ic_folder,
                iconTint = 0xFF2196F3.toInt()
            )
        )
    }
}

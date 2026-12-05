package com.example.lumiscan.ui.word.util

/**
 * 页面大小预设
 */
data class WordPageSizePreset(
    val id: String,
    val displayName: String,
    val sizeMm: Pair<Int, Int>,  // width x height in mm
    val widthPt: Double,
    val heightPt: Double
) {
    val portraitWidthPt: Double get() = minOf(widthPt, heightPt)
    val portraitHeightPt: Double get() = maxOf(widthPt, heightPt)

    val landscapeWidthPt: Double get() = maxOf(widthPt, heightPt)
    val landscapeHeightPt: Double get() = minOf(widthPt, heightPt)

    companion object {
        /**
         * 毫米转点数
         */
        private fun ptFromMm(mm: Double): Double = mm * 72.0 / 25.4

        val A4 = WordPageSizePreset(
            id = "A4",
            displayName = "A4",
            sizeMm = 210 to 297,
            widthPt = ptFromMm(210.0),
            heightPt = ptFromMm(297.0)
        )

        val A3 = WordPageSizePreset(
            id = "A3",
            displayName = "A3",
            sizeMm = 297 to 420,
            widthPt = ptFromMm(297.0),
            heightPt = ptFromMm(420.0)
        )

        val K8 = WordPageSizePreset(
            id = "8K",
            displayName = "8K",
            sizeMm = 260 to 368,
            widthPt = ptFromMm(260.0),
            heightPt = ptFromMm(368.0)
        )

        val K16 = WordPageSizePreset(
            id = "16K",
            displayName = "16K",
            sizeMm = 184 to 260,
            widthPt = ptFromMm(184.0),
            heightPt = ptFromMm(260.0)
        )

        val Letter = WordPageSizePreset(
            id = "Letter",
            displayName = "Letter",
            sizeMm = 216 to 279,
            widthPt = ptFromMm(216.0),
            heightPt = ptFromMm(279.0)
        )

        val Legal = WordPageSizePreset(
            id = "Legal",
            displayName = "Legal",
            sizeMm = 216 to 356,
            widthPt = ptFromMm(216.0),
            heightPt = ptFromMm(356.0)
        )

        /**
         * 所有预设
         */
        val all = listOf(A4, A3, K8, K16, Letter, Legal)

        /**
         * 常用预设（显示在快捷选择中）
         */
        val common = listOf(A4, A3, K8, K16)

        /**
         * 根据 ID 获取预设
         */
        fun fromId(id: String): WordPageSizePreset? {
            return all.find { it.id.equals(id, ignoreCase = true) }
        }
    }
}

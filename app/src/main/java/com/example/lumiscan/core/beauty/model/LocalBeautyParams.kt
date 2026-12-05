package com.example.lumiscan.core.beauty.model

import android.graphics.Color

/**
 * 本地美颜参数模型
 */
data class LocalBeautyParams(
    // 预设风格（优先级最高，如设置则覆盖其他参数）
    val preset: BeautyPreset = BeautyPreset.NONE,

    // 基础美颜
    val smoothing: Int = 0,        // 磨皮 0-100
    val whitening: Int = 0,        // 美白 0-100

    // 妆容
    val lipstick: LipstickParams? = null,
    val blush: BlushParams? = null,
    val eyeshadow: EyeshadowParams? = null,
    val eyebrow: EyebrowParams? = null,
    val contour: ContourParams? = null
) {
    companion object {
        val DEFAULT = LocalBeautyParams()
    }
}

/**
 * 一键美化预设
 */
enum class BeautyPreset(
    val displayName: String,
    val smoothing: Int,
    val whitening: Int,
    val lipstickColor: Int?,
    val lipstickIntensity: Int,
    val blushColor: Int?,
    val blushIntensity: Int
) {
    NONE("原图", 0, 0, null, 0, null, 0),
    NATURAL("自然", 30, 20, 0xFFE8A0A0.toInt(), 30, 0xFFF5B8A0.toInt(), 20),
    EXQUISITE("精致", 60, 40, 0xFFC4877A.toInt(), 50, 0xFFF0A090.toInt(), 35),
    VITALITY("元气", 50, 50, 0xFFE8825A.toInt(), 55, 0xFFF5A878.toInt(), 40),
    CHILDLIKE("童真", 40, 30, 0xFFF5A8B0.toInt(), 25, 0xFFF8C0A8.toInt(), 30);

    fun toParams(): LocalBeautyParams {
        return LocalBeautyParams(
            preset = this,
            smoothing = smoothing,
            whitening = whitening,
            lipstick = if (lipstickColor != null) LipstickParams(lipstickColor, lipstickIntensity) else null,
            blush = if (blushColor != null) BlushParams(blushColor, blushIntensity) else null
        )
    }
}

/**
 * 口红参数
 */
data class LipstickParams(
    val color: Int,          // 颜色值（ARGB）
    val intensity: Int       // 强度 0-100
) {
    companion object {
        // 预定义口红颜色
        val COLOR_SOFT_PINK = 0xFFD4929A.toInt()      // 柔和粉
        val COLOR_CORAL = 0xFFE89080.toInt()           // 珊瑚色
        val COLOR_MILK_TEA = 0xFFC08878.toInt()        // 奶茶色
        val COLOR_BEAN_PASTE = 0xFFC07070.toInt()      // 豆沙粉
        val COLOR_VITALITY_ORANGE = 0xFFB86858.toInt() // 元气橘
        val COLOR_WATERMELON = 0xFFE85A5A.toInt()      // 西瓜红

        val PRESET_COLORS = listOf(
            LipstickColor("柔和粉", COLOR_SOFT_PINK),
            LipstickColor("珊瑚色", COLOR_CORAL),
            LipstickColor("奶茶色", COLOR_MILK_TEA),
            LipstickColor("豆沙粉", COLOR_BEAN_PASTE),
            LipstickColor("元气橘", COLOR_VITALITY_ORANGE),
            LipstickColor("西瓜红", COLOR_WATERMELON)
        )
    }
}

data class LipstickColor(
    val name: String,
    val color: Int
)

/**
 * 腮红参数
 */
data class BlushParams(
    val color: Int,          // 颜色值
    val intensity: Int       // 强度 0-100
) {
    companion object {
        // 预定义腮红颜色
        val COLOR_DAILY = 0xFFD4A098.toInt()         // 日常
        val COLOR_FIRST_LOVE = 0xFFE8A0B8.toInt()    // 初恋
        val COLOR_PEACH = 0xFFF5A080.toInt()          // 蜜桃
        val COLOR_BARBIE = 0xFFE878A0.toInt()         // 芭比

        val PRESET_COLORS = listOf(
            BlushColor("日常", COLOR_DAILY),
            BlushColor("初恋", COLOR_FIRST_LOVE),
            BlushColor("蜜桃", COLOR_PEACH),
            BlushColor("芭比", COLOR_BARBIE)
        )
    }
}

data class BlushColor(
    val name: String,
    val color: Int
)

/**
 * 眼影参数
 */
data class EyeshadowParams(
    val style: EyeshadowStyle,
    val intensity: Int       // 强度 0-100
)

/**
 * 眼影风格
 */
enum class EyeshadowStyle(
    val displayName: String,
    val primaryColor: Int,
    val secondaryColor: Int
) {
    ELEGANT_PINK("气质粉", 0xFFD4A0B0.toInt(), 0xFFF5D8E0.toInt()),
    MILK_TEA("奶茶色", 0xFFC0A088.toInt(), 0xFFE0D0C0.toInt()),
    PLUM_RED("梅子红", 0xFFA06878.toInt(), 0xFFD0A0B0.toInt()),
    VITALITY_ORANGE("元气橘", 0xFFD89870.toInt(), 0xFFF0C8A8.toInt())
}

/**
 * 眉毛参数
 */
data class EyebrowParams(
    val shape: EyebrowShape,
    val color: Int,
    val intensity: Int       // 强度 0-100
) {
    companion object {
        // 预定义眉毛样式
        val COLOR_WILD = 0xFF4A3728.toInt()          // 野生眉
        val COLOR_BROWN = 0xFF6B4423.toInt()         // 棕色
        val COLOR_BLACK = 0xFF333333.toInt()         // 黑色
        val COLOR_STRAIGHT = 0xFF5A5A5A.toInt()      // 平眉
        val COLOR_MALE = 0xFF3A3A3A.toInt()          // 男士眉

        val PRESET_COLORS = listOf(
            EyebrowColor("野生眉", COLOR_WILD),
            EyebrowColor("棕色", COLOR_BROWN),
            EyebrowColor("黑色", COLOR_BLACK),
            EyebrowColor("平眉", COLOR_STRAIGHT),
            EyebrowColor("男士眉", COLOR_MALE)
        )
    }
}

data class EyebrowColor(
    val name: String,
    val color: Int
)

/**
 * 眉形
 */
enum class EyebrowShape(val displayName: String) {
    NATURAL("自然眉"),
    STRAIGHT("平眉"),
    ARCHED("挑眉"),
    WILD("野生眉")
}

/**
 * 修容参数
 */
data class ContourParams(
    val style: ContourStyle,
    val intensity: Int       // 强度 0-100
)

/**
 * 修容风格
 */
enum class ContourStyle(
    val displayName: String,
    val primaryColor: Int
) {
    NATURAL("自然", 0xFFC8A890.toInt()),
    DEEP("深邃", 0xFF8A6850.toInt()),
    SMALL_FACE("小脸", 0xFFD4A898.toInt()),
    EXQUISITE("精致", 0xFFB89080.toInt())
}

package com.example.lumiscan.core.beauty.processor

import com.example.lumiscan.core.beauty.model.*

/**
 * 预设处理器
 * 管理一键美化预设参数
 */
class PresetProcessor {

    /**
     * 获取预设对应的美颜参数
     */
    fun getPresetParams(preset: BeautyPreset): LocalBeautyParams {
        return preset.toParams()
    }

    /**
     * 获取所有可用预设
     */
    fun getAllPresets(): List<BeautyPreset> {
        return BeautyPreset.values().toList()
    }

    /**
     * 获取预设的预览描述
     */
    fun getPresetDescription(preset: BeautyPreset): String {
        return when (preset) {
            BeautyPreset.NONE -> "保持原图效果"
            BeautyPreset.NATURAL -> "轻度磨皮美白，自然淡妆"
            BeautyPreset.EXQUISITE -> "精致妆容，适合正式场合"
            BeautyPreset.VITALITY -> "活力橘调，青春气息"
            BeautyPreset.CHILDLIKE -> "清新淡妆，童真可爱"
        }
    }

    /**
     * 预设数据类（用于UI展示）
     */
    data class PresetItem(
        val preset: BeautyPreset,
        val name: String,
        val description: String,
        val isSelected: Boolean = false
    )

    /**
     * 获取预设列表（用于UI）
     */
    fun getPresetItems(selectedPreset: BeautyPreset = BeautyPreset.NONE): List<PresetItem> {
        return BeautyPreset.values().map { preset ->
            PresetItem(
                preset = preset,
                name = preset.displayName,
                description = getPresetDescription(preset),
                isSelected = preset == selectedPreset
            )
        }
    }
}

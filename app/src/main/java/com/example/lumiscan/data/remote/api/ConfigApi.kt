package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.ConfigDto
import retrofit2.Response
import retrofit2.http.*

/**
 * 配置模块API接口
 * API v1.2 - 第13章节
 */
interface ConfigApi {

    /**
     * 获取模块配置
     * API: GET /app-config/:moduleName
     *
     * @param moduleName 功能模块标识（仅支持字母、数字、-、_、.）
     *                   例如：app_review, feature_flags, ad_config 等
     *
     * 返回该模块下所有已启用(status = 1)的配置项，每个配置项包含：
     * - configKey: 配置键名
     * - configValue: 配置值（支持 JSON 字符串，服务端会尝试自动解析）
     * - version: 配置版本
     * - description: 配置描述
     * - updatedAt: 更新时间
     *
     * 若未找到启用的配置，接口返回 404
     */
    @GET("app-config/{moduleName}")
    suspend fun getModuleConfig(
        @Path("moduleName") moduleName: String
    ): Response<ApiResponse<ConfigDto.ModuleConfigResponse>>
}

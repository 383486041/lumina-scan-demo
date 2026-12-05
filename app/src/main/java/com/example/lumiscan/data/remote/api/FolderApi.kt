package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.*
import retrofit2.Response
import retrofit2.http.*

/**
 * 文件夹管理API接口
 */
interface FolderApi {

    /**
     * 获取文件夹列表
     * @param parentId 父文件夹ID（可选，不传则获取根目录）
     */
    @GET("folders")
    suspend fun getFolders(
        @Header("Authorization") authorization: String,
        @Query("parentId") parentId: Long? = null
    ): Response<ApiResponse<FolderListResponse>>

    /**
     * 创建文件夹
     */
    @POST("folders")
    suspend fun createFolder(
        @Header("Authorization") authorization: String,
        @Body request: CreateFolderRequest
    ): Response<ApiResponse<CreateFolderResponse>>

    /**
     * 获取文件夹详情
     */
    @GET("folders/{id}")
    suspend fun getFolderDetail(
        @Header("Authorization") authorization: String,
        @Path("id") id: Long
    ): Response<ApiResponse<FolderDto>>

    /**
     * 重命名文件夹
     */
    @PUT("folders/{id}/rename")
    suspend fun renameFolder(
        @Header("Authorization") authorization: String,
        @Path("id") id: Long,
        @Body request: RenameFolderRequest
    ): Response<ApiResponse<Unit>>

    /**
     * 删除文件夹
     */
    @DELETE("folders/{id}")
    suspend fun deleteFolder(
        @Header("Authorization") authorization: String,
        @Path("id") id: Long
    ): Response<ApiResponse<Unit>>

    /**
     * 移动文件夹
     */
    @PUT("folders/{id}/move")
    suspend fun moveFolder(
        @Header("Authorization") authorization: String,
        @Path("id") id: Long,
        @Body request: MoveFolderRequest
    ): Response<ApiResponse<Unit>>

    /**
     * 移动文档到指定文件夹
     */
    @POST("documents/{documentId}/move")
    suspend fun moveDocument(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: Long,
        @Body request: MoveDocumentRequest
    ): Response<ApiResponse<Unit>>

    // ========== API v1.2 新增接口 ==========

    /**
     * 获取系统文件夹配置
     * API: GET /folders/system/config
     */
    @GET("folders/system/config")
    suspend fun getSystemFolderConfig(): Response<ApiResponse<SystemFolderConfigResponse>>

    /**
     * 初始化系统文件夹
     * API: POST /folders/system/init
     */
    @POST("folders/system/init")
    suspend fun initSystemFolders(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<Unit>>
}

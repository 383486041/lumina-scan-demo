package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.*
import retrofit2.Response
import retrofit2.http.*

/**
 * 文档管理API接口
 */
interface DocumentApi {

    /**
     * 获取文档列表
     * @param isFavorite 可选，传 true 只返回收藏的文档
     */
    @GET("documents")
    suspend fun getDocuments(
        @Header("Authorization") authorization: String,
        @Query("folderId") folderId: String?,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("isFavorite") isFavorite: Boolean? = null
    ): Response<ApiResponse<DocumentListResponse>>

    /**
     * 获取最近文档
     */
    @GET("documents/recent")
    suspend fun getRecentDocuments(
        @Header("Authorization") authorization: String,
        @Query("limit") limit: Int = 10
    ): Response<ApiResponse<DocumentListResponse>>

    /**
     * 获取文档详情
     */
    @GET("documents/{id}")
    suspend fun getDocument(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<ApiResponse<DocumentDto>>

    /**
     * 创建文档
     */
    @POST("documents")
    suspend fun createDocument(
        @Header("Authorization") authorization: String,
        @Body request: CreateDocumentRequest
    ): Response<ApiResponse<DocumentDto>>

    /**
     * 从文件创建文档 (iOS使用的端点)
     * 对应 API: POST /documents/create-from-files
     */
    @POST("documents/create-from-files")
    suspend fun createDocumentFromFiles(
        @Header("Authorization") authorization: String,
        @Body request: CreateFromFilesRequest
    ): Response<ApiResponse<CreateFromFilesResponse>>

    /**
     * 更新文档
     */
    @PUT("documents/{id}")
    suspend fun updateDocument(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body request: UpdateDocumentRequest
    ): Response<ApiResponse<DocumentDto>>

    /**
     * 删除文档
     */
    @DELETE("documents/{id}")
    suspend fun deleteDocument(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<ApiResponse<Unit>>

    /**
     * 切换收藏状�?
     */
    @POST("documents/{id}/favorite/toggle")
    suspend fun toggleFavorite(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<ApiResponse<ToggleFavoriteResponse>>
    
    /**
     * 批量删除文档
     * 对应 API: POST /documents/batch-delete
     */
    @POST("documents/batch-delete")
    suspend fun batchDeleteDocuments(
        @Header("Authorization") authorization: String,
        @Body request: BatchDeleteRequest
    ): Response<ApiResponse<Unit>>

    // ========== API v1.2 新增接口 ==========

    /**
     * 复制文档
     * API: POST /documents/:documentId/copy
     */
    @POST("documents/{documentId}/copy")
    suspend fun copyDocument(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: Long,
        @Body request: CopyDocumentRequest
    ): Response<ApiResponse<CopyDocumentResponse>>

    /**
     * 批量移动文档
     * API: POST /documents/batch-move
     */
    @POST("documents/batch-move")
    suspend fun batchMoveDocuments(
        @Header("Authorization") authorization: String,
        @Body request: BatchMoveRequest
    ): Response<ApiResponse<Unit>>

    /**
     * 获取回收站列表
     * 对应 API: GET /documents/trash
     * 返回已删除但未永久删除的文档列表
     */
    @GET("documents/trash")
    suspend fun getTrash(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<DocumentListResponse>>

    /**
     * 清空回收站
     * 对应 API: DELETE /documents/trash
     * 永久删除回收站中的所有文档
     */
    @DELETE("documents/trash")
    suspend fun clearTrash(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<Unit>>

    /**
     * 恢复文档
     * 对应 API: POST /documents/{documentId}/restore
     * 将文档从回收站恢复到原文件夹
     */
    @POST("documents/{documentId}/restore")
    suspend fun restoreDocument(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: String
    ): Response<ApiResponse<Unit>>

    /**
     * 搜索文档
     */
    @GET("documents/search")
    suspend fun searchDocuments(
        @Header("Authorization") authorization: String,
        @Query("keyword") keyword: String,
        @Query("page") page: Int = 1
    ): Response<ApiResponse<List<DocumentDto>>>

    /**
     * 触发服务端 OCR 识别
     * 对应 API: POST /documents/{id}/ocr
     * 用于提取文字功能，服务端会异步处理 OCR
     */
    @POST("documents/{id}/ocr")
    suspend fun triggerOcr(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<ApiResponse<TriggerOcrResponse>>

    /**
     * 完成 OCR 识别，聚合文本并创建 formats 记录
     * 对应 API: POST /documents/{id}/ocr/finalize
     *
     * @param id 文档 ID
     * @param request 可选的 OCR finalize 请求体，包含客户端聚合的文本
     */
    @POST("documents/{id}/ocr/finalize")
    suspend fun finalizeOcr(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body request: FinalizeOcrRequest? = null
    ): Response<ApiResponse<FinalizeOcrResponse>>

    /**
     * 导出PDF（带OCR文本层）
     * 对应 iOS API: POST /documents/{id}/export/pdf-ocr
     */
    @POST("documents/{id}/export/pdf-ocr")
    suspend fun exportPdfWithOcr(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body request: ExportDto.PdfOcrExportRequest? = null
    ): Response<ApiResponse<ExportDto.PdfOcrExportResponse>>

    /**
     * 获取文档格式列表
     * 对应 API: GET /documents/{id}/formats?includePages=true
     * 注意：服务端返回 formats 是 Map 结构，不是 Array
     * @param includePages 是否在 image 格式中包含页面列表，默认 true
     */
    @GET("documents/{id}/formats")
    suspend fun getDocumentFormats(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Query("includePages") includePages: Boolean = true
    ): Response<ApiResponse<ExportDto.DocumentFormatsMapResponse>>

    /**
     * 导出文档（通用格式）
     * 对应 iOS API: POST /documents/{id}/export
     */
    @POST("documents/{id}/export")
    suspend fun exportDocument(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Query("format") format: String // pdf, word, excel
    ): Response<ApiResponse<ExportDto.ExportStatusResponse>>

    /**
     * 获取文档页面列表
     * 对应 API: GET /documents/:id/pages
     * 用于获取文档的所有页面信息（包括 Word/Excel/PDF 的原始文件 URL）
     */
    @GET("documents/{id}/pages")
    suspend fun getDocumentPages(
        @Header("Authorization") authorization: String,
        @Path("id") id: String
    ): Response<ApiResponse<DocumentPagesResponse>>

    /**
     * 添加页面
     */
    @POST("documents/{id}/pages")
    suspend fun addPage(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body request: CreatePageRequest
    ): Response<ApiResponse<AddPageResponse>>

    /**
     * 删除页面
     */
    @DELETE("documents/{documentId}/pages/{pageId}")
    suspend fun deletePage(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: String,
        @Path("pageId") pageId: String
    ): Response<ApiResponse<Unit>>

    /**
     * 页面排序
     */
    @PUT("documents/{documentId}/pages/reorder")
    suspend fun reorderPages(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: String,
        @Body request: ReorderPagesRequest
    ): Response<ApiResponse<Unit>>

    /**
     * 创建文档格式记录
     * 对应 API: POST /documents/{docId}/formats
     * 用于客户端上传格式文件后创建格式记录
     * @param docId 文档ID
     */
    @POST("documents/{docId}/formats")
    suspend fun createDocumentFormat(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String,
        @Body request: CreateFormatRequest
    ): Response<ApiResponse<CreateFormatResponse>>

    /**
     * 客户端上传格式文件后入库
     * 对应 API: PUT /documents/{docId}/formats/{formatType}/upload
     * @param docId 文档ID
     * @param formatType 格式类型: word, excel, pdf
     */
    @PUT("documents/{docId}/formats/{formatType}/upload")
    suspend fun uploadDocumentFormat(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String,
        @Path("formatType") formatType: String,
        @Body request: CreateFormatRequest
    ): Response<ApiResponse<CreateFormatResponse>>
}

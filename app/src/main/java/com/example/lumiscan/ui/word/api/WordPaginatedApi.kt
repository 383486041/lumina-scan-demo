package com.example.lumiscan.ui.word.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.ui.word.model.WordPaginatedDocument
import com.example.lumiscan.ui.word.model.WordPaginatedPage
import retrofit2.Response
import retrofit2.http.*

/**
 * Word 分页编辑器 API 接口
 */
interface WordPaginatedApi {

    /**
     * 获取分页文档
     */
    @GET("documents/{docId}/word/paginated")
    suspend fun getPaginatedDocument(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String
    ): Response<ApiResponse<WordPaginatedGetResponse>>

    /**
     * 解析DOCX并生成分页数据
     */
    @POST("documents/{docId}/word/paginated/parse")
    suspend fun parsePaginatedDocument(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String
    ): Response<ApiResponse<WordPaginatedParseResponse>>

    /**
     * 保存文档修改
     */
    @PUT("documents/{docId}/word/paginated")
    suspend fun savePaginatedDocument(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String,
        @Body request: WordPaginatedSaveRequest
    ): Response<ApiResponse<WordPaginatedSaveResponse>>

    /**
     * 重新分页
     */
    @POST("documents/{docId}/word/paginated/repaginate")
    suspend fun repaginateDocument(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String
    ): Response<ApiResponse<WordPaginatedRepaginateResponse>>

    /**
     * 导出DOCX
     */
    @POST("documents/{docId}/word/paginated/export")
    suspend fun exportDocument(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String
    ): Response<ApiResponse<WordPaginatedExportResponse>>
}

// ========== Response DTOs ==========

data class WordPaginatedGetResponse(
    val document: WordPaginatedDocument?
)

data class WordPaginatedParseResponse(
    val jsonUrl: String?,
    val jsonKey: String?,
    val document: WordPaginatedDocument?
)

data class WordPaginatedSaveRequest(
    val document: WordPaginatedDocument
)

data class WordPaginatedSaveResponse(
    val jsonUrl: String?,
    val jsonKey: String?
)

data class WordPaginatedRepaginateResponse(
    val jsonUrl: String?,
    val jsonKey: String?,
    val pages: List<WordPaginatedPage>?
)

data class WordPaginatedExportResponse(
    val fileUrl: String?,
    val fileKey: String?
)

package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.ConvertDto
import retrofit2.Response
import retrofit2.http.*

/**
 * 转换和导出API接口
 */
interface ConvertApi {

    // ========== 转换模块 ==========
    
    /**
     * PDF转Word
     * API: POST /convert/pdf-to-word
     */
    @POST("convert/pdf-to-word")
    suspend fun convertPdfToWord(
        @Body request: ConvertDto.ConvertRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * PDF转Excel（通过documentId）
     * API: POST /convert/pdf-to-excel
     */
    @POST("convert/pdf-to-excel")
    suspend fun convertPdfToExcel(
        @Body request: ConvertDto.ConvertRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * PDF转Excel（通过fileUrl）
     * API: POST /convert/pdf-to-excel
     */
    @POST("convert/pdf-to-excel")
    suspend fun convertPdfToExcelV2(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.PdfToExcelRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * PDF转图片
     * API: POST /convert/pdf-to-images
     */
    @POST("convert/pdf-to-images")
    suspend fun convertPdfToImages(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.ConvertToImagesRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * 查询转换状态
     * API: GET /convert/status/:taskId
     */
    @GET("convert/status/{taskId}")
    suspend fun getConvertStatus(
        @Header("Authorization") authorization: String,
        @Path("taskId") taskId: String
    ): Response<ApiResponse<ConvertDto.ConvertStatusResponse>>

    // ========== API v1.2 新增转换接口 ==========

    /**
     * PDF合并
     * API: POST /convert/pdf-merge
     */
    @POST("convert/pdf-merge")
    suspend fun mergePdfs(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.PdfMergeRequest
    ): Response<ConvertDto.PdfMergeResponse>

    /**
     * 图片转PDF（含OCR文本层）
     * API: POST /convert/image-to-pdf
     */
    @POST("convert/image-to-pdf")
    suspend fun convertImagesToPdf(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.ImageToPdfRequest
    ): Response<ConvertDto.ImageToPdfResponse>

    /**
     * Word转PDF（LibreOffice）
     * API: POST /convert/word-to-pdf
     */
    @POST("convert/word-to-pdf")
    suspend fun convertWordToPdf(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.WordToPdfRequest
    ): Response<ApiResponse<ConvertDto.WordToPdfResponse>>

    // ========== API v1.2 P2 新增转换接口 ==========

    /**
     * PDF转Word（增强版 - 支持更多参数）
     * API: POST /convert/pdf-to-word
     */
    @POST("convert/pdf-to-word")
    suspend fun convertPdfToWordV2(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.PdfToWordRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * PDF转Word（LibreOffice版本）
     * API: POST /convert/pdf-to-word2
     * 适合原生PDF（带文本层），格式保留更好
     */
    @POST("convert/pdf-to-word2")
    suspend fun convertPdfToWordLibre(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.PdfToWordLibreRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * 批量PDF转Word
     * API: POST /convert/batch-pdf-to-word
     */
    @POST("convert/batch-pdf-to-word")
    suspend fun batchConvertPdfToWord(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.BatchPdfToWordRequest
    ): Response<ApiResponse<ConvertDto.BatchConvertResponse>>

    /**
     * Word文档合并
     * API: POST /convert/word-merge
     */
    @POST("convert/word-merge")
    suspend fun mergeWordDocuments(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.WordMergeRequest
    ): Response<ConvertDto.WordMergeResponse>

    /**
     * Word转Excel
     * API: POST /convert/word-to-excel
     */
    @POST("convert/word-to-excel")
    suspend fun convertWordToExcel(
        @Header("Authorization") authorization: String,
        @Body request: ConvertDto.WordToExcelRequest
    ): Response<ApiResponse<ConvertDto.ConvertTaskResponse>>

    /**
     * 查询支持的转换格式
     * API: GET /convert/formats
     */
    @GET("convert/formats")
    suspend fun getSupportedFormats(): Response<ApiResponse<ConvertDto.ConvertFormatsResponse>>

    /**
     * 检查LibreOffice状态
     * API: GET /convert/check-libreoffice
     */
    @GET("convert/check-libreoffice")
    suspend fun checkLibreOfficeStatus(): Response<ApiResponse<ConvertDto.LibreOfficeStatusResponse>>

}


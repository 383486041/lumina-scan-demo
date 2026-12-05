package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.*
import retrofit2.Response
import retrofit2.http.*

/**
 * 证件照模块API接口
 */
interface IdPhotoApi {

    /**
     * 获取规格列表（无需认证）
     * @param category 可选，按分类筛选: common/exam/visa/custom
     * @param hot 可选，"true"或"1"只返回热门规格
     */
    @GET("id-photo/specs")
    suspend fun getSpecs(
        @Query("category") category: String? = null,
        @Query("hot") hot: String? = null
    ): Response<ApiResponse<IdPhotoSpecListResponse>>

    /**
     * 获取规格详情（无需认证）
     */
    @GET("id-photo/specs/{id}")
    suspend fun getSpecDetail(
        @Path("id") id: Int
    ): Response<ApiResponse<IdPhotoSpec>>

    /**
     * 获取换装模板列表（无需认证）
     * @param category 可选，按分类筛选: male/female/student/child
     * @param vip 可选，"true"或"1"只返回VIP模板
     */
    @GET("id-photo/clothes")
    suspend fun getClothesList(
        @Query("category") category: String? = null,
        @Query("vip") vip: String? = null
    ): Response<ApiResponse<IdPhotoClothesListResponse>>

    /**
     * 获取美颜预设（无需认证）
     */
    @GET("id-photo/beauty-presets")
    suspend fun getBeautyPresets(): Response<ApiResponse<BeautyPresetsResponse>>

    /**
     * 创建证件照（需认证）
     */
    @POST("id-photo/create")
    suspend fun createIdPhoto(
        @Header("Authorization") authorization: String,
        @Body request: CreateIdPhotoRequest
    ): Response<ApiResponse<IdPhoto>>

    /**
     * 执行抠图（需认证）
     * 返回格式: {"mattingUrl": "https://..."}
     */
    @POST("id-photo/{id}/matting")
    suspend fun matting(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int
    ): Response<ApiResponse<MattingResponse>>

    /**
     * 更新处理后的图片URL（需认证）
     * 客户端本地合成后上传OSS，再通过此接口更新 processed_url
     */
    @PUT("id-photo/{id}/processed-url")
    suspend fun updateProcessedUrl(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: UpdateProcessedUrlRequest
    ): Response<ApiResponse<UpdateProcessedUrlResponse>>

    /**
     * 应用美颜（需认证）
     */
    @POST("id-photo/{id}/beauty")
    suspend fun applyBeauty(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: ApplyBeautyRequest
    ): Response<ApiResponse<IdPhoto>>

    /**
     * AI换装（需认证）
     */
    @POST("id-photo/{id}/clothes")
    suspend fun changeClothes(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: ChangeClothesRequest
    ): Response<ApiResponse<IdPhoto>>

    /**
     * 调整规格尺寸（需认证）
     */
    @POST("id-photo/{id}/resize")
    suspend fun resize(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: ResizeSpecRequest
    ): Response<ApiResponse<IdPhoto>>

    /**
     * 导出证件照（需认证）
     */
    @POST("id-photo/{id}/export")
    suspend fun exportPhoto(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: ExportIdPhotoRequest
    ): Response<ApiResponse<ExportResponse>>

    /**
     * 导出全部产物（需认证）
     * 一键生成标清+高清+排版打印图
     */
    @POST("id-photo/{id}/export-all")
    suspend fun exportAll(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int
    ): Response<ApiResponse<ExportAllResponse>>

    /**
     * 生成排版打印图（需认证）
     */
    @POST("id-photo/{id}/layout")
    suspend fun generateLayout(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: LayoutRequest
    ): Response<ApiResponse<LayoutResponse>>

    /**
     * 获取证件照列表（需认证）
     */
    @GET("id-photo/list")
    suspend fun getIdPhotoList(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("folderId") folderId: Int? = null,
        @Query("status") status: Int? = null
    ): Response<ApiResponse<IdPhotoListResponse>>

    /**
     * 获取证件照详情（需认证）
     */
    @GET("id-photo/{id}")
    suspend fun getIdPhotoDetail(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int
    ): Response<ApiResponse<IdPhoto>>

    /**
     * 删除证件照（需认证）
     */
    @DELETE("id-photo/{id}")
    suspend fun deleteIdPhoto(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int
    ): Response<ApiResponse<Unit>>

    /**
     * 更新证件夹关联（需认证）
     */
    @PUT("id-photo/{id}/folder")
    suspend fun updateFolder(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: UpdateFolderRequest
    ): Response<ApiResponse<Unit>>

    /**
     * 同步抠图结果（需认证）
     */
    @POST("id-photo/{id}/sync-matting")
    suspend fun syncMatting(
        @Header("Authorization") authorization: String,
        @Path("id") id: Int,
        @Body request: SyncMattingRequest
    ): Response<ApiResponse<SyncMattingResponse>>

    /**
     * AI 生成证件照 - Seedream 4.5（需认证）
     */
    @POST("id-photo/generate-ai")
    suspend fun generateAi(
        @Header("Authorization") authorization: String,
        @Body request: GenerateAiRequest
    ): Response<ApiResponse<GenerateAiResponse>>

    /**
     * 高清分割抠图（需认证）
     * 传入任意图片 URL，返回去除背景后的结果图 URL
     */
    @POST("image/segment-hd")
    suspend fun imageMattingByUrl(
        @Header("Authorization") authorization: String,
        @Body request: ImageMattingRequest
    ): Response<ApiResponse<SegmentHdResponse>>

    // ===== 证件照会员权益接口 =====

    /**
     * 获取证件照会员概况（需认证）
     * 返回当前用户的会员状态、权益列表、积分余额、月度配额等
     */
    @GET("id-photo/membership/me")
    suspend fun getMembershipSummary(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<IdPhotoMembershipDto.MembershipSummary>>

    /**
     * 获取特定照片的权益状态（需认证）
     * 返回每个权益的可用状态、来源（entitlement/monthly_quota/credit/paywall）
     */
    @GET("id-photo/{photoId}/benefits")
    suspend fun getPhotoBenefits(
        @Header("Authorization") authorization: String,
        @Path("photoId") photoId: Int
    ): Response<ApiResponse<IdPhotoMembershipDto.PhotoBenefitState>>

    /**
     * 获取证件照购买方案列表（需认证）
     */
    @GET("id-photo/membership/plans")
    suspend fun getMembershipPlans(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<List<IdPhotoMembershipDto.MembershipPlan>>>
}

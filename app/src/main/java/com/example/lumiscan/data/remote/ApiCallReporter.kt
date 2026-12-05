
package com.example.lumiscan.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.example.lumiscan.data.remote.dto.ApiCallReportBatchRequest
import com.example.lumiscan.data.remote.dto.ApiCallReportRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CopyOnWriteArrayList

/**
 * API调用上报服务
 * 负责收集、缓存和批量上报端上的云端API调用记录
 */
object ApiCallReporter {

    private const val TAG = "ApiCallReporter"
    private const val PREFS_NAME = "api_call_reporter"
    private const val KEY_PENDING_REPORTS = "pending_reports"
    private const val BATCH_SIZE = 20
    private const val MAX_CACHED_REPORTS = 200 // 最大缓存数量

    private val pendingReports = CopyOnWriteArrayList<ApiCallReportRequest>()
    private val mutex = Mutex()
    private val gson = Gson()
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var initialized = false

    /**
     * 初始化（必须在用户同意隐私协议后调用）
     * 不再在Application.onCreate()中无条件初始化，避免后台定时上报触发合规问题
     */
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // 恢复之前缓存的上报数据
        restorePendingReports()
        Log.d(TAG, "ApiCallReporter initialized, pending reports: ${pendingReports.size}")
    }

    /**
     * 记录API调用（立即缓存，稍后批量上报）
     */
    fun report(
        reqId: String?,
        apiType: String,
        functionOption: String? = null,
        status: String,
        responseTimeMs: Long? = null,
        errorCode: String? = null,
        errorMessage: String? = null,
        documentId: Long? = null,
        pageId: Long? = null
    ) {
        if (!initialized) {
            Log.w(TAG, "ApiCallReporter not initialized, skipping report: $apiType")
            return
        }
        val report = ApiCallReportRequest(
            reqId = reqId,
            apiType = apiType,
            functionOption = functionOption,
            status = status,
            responseTimeMs = responseTimeMs,
            errorCode = errorCode,
            errorMessage = errorMessage,
            documentId = documentId,
            pageId = pageId
        )

        pendingReports.add(report)
        Log.d(TAG, "Report added: $apiType - $status, pending: ${pendingReports.size}")

        // 如果达到批量大小，立即上报
        if (pendingReports.size >= BATCH_SIZE) {
            scope.launch { flush() }
        }

        // 保存到本地
        savePendingReports()
    }

    /**
     * 记录扫描API调用
     */
    fun reportScan(
        reqId: String?,
        functionOption: String? = "auto_select",
        success: Boolean,
        responseTimeMs: Long?,
        errorMessage: String? = null,
        documentId: Long? = null,
        pageId: Long? = null
    ) {
        report(
            reqId = reqId,
            apiType = "scan",
            functionOption = functionOption,
            status = if (success) "success" else "failed",
            responseTimeMs = responseTimeMs,
            errorMessage = errorMessage,
            documentId = documentId,
            pageId = pageId
        )
    }

    /**
     * 记录转换API调用
     */
    fun reportConvert(
        reqId: String?,
        formatType: String, // word, excel
        success: Boolean,
        responseTimeMs: Long?,
        errorMessage: String? = null,
        documentId: Long? = null
    ) {
        report(
            reqId = reqId,
            apiType = "convert",
            functionOption = formatType,
            status = if (success) "success" else "failed",
            responseTimeMs = responseTimeMs,
            errorMessage = errorMessage,
            documentId = documentId
        )
    }

    /**
     * 记录OCR API调用
     */
    fun reportOcr(
        reqId: String?,
        success: Boolean,
        responseTimeMs: Long?,
        errorMessage: String? = null,
        documentId: Long? = null,
        pageId: Long? = null
    ) {
        report(
            reqId = reqId,
            apiType = "ocr",
            functionOption = null,
            status = if (success) "success" else "failed",
            responseTimeMs = responseTimeMs,
            errorMessage = errorMessage,
            documentId = documentId,
            pageId = pageId
        )
    }

    /**
     * 立即上报所有缓存的记录
     */
    suspend fun flush() = mutex.withLock {
        if (pendingReports.isEmpty()) {
            Log.d(TAG, "No pending reports to flush")
            return@withLock
        }

        val reportsToSend = pendingReports.toList()
        Log.d(TAG, "Flushing ${reportsToSend.size} reports")

        try {
            val scanApi = RetrofitClient.getInstance().create(
                com.example.lumiscan.data.remote.api.ScanApi::class.java
            )

            val response = scanApi.reportApiCallBatch(
                ApiCallReportBatchRequest(reports = reportsToSend)
            )

            if (response.isSuccessful && response.body()?.success == true) {
                // 上报成功，清除已上报的记录
                pendingReports.removeAll(reportsToSend.toSet())
                savePendingReports()
                Log.d(TAG, "Successfully reported ${reportsToSend.size} API calls")
            } else {
                Log.w(TAG, "Report failed: ${response.body()?.message ?: response.code()}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to flush reports: ${e.message}")
            // 上报失败，保留记录等待下次重试
            // 但要限制最大缓存数量，避免无限增长
            if (pendingReports.size > MAX_CACHED_REPORTS) {
                val toRemove = pendingReports.size - MAX_CACHED_REPORTS
                repeat(toRemove) { pendingReports.removeFirstOrNull() }
                savePendingReports()
                Log.w(TAG, "Trimmed $toRemove old reports due to cache limit")
            }
        }
    }

    /**
     * 保存待上报数据到本地
     */
    private fun savePendingReports() {
        try {
            val json = gson.toJson(pendingReports.toList())
            prefs?.edit()?.putString(KEY_PENDING_REPORTS, json)?.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save pending reports: ${e.message}")
        }
    }

    /**
     * 从本地恢复待上报数据
     */
    private fun restorePendingReports() {
        try {
            val json = prefs?.getString(KEY_PENDING_REPORTS, null) ?: return
            val type = object : TypeToken<List<ApiCallReportRequest>>() {}.type
            val restored: List<ApiCallReportRequest> = gson.fromJson(json, type) ?: return
            pendingReports.addAll(restored)
            Log.d(TAG, "Restored ${restored.size} pending reports")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore pending reports: ${e.message}")
        }
    }

    /**
     * 清理资源（在Application结束时调用）
     */
    fun destroy() {
        scope.launch {
            flush() // 尝试上报剩余数据
        }
    }
}

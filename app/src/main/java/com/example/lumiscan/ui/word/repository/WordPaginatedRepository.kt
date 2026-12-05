package com.example.lumiscan.ui.word.repository

import android.content.Context
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.google.gson.Gson
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.ui.word.api.WordPaginatedApi
import com.example.lumiscan.ui.word.model.*
import com.example.lumiscan.ui.word.api.WordPaginatedSaveRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Word 分页文档数据仓库
 */
class WordPaginatedRepository(private val context: Context) {

    companion object {
        private const val TAG = "WordPaginatedRepo"
    }

    private val api: WordPaginatedApi by lazy {
        RetrofitClient.getInstance().create(WordPaginatedApi::class.java)
    }

    private val gson = Gson()

    /**
     * 获取或解析分页文档
     * 如果已解析过则直接获取，否则先解析
     */
    suspend fun getOrParseDocument(documentId: String, forceParse: Boolean = false): Result<WordPaginatedDocument> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("未登录"))
                }
                val auth = "Bearer $token"

                if (forceParse) {
                    val parseResponse = api.parsePaginatedDocument(auth, documentId)
                    if (parseResponse.isSuccessful) {
                        dumpResponseIfNeeded(documentId, "parse", parseResponse.body())
                        val doc = parseResponse.body()?.data?.document
                        if (doc != null) {
                            val convertedDoc = convertBlockTypes(doc)
                            return@withContext Result.success(convertedDoc)
                        }
                    }

                    delay(500)
                    val getResponse = api.getPaginatedDocument(auth, documentId)
                    if (getResponse.isSuccessful) {
                        dumpResponseIfNeeded(documentId, "get_after_parse", getResponse.body())
                        val doc = getResponse.body()?.data?.document
                        if (doc != null) {
                            val convertedDoc = convertBlockTypes(doc)
                            return@withContext Result.success(convertedDoc)
                        }
                    }

                    val errorMsg = parseResponse.body()?.message
                        ?: getResponse.body()?.message
                        ?: "解析文档失败"
                    return@withContext Result.failure(Exception(errorMsg))
                }

                val getResponse = api.getPaginatedDocument(auth, documentId)
                if (getResponse.isSuccessful) {
                    dumpResponseIfNeeded(documentId, "get", getResponse.body())
                    val doc = getResponse.body()?.data?.document
                    if (doc != null) {
                        val convertedDoc = convertBlockTypes(doc)
                        return@withContext Result.success(convertedDoc)
                    }
                }

                val parseResponse = api.parsePaginatedDocument(auth, documentId)
                if (parseResponse.isSuccessful) {
                    dumpResponseIfNeeded(documentId, "parse_after_get", parseResponse.body())
                    val doc = parseResponse.body()?.data?.document
                    if (doc != null) {
                        val convertedDoc = convertBlockTypes(doc)
                        return@withContext Result.success(convertedDoc)
                    }
                }

                delay(500)
                val retryGetResponse = api.getPaginatedDocument(auth, documentId)
                if (retryGetResponse.isSuccessful) {
                    dumpResponseIfNeeded(documentId, "get_retry", retryGetResponse.body())
                    val doc = retryGetResponse.body()?.data?.document
                    if (doc != null) {
                        val convertedDoc = convertBlockTypes(doc)
                        return@withContext Result.success(convertedDoc)
                    }
                }

                val errorMsg = parseResponse.body()?.message
                    ?: retryGetResponse.body()?.message
                    ?: getResponse.body()?.message
                    ?: "解析文档失败"
                Result.failure(Exception(errorMsg))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /**
     * 保存文档修改
     */
    suspend fun saveDocument(documentId: String, document: WordPaginatedDocument): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("未登录"))
                }
                val auth = "Bearer $token"

                val response = api.savePaginatedDocument(
                    auth,
                    documentId,
                    WordPaginatedSaveRequest(document)
                )

                if (response.isSuccessful && response.body()?.code == 0) {
                    val jsonUrl = response.body()?.data?.jsonUrl ?: ""
                    Result.success(jsonUrl)
                } else {
                    val errorMsg = response.body()?.message ?: "保存失败"
                    Result.failure(Exception(errorMsg))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /**
     * 重新分页
     */
    suspend fun repaginate(documentId: String): Result<List<WordPaginatedPage>> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("未登录"))
                }
                val auth = "Bearer $token"

                val response = api.repaginateDocument(auth, documentId)

                if (response.isSuccessful && response.body()?.code == 0) {
                    val pages = response.body()?.data?.pages ?: emptyList()
                    Result.success(pages)
                } else {
                    val errorMsg = response.body()?.message ?: "重新分页失败"
                    Result.failure(Exception(errorMsg))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /**
     * 导出DOCX
     */
    suspend fun exportToDocx(documentId: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrBlank()) {
                    return@withContext Result.failure(Exception("未登录"))
                }
                val auth = "Bearer $token"

                val response = api.exportDocument(auth, documentId)

                if (response.isSuccessful && response.body()?.code == 0) {
                    val fileUrl = response.body()?.data?.fileUrl
                    if (fileUrl != null) {
                        Result.success(fileUrl)
                    } else {
                        Result.failure(Exception("导出成功但未返回文件URL"))
                    }
                } else {
                    val errorMsg = response.body()?.message ?: "导出失败"
                    Result.failure(Exception(errorMsg))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    /**
     * 转换 blocks 中的 Map 类型为正确的数据类型
     * Gson 默认将 Map<String, Any> 中的对象反序列化为 LinkedTreeMap
     * 需要手动转换为 WordPaginatedParagraph 或 WordPaginatedTable
     */
    private fun convertBlockTypes(doc: WordPaginatedDocument): WordPaginatedDocument {
        val convertedBlocks = mutableMapOf<String, Any>()

        doc.blocks.forEach { (blockId, block) ->
            when (block) {
                is Map<*, *> -> {
                    val type = block["type"] as? String
                    try {
                        val jsonStr = gson.toJson(block)
                        val converted: Any? = when (type) {
                            "paragraph" -> gson.fromJson(jsonStr, WordPaginatedParagraph::class.java)
                            "table" -> gson.fromJson(jsonStr, WordPaginatedTable::class.java)
                            else -> block
                        }
                        if (converted != null) {
                            convertedBlocks[blockId] = converted
                            Log.d(TAG, "转换 block $blockId: $type -> ${converted::class.simpleName}")
                        } else {
                            convertedBlocks[blockId] = block
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "转换 block $blockId 失败: ${e.message}")
                        convertedBlocks[blockId] = block
                    }
                }
                is WordPaginatedParagraph, is WordPaginatedTable -> {
                    // 已经是正确类型
                    convertedBlocks[blockId] = block
                }
                else -> {
                    convertedBlocks[blockId] = block
                }
            }
        }

        return doc.copy(blocks = convertedBlocks)
    }

    private fun dumpResponseIfNeeded(documentId: String, source: String, responseBody: Any?) {
        if (!BuildConfig.DEBUG || responseBody == null) return
        try {
            val outputDir = File(context.getExternalFilesDir(null), "word_debug")
            if (!outputDir.exists()) {
                outputDir.mkdirs()
            }
            val fileName = "word_paginated_${documentId}_${source}_${System.currentTimeMillis()}.json"
            val outputFile = File(outputDir, fileName)
            outputFile.writeText(gson.toJson(responseBody), Charsets.UTF_8)
            Log.d(TAG, "Word分页JSON已导出: ${outputFile.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "导出Word分页JSON失败: ${e.message}")
        }
    }
}

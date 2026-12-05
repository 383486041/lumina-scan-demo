package com.example.lumiscan.data.sync

data class SyncResult(
    val syncType: String = "",
    val documentCount: Int = 0,
    val pageCount: Int = 0,
    val success: Boolean = true,
    val duration: Long = 0,
    val errorMessage: String? = null
)

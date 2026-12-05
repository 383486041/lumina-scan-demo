package com.example.lumiscan.domain.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class PageUpdateItem(
    val cloudId: Long?,
    val imagePath: String,
    val thumbPath: String? = null,
    val originalImagePath: String? = null
) : Parcelable

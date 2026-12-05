package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class PdfImagesPreviewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }

    companion object {
        private const val EXTRA_IMAGE_PATHS = "extra_image_paths"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_LONG_IMAGE = "extra_long_image"
        private const val EXTRA_PREVIEW_IMAGES = "extra_preview_images"

        fun start(
            context: Context,
            imagePaths: List<String>,
            title: String,
            isLongImage: Boolean = false,
            previewImages: List<String> = emptyList()
        ) {
            context.startActivity(
                Intent(context, PdfImagesPreviewActivity::class.java).apply {
                    putStringArrayListExtra(EXTRA_IMAGE_PATHS, ArrayList(imagePaths))
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_LONG_IMAGE, isLongImage)
                    putStringArrayListExtra(EXTRA_PREVIEW_IMAGES, ArrayList(previewImages))
                }
            )
        }
    }
}

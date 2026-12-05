package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.google.gson.Gson
import com.example.lumiscan.R
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.remote.dto.IdPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class IdPhotoCompressResultActivity : AppCompatActivity() {

    private lateinit var ivPreview: ImageView
    private lateinit var tvOriginalSize: TextView
    private lateinit var tvCompressedSize: TextView

    private var compressedFilePath: String? = null
    private var originalSizeKb: Float = 0f
    private var compressedSizeKb: Float = 0f
    private var idPhotoId: Int = -1
    private var idPhotoJson: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_compress_result)

        val bgColor = Color.parseColor("#F7F7F7")
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        compressedFilePath = intent.getStringExtra("COMPRESSED_FILE_PATH")
        originalSizeKb = intent.getFloatExtra("ORIGINAL_SIZE_KB", 0f)
        compressedSizeKb = intent.getFloatExtra("COMPRESSED_SIZE_KB", 0f)
        idPhotoId = intent.getIntExtra("ID_PHOTO_ID", -1)
        idPhotoJson = intent.getStringExtra("ID_PHOTO_JSON")

        initViews()
        setupListeners()
        bindData()
    }

    private fun initViews() {
        ivPreview = findViewById(R.id.iv_preview)
        tvOriginalSize = findViewById(R.id.tv_original_size)
        tvCompressedSize = findViewById(R.id.tv_compressed_size)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }

        // 继续调整 → 返回压缩页
        findViewById<View>(R.id.btn_continue_adjust).setOnClickListener {
            finish()
        }

        // 保存到相册
        findViewById<View>(R.id.btn_save_to_album).setOnClickListener {
            saveToAlbum()
        }
    }

    private fun bindData() {
        // 显示压缩后的图片
        val filePath = compressedFilePath
        if (!filePath.isNullOrBlank()) {
            val file = File(filePath)
            if (file.exists()) {
                ivPreview.setImageURI(android.net.Uri.fromFile(file))
            }
        }

        // 显示前后大小
        tvOriginalSize.text = String.format("%.1f", originalSizeKb)
        tvCompressedSize.text = String.format("%.1f", compressedSizeKb)
    }

    private fun saveToAlbum() {
        val filePath = compressedFilePath
        if (filePath.isNullOrBlank()) {
            Toast.makeText(this, "文件不存在", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                val file = File(filePath)
                if (file.exists()) {
                    FileUtil.addToMediaStore(this@IdPhotoCompressResultActivity, file, "image/jpeg")
                } else false
            }

            if (success) {
                Toast.makeText(this@IdPhotoCompressResultActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@IdPhotoCompressResultActivity, "保存失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

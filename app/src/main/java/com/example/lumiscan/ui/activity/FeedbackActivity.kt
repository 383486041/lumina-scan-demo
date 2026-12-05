package com.example.lumiscan.ui.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.FeedbackDto
import com.example.lumiscan.databinding.ActivityFeedbackBinding
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 建议与反馈页
 */
class FeedbackActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFeedbackBinding
    private val feedbackApi = RetrofitClient.getInstance().getFeedbackApi()
    private val uploadManager by lazy { FileUploadManager.getInstance(this) }

    private val defaultTypes = listOf(
        FeedbackDto.FeedbackType("bug", "Bug 反馈"),
        FeedbackDto.FeedbackType("feature", "功能建议"),
        FeedbackDto.FeedbackType("other", "其他")
    )

    private var feedbackTypes = defaultTypes
    private var selectedType: FeedbackDto.FeedbackType = defaultTypes.first()
    private val maxFeedbackLength = 150
    private var selectedImagePath: String? = null
    private var uploadedImageUrl: String? = null

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { handleImageSelected(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        binding = ActivityFeedbackBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 设置状态栏图标为深色
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        if (!SessionManager.isLoggedIn(this)) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupTopBar()
        setupListeners()
        updateWordCount(0)
        loadFeedbackTypes()
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener { finish() }
        binding.tvHistory.setOnClickListener {
            // 跳转到历史反馈页面
            val intent = Intent(this, FeedbackHistoryActivity::class.java)
            startActivity(intent)
        }
    }

    private fun setupListeners() {
        binding.btnSubmit.setOnClickListener { submitFeedback() }
        binding.btnUploadImage.setOnClickListener {
            imagePicker.launch("image/*")
        }
        binding.btnDeleteImage.setOnClickListener {
            clearSelectedImage()
        }

        // 添加反馈类型选择按钮监听（如果布局中有该按钮）
        try {
            // 尝试访问类型选择相关的 View
            // 如果布局中有 tvFeedbackType 或类似的 View，可以用它来显示和选择类型
        } catch (e: Exception) {
            // 如果布局中没有对应的 View，使用默认方式
        }

        binding.etFeedback.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                // no-op
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateWordCount(s?.length ?: 0)
            }

            override fun afterTextChanged(s: Editable?) {
                // no-op
            }
        })
    }

    /**
     * 加载反馈类型
     * 对应 API: GET /feedback/types
     */
    private fun loadFeedbackTypes() {
        feedbackApi.getFeedbackTypes()
            .enqueue(object : Callback<ApiResponse<List<FeedbackDto.FeedbackType>>> {
                override fun onResponse(
                    call: Call<ApiResponse<List<FeedbackDto.FeedbackType>>>,
                    response: Response<ApiResponse<List<FeedbackDto.FeedbackType>>>
                ) {
                    val types = response.body()?.data
                    if (!types.isNullOrEmpty()) {
                        feedbackTypes = types
                        selectedType = types.first()
                        updateTypeDisplay()
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<List<FeedbackDto.FeedbackType>>>,
                    t: Throwable
                ) {
                    // 使用默认类型，不打扰用户
                    updateTypeDisplay()
                }
            })
    }

    /**
     * 更新类型显示
     */
    private fun updateTypeDisplay() {
        // 如果布局中有显示类型的 TextView，更新它
        // 例如：binding.tvCurrentType.text = "当前类型：${selectedType.label}"
    }

    /**
     * 显示类型选择对话框
     */
    private fun showTypeSelectionDialog() {
        val typeLabels = feedbackTypes.map { it.label }.toTypedArray()
        val currentIndex = feedbackTypes.indexOfFirst { it.value == selectedType.value }

        android.app.AlertDialog.Builder(this)
            .setTitle("选择反馈类型")
            .setSingleChoiceItems(typeLabels, currentIndex) { dialog, which ->
                selectedType = feedbackTypes[which]
                updateTypeDisplay()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun submitFeedback() {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "登录状态已失效，请重新登录", Toast.LENGTH_SHORT).show()
            return
        }

        val content = binding.etFeedback.text?.toString()?.trim().orEmpty()
        if (content.length < 10) {
            Toast.makeText(
                this,
                getString(R.string.feedback_word_count_hint),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val type = selectedType
        val title = buildTitleFromContent(content)
        // 后端校验需要联系方式，优先使用保存的手机号
        // 注意：如果手机号已脱敏（包含****），则不传递联系方式
        val rawPhone = SessionManager.getUserPhone(this)
        val contact = rawPhone
            ?.takeIf { it.isNotBlank() && !it.contains("*") }

        lifecycleScope.launch {
            setLoading(true)
            val uploadResult = uploadSelectedImageIfNeeded()
            if (uploadResult.isFailure) {
                setLoading(false)
                Toast.makeText(
                    this@FeedbackActivity,
                    OSSManager.getUserFriendlyError(uploadResult.exceptionOrNull()),
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }

            val images = uploadResult.getOrDefault(emptyList())
            val request = FeedbackDto.SubmitRequest(
                type = type.value,
                title = title,
                content = content,
                // 后端可能对 images 进行非空校验，空数组比 null 更稳妥
                images = images,
                // 如果没有有效的联系方式，传 null 而不是占位符
                contact = contact
            )

            try {
                val response = withContext(Dispatchers.IO) {
                    feedbackApi.submitFeedback("Bearer $token", request).execute()
                }

                setLoading(false)
                val body = response.body()
                if (response.isSuccessful && body?.code == 0) {
                    Toast.makeText(
                        this@FeedbackActivity,
                        getString(R.string.feedback_submit_success),
                        Toast.LENGTH_SHORT
                    ).show()
                    clearForm()
                } else {
                    val errorMsg = when {
                        body?.message != null -> body.message
                        response.code() == 401 -> "登录已过期，请重新登录"
                        response.code() == 500 -> "服务器错误，请稍后重试"
                        else -> getString(R.string.feedback_submit_failed)
                    }
                    Toast.makeText(
                        this@FeedbackActivity,
                        errorMsg,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                setLoading(false)
                val errorMsg = when (e) {
                    is UnknownHostException -> getString(R.string.network_unavailable)
                    is SocketTimeoutException -> getString(R.string.network_timeout)
                    else -> getString(R.string.network_error)
                }
                Toast.makeText(this@FeedbackActivity, errorMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun buildTitleFromContent(content: String): String {
        if (content.isBlank()) {
            return getString(R.string.feedback_default_title)
        }
        val trimmed = content.replace("\n", " ")
        return trimmed.take(20).ifBlank { getString(R.string.feedback_default_title) }
    }

    private fun updateWordCount(length: Int) {
        val safeLength = length.coerceIn(0, maxFeedbackLength)
        binding.tvWordCount.text = getString(R.string.feedback_word_count_format, safeLength)
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.isVisible = loading
        binding.btnSubmit.isEnabled = !loading
        binding.etFeedback.isEnabled = !loading
    }

    private fun clearForm() {
        binding.etFeedback.setText("")
        updateWordCount(0)
        clearSelectedImage()
    }

    private fun handleImageSelected(uri: Uri) {
        val cachedPath = copyUriToCache(uri)
        if (cachedPath != null) {
            selectedImagePath = cachedPath
            uploadedImageUrl = null
            binding.ivImagePreview.setImageURI(uri)
            binding.btnDeleteImage.visibility = View.VISIBLE
        } else {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearSelectedImage() {
        selectedImagePath = null
        uploadedImageUrl = null
        binding.ivImagePreview.setImageResource(R.drawable.ic_image_placeholder)
        binding.btnDeleteImage.visibility = View.GONE
    }

    private fun copyUriToCache(uri: Uri): String? {
        return try {
            val inputStream: InputStream? = contentResolver.openInputStream(uri)
            if (inputStream != null) {
                val cacheFile = File(cacheDir, "feedback_${System.currentTimeMillis()}.jpg")
                FileOutputStream(cacheFile).use { out ->
                    inputStream.copyTo(out)
                }
                cacheFile.absolutePath
            } else null
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun uploadSelectedImageIfNeeded(): Result<List<String>> {
        val path = selectedImagePath ?: return Result.success(emptyList())
        uploadedImageUrl?.let { return Result.success(listOf(it)) }

        return withContext(Dispatchers.IO) {
            val uploadResult = uploadManager.uploadFile(
                localFilePath = path,
                fileType = LocalFileEntity.TYPE_IMAGE
            )
            if (uploadResult.isSuccess) {
                uploadedImageUrl = uploadResult.getOrThrow().ossUrl
                Result.success(listOf(uploadedImageUrl!!))
            } else {
                Result.failure(uploadResult.exceptionOrNull() ?: Exception("图片上传失败"))
            }
        }
    }
}

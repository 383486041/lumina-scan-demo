package com.example.lumiscan.ui.activity

import android.os.Bundle
import android.widget.Toast
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.FeedbackDto
import com.example.lumiscan.databinding.ActivityFeedbackDetailBinding
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 反馈详情页面
 * 对应 API: GET /feedback/:id
 */
class FeedbackDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FEEDBACK_ID = "feedback_id"
    }

    private lateinit var binding: ActivityFeedbackDetailBinding
    private val feedbackApi = RetrofitClient.getInstance().getFeedbackApi()
    private var feedbackId: Long = -1
    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault()).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val displayFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        binding = ActivityFeedbackDetailBinding.inflate(layoutInflater)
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

        binding.btnBack.setOnClickListener { finish() }
        binding.tvTitle.text = getString(R.string.feedback_view_detail)

        if (!SessionManager.isLoggedIn(this)) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        feedbackId = intent.getLongExtra(EXTRA_FEEDBACK_ID, -1)
        if (feedbackId == -1L) {
            Toast.makeText(this, "反馈ID无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        loadFeedbackDetail()
    }

    /**
     * 加载反馈详情
     * 对应 API: GET /feedback/:id
     */
    private fun loadFeedbackDetail() {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "登录状态已失效，请重新登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setLoading(true)
        feedbackApi.getFeedbackDetail("Bearer $token", feedbackId)
            .enqueue(object : Callback<ApiResponse<FeedbackDto.DetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<FeedbackDto.DetailResponse>>,
                    response: Response<ApiResponse<FeedbackDto.DetailResponse>>
                ) {
                    setLoading(false)
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0) {
                        body.data?.let { detail ->
                            displayFeedbackDetail(detail)
                        } ?: showError("数据为空")
                    } else {
                        showError(body?.message ?: "加载失败")
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<FeedbackDto.DetailResponse>>,
                    t: Throwable
                ) {
                    setLoading(false)
                    val errorMsg = when (t) {
                        is UnknownHostException -> getString(R.string.network_unavailable)
                        is SocketTimeoutException -> getString(R.string.network_timeout)
                        else -> getString(R.string.network_error)
                    }
                    showError(errorMsg)
                }
            })
    }

    /**
     * 显示反馈详情
     */
    private fun displayFeedbackDetail(detail: FeedbackDto.DetailResponse) {
        binding.tvFeedbackType.text = getTypeLabel(detail.type)
        binding.tvFeedbackTitle.text = detail.title
        binding.tvFeedbackContent.text = detail.content

        binding.tvFeedbackStatus.text = getStatusLabel(detail.status)
        binding.tvFeedbackStatus.setBackgroundResource(getStatusBackground(detail.status))
        binding.tvFeedbackTime.text = formatDate(detail.createdAt)

        val hasReply = !detail.reply.isNullOrBlank()
        binding.layoutReply.isVisible = hasReply
        if (hasReply) {
            binding.tvFeedbackReply.text = detail.reply
        }
    }

    /**
     * 获取类型标签
     */
    private fun getTypeLabel(type: String): String {
        return when (type) {
            "bug" -> getString(R.string.feedback_type_bug)
            "feature" -> getString(R.string.feedback_type_feature)
            "other" -> getString(R.string.feedback_type_other)
            else -> type
        }
    }

    /**
     * 获取状态标识
     */
    private fun getStatusLabel(status: String): String {
        return when (status) {
            "pending" -> getString(R.string.feedback_status_pending)
            "processing" -> "处理中"
            "replied", "resolved" -> getString(R.string.feedback_status_replied)
            "closed" -> getString(R.string.feedback_status_closed)
            else -> status
        }
    }

    private fun getStatusBackground(status: String): Int {
        return when (status) {
            "pending" -> R.drawable.bg_feedback_status_pending
            "replied", "resolved" -> R.drawable.bg_feedback_status_replied
            "closed" -> R.drawable.bg_feedback_status_closed
            else -> R.drawable.bg_feedback_status_pending
        }
    }

    private fun formatDate(dateString: String?): String {
        if (dateString.isNullOrBlank()) return ""
        return try {
            val parsed = isoFormat.parse(dateString)
            if (parsed != null) {
                displayFormat.format(parsed)
            } else {
                dateString
            }
        } catch (e: Exception) {
            dateString
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.isVisible = loading
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}

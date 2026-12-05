package com.example.lumiscan.ui.activity

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.FeedbackDto
import com.example.lumiscan.databinding.ActivityFeedbackHistoryBinding
import com.example.lumiscan.ui.adapter.FeedbackHistoryAdapter
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 历史反馈页面
 */
class FeedbackHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFeedbackHistoryBinding
    private val feedbackApi = RetrofitClient.getInstance().getFeedbackApi()
    private lateinit var adapter: FeedbackHistoryAdapter
    private val feedbackList = mutableListOf<FeedbackDto.FeedbackItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        binding = ActivityFeedbackHistoryBinding.inflate(layoutInflater)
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
        setupRecyclerView()
        loadFeedbackList()
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener { finish() }
    }

    private fun setupRecyclerView() {
        adapter = FeedbackHistoryAdapter(feedbackList) { feedbackItem ->
            // 跳转到反馈详情页
            openFeedbackDetail(feedbackItem.id)
        }

        binding.rvFeedbackList.layoutManager = LinearLayoutManager(this)
        binding.rvFeedbackList.adapter = adapter
    }

    /**
     * 打开反馈详情页面
     */
    private fun openFeedbackDetail(feedbackId: Long) {
        val intent = Intent(this, FeedbackDetailActivity::class.java)
        intent.putExtra(FeedbackDetailActivity.EXTRA_FEEDBACK_ID, feedbackId)
        startActivity(intent)
    }

    private fun loadFeedbackList() {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "登录状态已失效，请重新登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setLoading(true)
        feedbackApi.getFeedbackList("Bearer $token")
            .enqueue(object : Callback<ApiResponse<FeedbackDto.ListResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<FeedbackDto.ListResponse>>,
                    response: Response<ApiResponse<FeedbackDto.ListResponse>>
                ) {
                    setLoading(false)
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0) {
                        val list = body.data?.list ?: emptyList()
                        updateFeedbackList(list)
                    } else {
                        showError(body?.message ?: getString(R.string.feedback_load_failed))
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<FeedbackDto.ListResponse>>,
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

    private fun updateFeedbackList(list: List<FeedbackDto.FeedbackItem>) {
        feedbackList.clear()
        feedbackList.addAll(list)
        adapter.notifyDataSetChanged()

        // 更新统计数据
        val totalCount = list.size
        val pendingCount = list.count { it.status == "pending" }
        val repliedCount = list.count { it.status == "replied" || it.status == "resolved" }

        binding.tvTotalCount.text = totalCount.toString()
        binding.tvPendingCount.text = pendingCount.toString()
        binding.tvRepliedCount.text = repliedCount.toString()

        // 显示/隐藏空状态
        val isEmpty = list.isEmpty()
        binding.layoutEmpty.isVisible = isEmpty
        binding.rvFeedbackList.isVisible = !isEmpty
    }

    private fun setLoading(loading: Boolean) {
        binding.progressBar.isVisible = loading
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        binding.layoutEmpty.isVisible = true
        binding.rvFeedbackList.isVisible = false
    }
}

package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.FeedbackDto
import com.example.lumiscan.databinding.ItemFeedbackHistoryBinding
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 历史反馈列表适配器
 */
class FeedbackHistoryAdapter(
    private val feedbackList: List<FeedbackDto.FeedbackItem>,
    private val onItemClick: (FeedbackDto.FeedbackItem) -> Unit
) : RecyclerView.Adapter<FeedbackHistoryAdapter.FeedbackViewHolder>() {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FeedbackViewHolder {
        val binding = ItemFeedbackHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FeedbackViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FeedbackViewHolder, position: Int) {
        holder.bind(feedbackList[position])
    }

    override fun getItemCount(): Int = feedbackList.size

    inner class FeedbackViewHolder(
        private val binding: ItemFeedbackHistoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FeedbackDto.FeedbackItem) {
            binding.tvFeedbackTitle.text = item.title

            // 设置反馈类型
            val typeLabel = getTypeLabel(item.type)
            binding.tvType.text = typeLabel
            binding.ivTypeIcon.setImageResource(getTypeIcon(item.type))

            // 设置状态
            val statusLabel = getStatusLabel(item.status)
            binding.tvStatus.text = statusLabel
            binding.tvStatus.setBackgroundResource(getStatusBackground(item.status))

            // 设置时间
            binding.tvCreatedAt.text = formatDate(item.createdAt)

            // 显示回复指示器（如果已回复）
            val hasReply = item.status == "replied" || item.status == "resolved"
            binding.layoutReplyIndicator.isVisible = hasReply

            // 点击事件
            binding.root.setOnClickListener {
                onItemClick(item)
            }
        }

        private fun getTypeLabel(type: String?): String {
            return when (type) {
                "bug" -> binding.root.context.getString(R.string.feedback_type_bug)
                "feature" -> binding.root.context.getString(R.string.feedback_type_feature)
                "other" -> binding.root.context.getString(R.string.feedback_type_other)
                else -> type ?: ""
            }
        }

        private fun getTypeIcon(type: String?): Int {
            return when (type) {
                "bug" -> R.drawable.ic_feedback_bug
                "feature" -> R.drawable.ic_feedback_feature
                "other" -> R.drawable.ic_feedback_other
                else -> R.drawable.ic_feedback_other
            }
        }

        private fun getStatusLabel(status: String): String {
            return when (status) {
                "pending" -> binding.root.context.getString(R.string.feedback_status_pending)
                "replied", "resolved" -> binding.root.context.getString(R.string.feedback_status_replied)
                "closed" -> binding.root.context.getString(R.string.feedback_status_closed)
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
            if (dateString.isNullOrBlank()) {
                return ""
            }

            return try {
                // 尝试解析 ISO 8601 格式的日期
                val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
                val date = isoFormat.parse(dateString)
                if (date != null) {
                    dateFormat.format(date)
                } else {
                    dateString
                }
            } catch (e: Exception) {
                // 如果解析失败，尝试直接显示
                dateString
            }
        }
    }
}

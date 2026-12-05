package com.example.lumiscan.ui.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.PaymentDto
import com.example.lumiscan.databinding.ActivityOrderHistoryBinding
import com.example.lumiscan.databinding.ItemOrderBinding
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 购买记录 - 订单列表页面
 */
class OrderHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderHistoryBinding
    private val paymentApi = RetrofitClient.getInstance().paymentApi
    private val orderAdapter = OrderAdapter()

    private var currentPage = 1
    private val pageSize = 20
    private var hasMoreData = true
    private var isLoadingMore = false

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, OrderHistoryActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        binding = ActivityOrderHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupViews()
        loadOrders()
    }

    override fun onResume() {
        super.onResume()
        orderAdapter.notifyDataSetChanged()
    }

    private fun setupViews() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnRetry.setOnClickListener { loadOrders() }

        binding.recyclerView.apply {
            layoutManager = LinearLayoutManager(this@OrderHistoryActivity)
            adapter = orderAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    super.onScrolled(recyclerView, dx, dy)
                    val lm = recyclerView.layoutManager as LinearLayoutManager
                    val visibleItemCount = lm.childCount
                    val totalItemCount = lm.itemCount
                    val firstVisible = lm.findFirstVisibleItemPosition()

                    if (!isLoadingMore && hasMoreData) {
                        if (visibleItemCount + firstVisible >= totalItemCount - 2
                            && firstVisible >= 0
                        ) {
                            loadMoreOrders()
                        }
                    }
                }
            })
        }

        orderAdapter.onCopyClick = { order ->
            copyToClipboard(order.orderNo)
        }
        orderAdapter.onManageClick = { order ->
            AutoRenewalManagementActivity.start(
                context = this@OrderHistoryActivity,
                productName = order.productName,
                expireDate = order.displayExpireDate,
                nextChargeDate = order.displayExpireDate,
                orderNo = order.orderNo,
                price = order.displayPrice
            )
        }
    }

    private fun loadOrders() {
        currentPage = 1
        hasMoreData = true
        showLoading()

        val token = SessionManager.token(this) ?: run {
            showError("请先登录")
            return
        }

        paymentApi.getOrders(
            authorization = "Bearer $token",
            page = currentPage,
            pageSize = pageSize,
            orderState = "succeeded"
        ).enqueue(object : Callback<ApiResponse<PaymentDto.OrderListResponse>> {
            override fun onResponse(
                call: Call<ApiResponse<PaymentDto.OrderListResponse>>,
                response: Response<ApiResponse<PaymentDto.OrderListResponse>>
            ) {
                val body = response.body()
                if (response.isSuccessful && body?.code == 0 && body.data != null) {
                    val orders = body.data.list
                    if (orders.isNullOrEmpty()) {
                        showEmpty()
                    } else {
                        orderAdapter.setData(orders)
                        hasMoreData = orders.size >= pageSize && orders.size < body.data.total
                        showContent()
                    }
                } else {
                    showError(body?.message ?: "加载失败")
                }
            }

            override fun onFailure(call: Call<ApiResponse<PaymentDto.OrderListResponse>>, t: Throwable) {
                showError(t.message ?: "网络错误")
            }
        })
    }

    private fun loadMoreOrders() {
        if (isLoadingMore || !hasMoreData) return
        isLoadingMore = true

        val token = SessionManager.token(this) ?: return
        val nextPage = currentPage + 1

        paymentApi.getOrders(
            authorization = "Bearer $token",
            page = nextPage,
            pageSize = pageSize,
            orderState = "succeeded"
        ).enqueue(object : Callback<ApiResponse<PaymentDto.OrderListResponse>> {
            override fun onResponse(
                call: Call<ApiResponse<PaymentDto.OrderListResponse>>,
                response: Response<ApiResponse<PaymentDto.OrderListResponse>>
            ) {
                isLoadingMore = false
                val body = response.body()
                if (response.isSuccessful && body?.code == 0 && body.data != null) {
                    val orders = body.data.list
                    if (!orders.isNullOrEmpty()) {
                        orderAdapter.addData(orders)
                        currentPage = nextPage
                        hasMoreData = orders.size >= pageSize &&
                                orderAdapter.itemCount < body.data.total
                    } else {
                        hasMoreData = false
                    }
                }
            }

            override fun onFailure(call: Call<ApiResponse<PaymentDto.OrderListResponse>>, t: Throwable) {
                isLoadingMore = false
            }
        })
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("订单号", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "已复制订单号", Toast.LENGTH_SHORT).show()
    }

    private fun showLoading() {
        binding.loadingView.isVisible = true
        binding.recyclerView.isVisible = false
        binding.emptyView.isVisible = false
        binding.errorView.isVisible = false
    }

    private fun showContent() {
        binding.loadingView.isVisible = false
        binding.recyclerView.isVisible = true
        binding.emptyView.isVisible = false
        binding.errorView.isVisible = false
    }

    private fun showEmpty() {
        binding.loadingView.isVisible = false
        binding.recyclerView.isVisible = false
        binding.emptyView.isVisible = true
        binding.errorView.isVisible = false
    }

    private fun showError(message: String) {
        binding.loadingView.isVisible = false
        binding.recyclerView.isVisible = false
        binding.emptyView.isVisible = false
        binding.errorView.isVisible = true
        binding.tvErrorMessage.text = message
    }
}

/**
 * 订单列表适配器
 */
class OrderAdapter : RecyclerView.Adapter<OrderAdapter.OrderViewHolder>() {

    private val orders = mutableListOf<PaymentDto.Order>()
    var onCopyClick: ((PaymentDto.Order) -> Unit)? = null
    var onManageClick: ((PaymentDto.Order) -> Unit)? = null

    fun setData(data: List<PaymentDto.Order>) {
        orders.clear()
        orders.addAll(data)
        notifyDataSetChanged()
    }

    fun addData(data: List<PaymentDto.Order>) {
        val startPosition = orders.size
        orders.addAll(data)
        notifyItemRangeInserted(startPosition, data.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OrderViewHolder {
        val binding = ItemOrderBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return OrderViewHolder(binding)
    }

    override fun onBindViewHolder(holder: OrderViewHolder, position: Int) {
        holder.bind(orders[position])
    }

    override fun getItemCount() = orders.size

    inner class OrderViewHolder(
        private val binding: ItemOrderBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val handler = Handler(Looper.getMainLooper())

        fun bind(order: PaymentDto.Order) {
            binding.apply {
                tvPurchaseDate.text = order.displayPurchaseDate
                tvOrderState.text = order.orderStateText
                tvOrderState.setTextColor(
                    if (order.isSuccessful) 0xFFFF6B35.toInt() else 0xFF999999.toInt()
                )
                tvProductName.text = order.productName
                tvPrice.text = order.displayPrice
                tvPayTime.text = order.displayPayTime

                val expireDate = order.displayExpireDate
                if (expireDate != "-") {
                    tvExpireLabel.visibility = View.VISIBLE
                    tvExpireDate.visibility = View.VISIBLE
                    tvExpireDate.text = expireDate
                } else {
                    tvExpireLabel.visibility = View.GONE
                    tvExpireDate.visibility = View.GONE
                }

                tvOrderNo.text = order.orderNo
                val canManageAutoRenew = order.isAutoRenewableMonthlyOrder
                val cancelled = AutoRenewalManagementActivity.isCancelled(root.context, order.orderNo)
                layoutAutoRenew.isVisible = canManageAutoRenew
                if (canManageAutoRenew) {
                    tvAutoRenewStatus.text = if (cancelled) "已取消" else "已开启"
                    tvAutoRenewStatus.setBackgroundResource(
                        if (cancelled) R.drawable.bg_auto_renew_badge_off else R.drawable.bg_auto_renew_badge_on
                    )
                    tvAutoRenewStatus.setTextColor(
                        if (cancelled) 0xFF7A8294.toInt() else 0xFF30B566.toInt()
                    )
                    tvNextChargeDate.text = expireDate
                    layoutNextCharge.isVisible = !cancelled
                    btnManageAutoRenew.isVisible = !cancelled
                    btnManageAutoRenew.setOnClickListener {
                        onManageClick?.invoke(order)
                    }
                } else {
                    layoutNextCharge.isVisible = false
                    btnManageAutoRenew.setOnClickListener(null)
                }

                btnCopy.setOnClickListener {
                    onCopyClick?.invoke(order)
                    tvCopied.visibility = View.VISIBLE
                    handler.removeCallbacksAndMessages(null)
                    handler.postDelayed({
                        tvCopied.visibility = View.GONE
                    }, 1500)
                }
            }
        }
    }
}

private val PaymentDto.Order.isAutoRenewableMonthlyOrder: Boolean
    get() {
        if (!isSuccessful) return false
        if (product?.metadata?.isNonRenewing == true) return false
        val period = product?.period.orEmpty()
        if (period == "month") return true
        return productName.contains("连续包月") || productName.contains("包月")
    }

package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.PaymentDto
import com.example.lumiscan.data.remote.dto.SubscriptionDto
import com.example.lumiscan.ui.adapter.SubscriptionProductAdapter
import com.example.lumiscan.analytics.events.PayEvents
import com.example.lumiscan.analytics.enums.PaymentMethod
import com.example.lumiscan.analytics.enums.PlanType
import com.example.lumiscan.analytics.enums.TriggerReason
import com.example.lumiscan.util.AlipayHelper
import com.example.lumiscan.wxapi.WXPayEntryActivity
import com.tencent.mm.opensdk.modelpay.PayReq
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.text.SimpleDateFormat
import java.util.*

class VipUpgradeDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "VipUpgradeDialog"
        const val ACTION_VIP_STATUS_CHANGED = "com.example.lumiscan.VIP_STATUS_CHANGED"

        fun newInstance() = VipUpgradeDialog()
    }

    private val subscriptionApi = RetrofitClient.getInstance().getSubscriptionApi()
    private val paymentApi = RetrofitClient.getInstance().paymentApi
    private var products = listOf<SubscriptionDto.Product>()
    private var selectedProduct: SubscriptionDto.Product? = null
    private var paymentMethod = "wechat" // alipay or wechat，默认微信

    // 微信API
    private lateinit var wxApi: IWXAPI

    // 当前订单ID，用于查询支付结果
    private var currentOrderId: Long? = null

    // Views
    private lateinit var rvProducts: RecyclerView
    private lateinit var layoutProductsSkeleton: LinearLayout
    private lateinit var productAdapter: SubscriptionProductAdapter
    private lateinit var btnSubscribe: Button
    private lateinit var cbAgreement: CheckBox
    private lateinit var tvAgreement: TextView
    private lateinit var ivClose: ImageView
    private lateinit var tvRenewalInfo: TextView

    private lateinit var llMoreFeatures: LinearLayout
    private lateinit var llExpandTrigger: LinearLayout
    private lateinit var tvExpandHint: TextView

    private lateinit var rlPayAlipay: RelativeLayout
    private lateinit var rlPayWechat: RelativeLayout
    private lateinit var ivAlipayCheck: ImageView
    private lateinit var ivWechatCheck: ImageView

    private val countdownHandler = Handler(Looper.getMainLooper())
    private var isPaywallLoading = true
    
    // 支付结果广播接收器
    private val payResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!canUpdateUi()) return
            if (intent?.action == WXPayEntryActivity.ACTION_WECHAT_PAY_RESULT) {
                val resultCode = intent.getIntExtra(WXPayEntryActivity.EXTRA_PAY_RESULT_CODE, -1)
                val errorStr = intent.getStringExtra(WXPayEntryActivity.EXTRA_PAY_ERROR_STR)
                handleWechatPayResult(resultCode, errorStr)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 初始化微信API
        wxApi = WXAPIFactory.createWXAPI(requireContext(), BuildConfig.WX_APP_ID, true)
        wxApi.registerApp(BuildConfig.WX_APP_ID)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            bottomSheet?.let {
                 val behavior = BottomSheetBehavior.from(it)
                 behavior.skipCollapsed = true
                 behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_vip_upgrade, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupListeners()
        updateProductLoadingState(true)
        loadPaywallConfig()
        registerPayResultReceiver()

        // 埋点：查看订阅页/付费墙
        context?.let { ctx ->
            PayEvents.trackPaywallView(ctx, "home_vip_card", TriggerReason.MANUAL_CLICK)
        }
    }

    private fun registerPayResultReceiver() {
        val filter = IntentFilter(WXPayEntryActivity.ACTION_WECHAT_PAY_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requireContext().registerReceiver(payResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            requireContext().registerReceiver(payResultReceiver, filter)
        }
    }

    private fun initViews(view: View) {
        rvProducts = view.findViewById(R.id.rv_products)
        layoutProductsSkeleton = view.findViewById(R.id.layout_products_skeleton)
        btnSubscribe = view.findViewById(R.id.btn_subscribe)
        cbAgreement = view.findViewById(R.id.cb_agreement)
        tvAgreement = view.findViewById(R.id.tv_agreement)
        ivClose = view.findViewById(R.id.iv_close)
        tvRenewalInfo = view.findViewById(R.id.tv_renewal_info)

        llMoreFeatures = view.findViewById(R.id.ll_more_features)
        llExpandTrigger = view.findViewById(R.id.ll_expand_trigger)
        tvExpandHint = view.findViewById(R.id.tv_expand_hint)

        rlPayAlipay = view.findViewById(R.id.rl_pay_alipay)
        rlPayWechat = view.findViewById(R.id.rl_pay_wechat)
        ivAlipayCheck = view.findViewById(R.id.iv_alipay_check)
        ivWechatCheck = view.findViewById(R.id.iv_wechat_check)

        // Initialize RecyclerView
        productAdapter = SubscriptionProductAdapter { item ->
            val product = item.product
            selectedProduct = product
            updateSubscribeButton(item)
            // 埋点：选择套餐
            val planType = mapPeriodToPlanType(product.period)
            context?.let { ctx ->
                PayEvents.trackPlanSelect(
                    ctx,
                    product.productId ?: "unknown",
                    planType,
                    product.priceCents ?: 0
                )
            }
        }
        rvProducts.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        rvProducts.adapter = productAdapter

        // Default agreement checked
        cbAgreement.isChecked = true

        // 默认选中微信支付
        updatePaymentMethod("wechat")
        btnSubscribe.text = "正在加载套餐..."
        btnSubscribe.isEnabled = false
        view.doOnLayout {
            adjustPaymentDividerWidth(view)
        }
    }

    private fun adjustPaymentDividerWidth(rootView: View) {
        val divider = rootView.findViewById<View>(R.id.view_payment_divider) ?: return
        val parentWidth = (divider.parent as? View)?.width ?: return
        if (parentWidth <= 0) return

        val baseMargin = (16 * resources.displayMetrics.density).toInt()
        val extraInset = (parentWidth * 0.025f).toInt()
        val targetMargin = baseMargin + extraInset
        val layoutParams = divider.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        layoutParams.marginStart = targetMargin
        layoutParams.marginEnd = targetMargin
        divider.layoutParams = layoutParams
    }

    private fun setupListeners() {
        ivClose.setOnClickListener { dismiss() }

        cbAgreement.setOnCheckedChangeListener { _, isChecked ->
            btnSubscribe.isEnabled = isChecked && selectedProduct != null
        }

        tvAgreement.setOnClickListener {
            VipAgreementBottomSheetDialog.show(parentFragmentManager)
        }

        btnSubscribe.setOnClickListener {
            val product = selectedProduct
            if (product != null) {
                startSubscription(product)
            }
        }

        rlPayAlipay.setOnClickListener { updatePaymentMethod("alipay") }
        rlPayWechat.setOnClickListener { updatePaymentMethod("wechat") }

        llExpandTrigger.setOnClickListener {
            if (llMoreFeatures.isVisible) {
                llMoreFeatures.visibility = View.GONE
                tvExpandHint.text = "点击查看更多"
            } else {
                llMoreFeatures.visibility = View.VISIBLE
                tvExpandHint.text = "收起"
            }
        }
    }

    private fun updateSubscribeButton(item: SubscriptionProductAdapter.SubscriptionCardItem) {
        btnSubscribe.text = "${item.product.displayPrice} 开通会员"
        btnSubscribe.isEnabled = cbAgreement.isChecked
        updateRenewalInfo(item)
    }

    private fun updatePaymentMethod(method: String) {
        paymentMethod = method
        if (method == "alipay") {
            ivAlipayCheck.setImageResource(R.drawable.radiobutton_checked_ic)
            ivWechatCheck.setImageResource(R.drawable.ic_radio_button_unchecked)
        } else {
            ivAlipayCheck.setImageResource(R.drawable.ic_radio_button_unchecked)
            ivWechatCheck.setImageResource(R.drawable.radiobutton_checked_ic)
        }
    }

    private fun loadPaywallConfig() {
        subscriptionApi.getPaywallConfig(osType = "android")
            .enqueue(object : Callback<ApiResponse<SubscriptionDto.PaywallResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<SubscriptionDto.PaywallResponse>>,
                    response: Response<ApiResponse<SubscriptionDto.PaywallResponse>>
                ) {
                    if (!canUpdateUi()) return
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0) {
                        products = body.data?.products ?: emptyList()
                        if (products.isEmpty()) {
                            useDefaultProducts()
                        } else {
                            displayProducts()
                        }
                    } else {
                        useDefaultProducts()
                    }
                    updateProductLoadingState(false)
                }

                override fun onFailure(call: Call<ApiResponse<SubscriptionDto.PaywallResponse>>, t: Throwable) {
                    if (!canUpdateUi()) return
                    useDefaultProducts()
                    updateProductLoadingState(false)
                }
            })
    }

    private fun displayProducts() {
        if (!canUpdateUi()) return
        // Sort products if needed, matching Activity logic
        val sortedProducts = products.sortedBy { product ->
            product.sortOrder ?: when (product.period) {
                "month" -> 100
                "quarter" -> 200
                "year" -> 300
                else -> 400
            }
        }
        productAdapter.setProducts(sortedProducts)

        // Select first product by default
        sortedProducts.firstOrNull()?.let { firstProduct ->
            selectedProduct = firstProduct
            updateSubscribeButton(SubscriptionProductAdapter.SubscriptionCardItem(product = firstProduct))
        }
        updateProductLoadingState(false)
    }

    private fun updateRenewalInfo(item: SubscriptionProductAdapter.SubscriptionCardItem) {
        val renewalText = SubscriptionDto.DEFAULT_RENEWAL_DESCRIPTION

        if (renewalText.isNullOrBlank()) {
            tvRenewalInfo.visibility = View.GONE
        } else {
            tvRenewalInfo.text = renewalText
            tvRenewalInfo.visibility = View.VISIBLE
        }
    }

    private fun updateProductLoadingState(loading: Boolean) {
        if (!isAdded || view == null) return
        isPaywallLoading = loading
        layoutProductsSkeleton.visibility = if (loading) View.VISIBLE else View.GONE
        rvProducts.visibility = if (loading) View.INVISIBLE else View.VISIBLE
        if (loading) {
            btnSubscribe.text = "正在加载套餐..."
            btnSubscribe.isEnabled = false
        } else {
            resetButtonState()
        }
    }

    /**
     * 开始订阅支付流程
     */
    private fun startSubscription(product: SubscriptionDto.Product) {
        val ctx = context ?: return
        val token = SessionManager.token(ctx)
        if (token.isNullOrBlank()) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }

        // 埋点：点击支付按钮
        val method = if (paymentMethod == "wechat") PaymentMethod.WECHAT else PaymentMethod.ALIPAY
        PayEvents.trackPurchaseClick(
            ctx,
            product.productId ?: "unknown",
            method
        )

        // 禁用按钮防止重复点击
        btnSubscribe.isEnabled = false
        btnSubscribe.text = "正在创建订单..."

        when (paymentMethod) {
            "wechat" -> createWechatPayOrder(product, token)
            "alipay" -> createAlipayOrder(product, token)
            else -> {
                Toast.makeText(context, "请选择支付方式", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
        }
    }

    /**
     * 创建微信支付订单
     */
    private fun createWechatPayOrder(product: SubscriptionDto.Product, token: String) {
        // 检查微信是否已安装
        if (!wxApi.isWXAppInstalled) {
            Toast.makeText(context, "请先安装微信", Toast.LENGTH_SHORT).show()
            resetButtonState()
            return
        }

        val request = PaymentDto.CreateOrderRequest(
            productId = product.id,
            payChannel = "wechat",
            appType = "app",
            offerId = product.activeOffer?.id?.takeIf { it != 0 },
            description = product.name
        )

        Log.d(TAG, "Creating wechat pay order for product: ${product.id}, offerId: ${request.offerId}")

        paymentApi.createPaymentOrder("Bearer $token", request)
            .enqueue(object : Callback<ApiResponse<PaymentDto.WechatPayData>> {
                override fun onResponse(
                    call: Call<ApiResponse<PaymentDto.WechatPayData>>,
                    response: Response<ApiResponse<PaymentDto.WechatPayData>>
                ) {
                    if (!canUpdateUi()) return
                    val body = response.body()
                    Log.d(TAG, "Create order response: code=${body?.code}, message=${body?.message}")

                    if (response.isSuccessful && body?.code == 0 && body.data != null) {
                        val payData = body.data

                        if (payData.hasWechatPayParams()) {
                            currentOrderId = payData.orderId
                            invokeWechatPay(payData)
                        } else {
                            Log.e(TAG, "payData is null or incomplete: $payData")
                            Toast.makeText(context, "支付参数错误", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                    } else {
                        val errorMsg = body?.message ?: "创建订单失败"
                        Log.e(TAG, "Create order failed: $errorMsg")
                        Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
                        resetButtonState()
                    }
                }

                override fun onFailure(call: Call<ApiResponse<PaymentDto.WechatPayData>>, t: Throwable) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Create order error", t)
                    Toast.makeText(context, "网络错误：${t.message}", Toast.LENGTH_SHORT).show()
                    resetButtonState()
                }
            })
    }

    /**
     * 调起微信支付
     */
    private fun invokeWechatPay(params: PaymentDto.WechatPayData) {
        if (!canUpdateUi()) return
        Log.d(TAG, "Invoking wechat pay with params: appId=${params.appId}, partnerId=${params.partnerId}")

        // 埋点：开始支付（调用SDK）
        selectedProduct?.let { product ->
            context?.let { ctx ->
                PayEvents.trackPurchaseStart(
                    ctx,
                    product.productId ?: "unknown",
                    PaymentMethod.WECHAT
                )
            }
        }

        val payReq = PayReq().apply {
            appId = params.appId
            partnerId = params.partnerId
            prepayId = params.prepayId
            packageValue = params.packageValue ?: "Sign=WXPay"
            nonceStr = params.nonceStr
            timeStamp = params.timeStamp
            sign = params.sign
        }

        btnSubscribe.text = "正在调起微信..."

        val result = wxApi.sendReq(payReq)
        Log.d(TAG, "WXApi sendReq result: $result")

        if (!result) {
            Toast.makeText(context, "调起微信支付失败", Toast.LENGTH_SHORT).show()
            resetButtonState()
        }
        // 如果成功，等待广播回调
    }

    /**
     * 创建支付宝支付订单
     * 使用 JsonObject 解析以处理嵌套结构
     */
    private fun createAlipayOrder(product: SubscriptionDto.Product, token: String) {
        val request = PaymentDto.CreateOrderRequest(
            productId = product.id,
            payChannel = "alipay",
            appType = "app",
            offerId = product.activeOffer?.id?.takeIf { it != 0 },
            description = product.name
        )

        Log.d(TAG, "Creating alipay order for product: ${product.id}, offerId: ${request.offerId}")

        paymentApi.createAlipayOrder("Bearer $token", request)
            .enqueue(object : Callback<com.google.gson.JsonObject> {
                override fun onResponse(
                    call: Call<com.google.gson.JsonObject>,
                    response: Response<com.google.gson.JsonObject>
                ) {
                    if (!canUpdateUi()) return
                    val body = response.body()
                    Log.d(TAG, "Create alipay order response: $body")

                    if (response.isSuccessful && body != null) {
                        try {
                            val code = body.get("code")?.asInt ?: -1
                            if (code == 0) {
                                // 解析嵌套的 data 结构
                                val outerData = body.getAsJsonObject("data")
                                val innerData = outerData?.getAsJsonObject("data") ?: outerData

                                val orderId = innerData?.get("orderId")?.asLong
                                // 支持两种字段名：order_string 和 orderString
                                val orderString = innerData?.get("order_string")?.asString
                                    ?: innerData?.get("orderString")?.asString

                                Log.d(TAG, "Parsed orderId=$orderId, orderString length=${orderString?.length}")

                                if (!orderString.isNullOrBlank()) {
                                    currentOrderId = orderId
                                    invokeAlipay(orderString)
                                } else {
                                    Log.e(TAG, "Alipay orderString is null or empty")
                                    Toast.makeText(context, "支付参数错误", Toast.LENGTH_SHORT).show()
                                    resetButtonState()
                                }
                            } else {
                                val message = body.get("message")?.asString ?: "创建订单失败"
                                Log.e(TAG, "Create alipay order failed: code=$code, message=$message")
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                resetButtonState()
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Parse alipay response error", e)
                            Toast.makeText(context, "解析响应失败", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                    } else {
                        Log.e(TAG, "Create alipay order failed: response not successful")
                        Toast.makeText(context, "创建订单失败", Toast.LENGTH_SHORT).show()
                        resetButtonState()
                    }
                }

                override fun onFailure(call: Call<com.google.gson.JsonObject>, t: Throwable) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Create alipay order error", t)
                    Toast.makeText(context, "网络错误：${t.message}", Toast.LENGTH_SHORT).show()
                    resetButtonState()
                }
            })
    }

    /**
     * 调起支付宝支付
     */
    private fun invokeAlipay(orderInfo: String) {
        val activity = activity
        if (activity == null) {
            Log.e(TAG, "Activity is null, cannot invoke Alipay")
            resetButtonState()
            return
        }

        // 埋点：开始支付（调用SDK）
        selectedProduct?.let { product ->
            context?.let { ctx ->
                PayEvents.trackPurchaseStart(
                    ctx,
                    product.productId ?: "unknown",
                    PaymentMethod.ALIPAY
                )
            }
        }

        Log.d(TAG, "Invoking Alipay with orderInfo length: ${orderInfo.length}")
        btnSubscribe.text = "正在调起支付宝..."

        AlipayHelper.pay(activity, orderInfo, object : AlipayHelper.AlipayCallback {
            override fun onSuccess(resultInfo: String?) {
                Log.d(TAG, "Alipay payment success")
                if (!canUpdateUi()) return

                // 埋点：开始验证收据
                currentOrderId?.let { orderId ->
                    context?.let { ctx ->
                        PayEvents.trackReceiptVerifyStart(ctx, orderId)
                    }
                }

                // 支付成功，查询订单确认
                Toast.makeText(context, "支付成功", Toast.LENGTH_SHORT).show()
                queryOrderAndFinish()
            }

            override fun onCancel() {
                Log.d(TAG, "Alipay payment cancelled")
                if (!canUpdateUi()) return

                // 埋点：取消支付
                selectedProduct?.let { product ->
                    context?.let { ctx ->
                        PayEvents.trackPurchaseCancel(
                            ctx,
                            product.productId ?: "unknown",
                            PaymentMethod.ALIPAY
                        )
                    }
                }

                Toast.makeText(context, "已取消支付", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }

            override fun onFailure(errorCode: String?, errorMsg: String?) {
                Log.e(TAG, "Alipay payment failed: code=$errorCode, msg=$errorMsg")
                if (!canUpdateUi()) return

                // 埋点：支付失败
                selectedProduct?.let { product ->
                    context?.let { ctx ->
                        PayEvents.trackPurchaseFail(
                            ctx,
                            product.productId ?: "unknown",
                            errorCode,
                            errorMsg,
                            PaymentMethod.ALIPAY
                        )
                    }
                }

                Toast.makeText(context, errorMsg ?: "支付失败", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
        })
    }

    /**
     * 处理微信支付结果
     */
    private fun handleWechatPayResult(resultCode: Int, errorStr: String?) {
        if (!canUpdateUi()) return
        Log.d(TAG, "handleWechatPayResult: resultCode=$resultCode, errorStr=$errorStr")

        when (resultCode) {
            WXPayEntryActivity.PAY_RESULT_SUCCESS -> {
                // 埋点：开始验证收据
                currentOrderId?.let { orderId ->
                    context?.let { ctx ->
                        PayEvents.trackReceiptVerifyStart(ctx, orderId)
                    }
                }

                // 支付成功，查询订单确认
                Toast.makeText(context, "支付成功", Toast.LENGTH_SHORT).show()
                queryOrderAndFinish()
            }
            WXPayEntryActivity.PAY_RESULT_CANCEL -> {
                // 埋点：取消支付
                selectedProduct?.let { product ->
                    context?.let { ctx ->
                        PayEvents.trackPurchaseCancel(
                            ctx,
                            product.productId ?: "unknown",
                            PaymentMethod.WECHAT
                        )
                    }
                }

                Toast.makeText(context, "已取消支付", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
            else -> {
                // 埋点：支付失败
                selectedProduct?.let { product ->
                    context?.let { ctx ->
                        PayEvents.trackPurchaseFail(
                            ctx,
                            product.productId ?: "unknown",
                            resultCode.toString(),
                            errorStr,
                            PaymentMethod.WECHAT
                        )
                    }
                }

                Toast.makeText(context, errorStr ?: "支付失败", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
        }
    }

    // 轮询相关
    private var pollCount = 0
    private val maxPollCount = 10  // 最多轮询10次
    private val pollInterval = 2000L  // 每2秒轮询一次

    /**
     * 查询订单状态并完成
     */
    private fun queryOrderAndFinish() {
        pollCount = 0
        btnSubscribe.text = "正在确认支付结果..."
        pollOrderStatus()
    }

    /**
     * 轮询订单状态
     */
    private fun pollOrderStatus() {
        val orderId = currentOrderId
        val ctx = context ?: return
        val token = SessionManager.token(ctx)

        if (orderId == null || token.isNullOrBlank()) {
            // 无法查询，直接刷新用户状态
            onPaymentSuccess()
            return
        }

        pollCount++
        Log.d(TAG, "Polling order status, attempt: $pollCount")

        paymentApi.getOrderStatus("Bearer $token", orderId)
            .enqueue(object : Callback<ApiResponse<PaymentDto.OrderStatusResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<PaymentDto.OrderStatusResponse>>,
                    response: Response<ApiResponse<PaymentDto.OrderStatusResponse>>
                ) {
                    if (!canUpdateUi()) return

                    val body = response.body()
                    val orderData = body?.data
                    val orderState = orderData?.orderState
                    Log.d(TAG, "Order state: $orderState")

                    when (orderState) {
                        "succeeded" -> {
                            // 支付已确认成功，立即更新VIP状态
                            orderData.user?.let { userVip ->
                                Log.d(TAG, "Updating VIP status from order response: level=${userVip.vipLevel}, expire=${userVip.vipExpireTime}")
                                context?.let { ctx ->
                                    SessionManager.updateVipStatus(ctx, userVip.vipLevel, userVip.vipExpireTime)
                                }
                            }
                            onPaymentSuccess()
                        }
                        "in_progress" -> {
                            // 还在处理中，继续轮询
                            if (pollCount < maxPollCount) {
                                countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                            } else {
                                // 达到最大轮询次数，认为支付成功（后台会异步处理）
                                Log.d(TAG, "Max poll reached, assuming success")
                                onPaymentSuccess()
                            }
                        }
                        "failed", "cancelled" -> {
                            // 支付失败
                            Toast.makeText(context, "支付未完成，请重试", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                        else -> {
                            // 其他状态，继续轮询或完成
                            if (pollCount < maxPollCount) {
                                countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                            } else {
                                onPaymentSuccess()
                            }
                        }
                    }
                }

                override fun onFailure(call: Call<ApiResponse<PaymentDto.OrderStatusResponse>>, t: Throwable) {
                    Log.e(TAG, "Query order error", t)
                    if (!canUpdateUi()) return

                    // 网络错误，继续轮询
                    if (pollCount < maxPollCount) {
                        countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                    } else {
                        // 网络问题但微信已返回成功，认为支付成功
                        onPaymentSuccess()
                    }
                }
            })
    }

    /**
     * 支付成功处理
     */
    private fun onPaymentSuccess() {
        if (!canUpdateUi()) return

        // 埋点：验证成功
        currentOrderId?.let { orderId ->
            context?.let { ctx ->
                PayEvents.trackReceiptVerifySuccess(ctx, orderId)
            }
        }

        // 埋点：支付成功
        selectedProduct?.let { product ->
            val method = if (paymentMethod == "wechat") PaymentMethod.WECHAT else PaymentMethod.ALIPAY
            context?.let { ctx ->
                PayEvents.trackPurchaseSuccess(
                    ctx,
                    product.productId ?: "unknown",
                    currentOrderId?.toString() ?: "",
                    product.priceCents ?: 0,
                    method
                )
            }
        }

        Toast.makeText(context, "VIP开通成功", Toast.LENGTH_SHORT).show()
        // 刷新用户VIP状态
        refreshUserVipStatus()
        // 发送广播通知其他页面
        sendVipStatusChangedBroadcast()
        dismiss()
    }

    /**
     * 刷新用户VIP状态
     */
    private fun refreshUserVipStatus() {
        val ctx = context ?: return
        val token = SessionManager.token(ctx) ?: return

        // 调用用户信息接口刷新VIP状态
        RetrofitClient.getInstance().userApi
            .getUserDetail("Bearer $token")
            .enqueue(object : Callback<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    response: Response<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>
                ) {
                    if (!isAdded) return
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0 && body.data != null) {
                        val userDetail = body.data
                        Log.d(TAG, "User detail refreshed, vipLevel: ${userDetail.vipLevel}, vipExpireAt: ${userDetail.vipExpireAt}")

                        // 使用 SessionManager 更新VIP信息
                        context?.let { c ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                SessionManager.saveUserDetailToDb(c, userDetail)
                            }
                        }
                    } else {
                        Log.w(TAG, "Refresh user detail failed: code=${body?.code}, message=${body?.message}")
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    t: Throwable
                ) {
                    if (!isAdded) return
                    Log.e(TAG, "Refresh user detail failed", t)
                }
            })
    }

    /**
     * 发送VIP状态变化广播
     */
    private fun sendVipStatusChangedBroadcast() {
        context?.let { ctx ->
            val intent = Intent(ACTION_VIP_STATUS_CHANGED)
            intent.setPackage(ctx.packageName)
            ctx.sendBroadcast(intent)
            Log.d(TAG, "VIP status changed broadcast sent")
        }
    }

    /**
     * 重置按钮状态
     */
    private fun resetButtonState() {
        val product = selectedProduct
        btnSubscribe.text = if (product != null) {
            "${product.displayPrice} 开通会员"
        } else {
            "开通会员"
        }
        btnSubscribe.isEnabled = cbAgreement.isChecked && selectedProduct != null
    }

    private fun formatPrice(price: Double): String {
        return if (price % 1.0 == 0.0) {
            price.toInt().toString()
        } else {
            String.format("%.2f", price).trimEnd('0').trimEnd('.')
        }
    }

    private fun useDefaultProducts() {
        products = listOf(
            createDefaultProduct("month", 18.0, 45.0, "月度会员"),
            createDefaultProduct("quarter", 38.0, 98.0, "季度会员"),
            createDefaultProduct("year", 88.0, 300.0, "年度会员")
        )
        displayProducts()
    }

    private fun createDefaultProduct(period: String, price: Double, original: Double, name: String): SubscriptionDto.Product {
        return SubscriptionDto.Product(
            id = 0,
            productId = "com.example.lumiscan.$period",
            period = period,
            level = "standard",
            priceCents = (price * 100).toInt(),
            currency = "CNY",
            priceDisplay = "¥${formatPrice(price)}",
            originalPriceCents = (original * 100).toInt(),
            originalPriceDisplay = "¥${formatPrice(original)}",
            name = name
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        countdownHandler.removeCallbacksAndMessages(null)
        try {
            context?.unregisterReceiver(payResultReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Unregister receiver failed", e)
        }
    }

    private fun canUpdateUi(): Boolean {
        return isAdded && view != null && context != null
    }

    /**
     * 映射产品周期到套餐类型
     */
    private fun mapPeriodToPlanType(period: String?): PlanType {
        return when (period?.lowercase()) {
            "month", "monthly" -> PlanType.MONTHLY
            "quarter", "quarterly" -> PlanType.QUARTERLY
            "year", "yearly" -> PlanType.YEARLY
            "lifetime", "forever" -> PlanType.LIFETIME
            else -> PlanType.MONTHLY
        }
    }
}

package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.PaymentDto
import com.example.lumiscan.data.remote.dto.SubscriptionDto
import com.example.lumiscan.databinding.ActivityVipSubscribeBinding
import com.example.lumiscan.ui.adapter.SubscriptionProductAdapter
import com.example.lumiscan.ui.dialog.VipAgreementBottomSheetDialog
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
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

/**
 * VIP 订阅页面（会员中心入口）
 * 对应 API 文档的 11. 订阅与支付 模块
 */
class VipSubscribeActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "VipSubscribeActivity"
        private const val EXTRA_ENTRY_SOURCE = "entry_source"

        @JvmStatic
        fun createIntent(context: Context, entrySource: String? = null): Intent {
            // 统一会员/订阅页入口，避免外部散落不同的 Intent 参数约定。
            return Intent(context, VipSubscribeActivity::class.java).apply {
                entrySource?.let { putExtra(EXTRA_ENTRY_SOURCE, it) }
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }

        @JvmStatic
        fun start(context: Context, entrySource: String? = null) {
            context.startActivity(createIntent(context, entrySource))
        }
    }

    private lateinit var binding: ActivityVipSubscribeBinding
    private val subscriptionApi = RetrofitClient.getInstance().getSubscriptionApi()
    private val paymentApi = RetrofitClient.getInstance().paymentApi

    private var products = listOf<SubscriptionDto.Product>()
    private var selectedCardItem: SubscriptionProductAdapter.SubscriptionCardItem? = null
    private var selectedProduct: SubscriptionDto.Product? = null
    private var paymentMethod = "wechat" // alipay or wechat，默认微信

    // 产品列表Adapter
    private lateinit var productAdapter: SubscriptionProductAdapter
    private lateinit var benefitRows: List<View>

    // 微信API
    private lateinit var wxApi: IWXAPI

    // 当前订单ID，用于查询支付结果
    private var currentOrderId: Long? = null

    // 倒计时相关
    private val countdownHandler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null
    private var countdownEndTime: Long = 0

    // 轮询相关
    private var pollCount = 0
    private val maxPollCount = 10
    private val pollInterval = 2000L
    private var collapsedBenefitVisibleCount = 2
    private var hasCollapsibleBenefits = true
    private var isBenefitsExpanded = false
    private var entrySource: String? = null
    private var isPaywallLoading = true
    private var accountHasMonthlyPurchase: Boolean? = null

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
        binding = ActivityVipSubscribeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // 记录入口来源，便于排查不同页面跳转到订阅页时的行为差异。
        entrySource = intent.getStringExtra(EXTRA_ENTRY_SOURCE)
        Log.d(TAG, "open source=$entrySource")

        // 设置沉浸式全屏
        setupEdgeToEdge()

        // 初始化微信API
        wxApi = WXAPIFactory.createWXAPI(this, BuildConfig.WX_APP_ID, true)
        wxApi.registerApp(BuildConfig.WX_APP_ID)

        setupListeners()
        loadSubscriptionState()
        loadPaywallConfig()
        registerPayResultReceiver()

        // 默认选中微信支付
        updatePaymentMethod("wechat")
        binding.root.doOnLayout {
            adjustPaymentDividerWidth()
        }
    }

    /**
     * 设置沉浸式全屏，让背景延伸到状态栏和导航栏
     */
    private fun setupEdgeToEdge() {
        // 让内容延伸到系统栏后面
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // 设置状态栏和导航栏透明
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        // 设置状态栏深色图标（因为背景是浅色的 #FFF5E6）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        // 为根布局应用系统栏内边距，避免内容被遮挡
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, insets.top, 0, insets.bottom)
            windowInsets
        }
    }

    private fun registerPayResultReceiver() {
        val filter = IntentFilter(WXPayEntryActivity.ACTION_WECHAT_PAY_RESULT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(payResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(payResultReceiver, filter)
        }
    }

    private fun adjustPaymentDividerWidth() {
        val divider = findViewById<View>(R.id.view_payment_divider) ?: return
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

    private fun setupListeners() = with(binding) {
        Log.d(TAG, "setupListeners called")
        ivBack.setOnClickListener { finish() }
        // 旧会员中心保留过购买记录入口，订阅页继续承接这个能力。
        tvOrderHistory.setOnClickListener { OrderHistoryActivity.start(this@VipSubscribeActivity) }
        benefitRows = listOf(
            rowBenefitIdScan,
            rowBenefitIdPhoto,
            rowBenefitExcel,
            rowBenefitPdfWord,
            rowBenefitTextExtract,
            rowBenefitImageEdit,
            rowBenefitFileScan
        )

        // 初始化产品列表RecyclerView
        try {
            Log.d(TAG, "Initializing productAdapter")
            productAdapter = SubscriptionProductAdapter { item ->
                Log.d(TAG, "Product selected: ${item.title}")
                selectedCardItem = item
                selectedProduct = item.product
                updateSubscribeButton(item)
            }
            Log.d(TAG, "Setting up RecyclerView")
            rvProducts.apply {
                layoutManager = LinearLayoutManager(this@VipSubscribeActivity, LinearLayoutManager.HORIZONTAL, false)
                adapter = productAdapter
            }
            Log.d(TAG, "RecyclerView setup complete")
        } catch (e: Exception) {
            Log.e(TAG, "Error setting up RecyclerView", e)
        }

        // 默认勾选协议
        cbAgreement.isChecked = true

        // 协议勾选监听
        cbAgreement.setOnCheckedChangeListener { _, isChecked ->
            btnSubscribe.isEnabled = isChecked && selectedProduct != null
        }

        tvAgreement.setOnClickListener {
            VipAgreementBottomSheetDialog.show(supportFragmentManager)
        }

        btnSubscribe.setOnClickListener {
            val product = selectedProduct
            if (product != null) {
                startSubscription(product)
            } else {
                Toast.makeText(this@VipSubscribeActivity, "请选择订阅套餐", Toast.LENGTH_SHORT).show()
            }
        }

        // 支付方式选择
        rlPayAlipay.setOnClickListener { updatePaymentMethod("alipay") }
        rlPayWechat.setOnClickListener { updatePaymentMethod("wechat") }

        llExpandTrigger.setOnClickListener {
            if (!hasCollapsibleBenefits) {
                return@setOnClickListener
            }
            isBenefitsExpanded = !isBenefitsExpanded
            applyBenefitRowsState()
        }
    }

    /**
     * 更新订阅按钮显示
     */
    private fun updateSubscribeButton(item: SubscriptionProductAdapter.SubscriptionCardItem) {
        binding.btnSubscribe.text = "${item.product.displayPrice} 开通会员"
        binding.btnSubscribe.isEnabled = binding.cbAgreement.isChecked
        updateRenewalInfo(item)
    }

    /**
     * 更新支付方式选择
     */
    private fun updatePaymentMethod(method: String) = with(binding) {
        paymentMethod = method
        if (method == "alipay") {
            ivAlipayCheck.setImageResource(R.drawable.radiobutton_checked_ic)
            ivWechatCheck.setImageResource(R.drawable.ic_radio_button_unchecked)
        } else {
            ivAlipayCheck.setImageResource(R.drawable.ic_radio_button_unchecked)
            ivWechatCheck.setImageResource(R.drawable.radiobutton_checked_ic)
        }
    }

    private fun updateBenefitRowsForViewport() {
        binding.scrollView.post {
            if (!::benefitRows.isInitialized) {
                return@post
            }

            val viewportBottom = getViewBottomOnScreen(binding.scrollView)
            var paymentBottom = getViewBottomOnScreen(binding.rlPayWechat)
            if (viewportBottom <= 0 || paymentBottom <= 0) {
                return@post
            }

            val rowHeight = binding.rowBenefitIdScan.height.takeIf { it > 0 } ?: dpToPx(48f)
            val triggerHeight = binding.llExpandTrigger.height.takeIf { it > 0 } ?: dpToPx(40f)

            var visibleCount = 2.coerceAtMost(benefitRows.size)

            while (paymentBottom > viewportBottom && visibleCount > 0) {
                visibleCount--
                paymentBottom -= rowHeight
            }

            var hiddenCount = benefitRows.size - visibleCount
            var remainingSpace = viewportBottom - paymentBottom

            while (hiddenCount > 0) {
                val cost = if (hiddenCount == 1) rowHeight - triggerHeight else rowHeight
                if (remainingSpace < cost) {
                    break
                }
                visibleCount++
                hiddenCount--
                remainingSpace -= cost
            }

            collapsedBenefitVisibleCount = visibleCount.coerceIn(0, benefitRows.size)
            hasCollapsibleBenefits = collapsedBenefitVisibleCount < benefitRows.size
            if (!hasCollapsibleBenefits) {
                isBenefitsExpanded = false
            }
            applyBenefitRowsState()
        }
    }

    private fun applyBenefitRowsState() = with(binding) {
        val visibleCount = if (isBenefitsExpanded || !hasCollapsibleBenefits) {
            benefitRows.size
        } else {
            collapsedBenefitVisibleCount
        }

        benefitRows.forEachIndexed { index, row ->
            row.visibility = if (index < visibleCount) View.VISIBLE else View.GONE
        }

        val hasVisibleMoreFeatures = listOf(
            rowBenefitExcel,
            rowBenefitPdfWord,
            rowBenefitTextExtract,
            rowBenefitImageEdit,
            rowBenefitFileScan
        ).any { it.visibility == View.VISIBLE }

        llMoreFeatures.visibility = if (hasVisibleMoreFeatures) View.VISIBLE else View.GONE
        llExpandTrigger.visibility = if (hasCollapsibleBenefits) View.VISIBLE else View.GONE
        if (hasCollapsibleBenefits) {
            tvExpandHint.text = if (isBenefitsExpanded) "收起" else "点击查看更多"
        }
    }

    private fun getViewBottomOnScreen(view: View): Int {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return location[1] + view.height
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            resources.displayMetrics
        ).toInt()
    }

    /**
     * 加载付费墙配置
     */
    private fun loadPaywallConfig() {
        setLoading(true)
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
                        applyPurchaseContextToProducts()
                        Log.d(TAG, "Loaded ${products.size} products")
                        displayProducts()
                        startCountdown()
                    } else {
                        showError("加载套餐失败：${body?.message ?: "未知错误"}")
                        useDefaultProducts()
                    }
                    setLoading(false)
                }

                override fun onFailure(
                    call: Call<ApiResponse<SubscriptionDto.PaywallResponse>>,
                    t: Throwable
                ) {
                    if (!canUpdateUi()) return
                    showError("网络错误：${t.message}")
                    useDefaultProducts()
                    setLoading(false)
                }
            })
    }

    /**
     * 加载订阅状态
     */
    private fun loadSubscriptionState() {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            return
        }

        subscriptionApi.getSubscriptionState("Bearer $token")
            .enqueue(object : Callback<ApiResponse<SubscriptionDto.SubscriptionState>> {
                override fun onResponse(
                    call: Call<ApiResponse<SubscriptionDto.SubscriptionState>>,
                    response: Response<ApiResponse<SubscriptionDto.SubscriptionState>>
                ) {
                    if (!canUpdateUi()) return
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0) {
                        val state = body.data
                        accountHasMonthlyPurchase = state?.hasMonthlyPurchaseRecord()
                        Log.d(TAG, "loadSubscriptionState: accountHasMonthlyPurchase=$accountHasMonthlyPurchase")
                        applyPurchaseContextToProducts()
                        if (products.isNotEmpty()) {
                            displayProducts()
                        }
                        if (state?.isSubscribed == true) {
                            displaySubscriptionInfo(state)
                        }
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<SubscriptionDto.SubscriptionState>>,
                    t: Throwable
                ) {
                    // 忽略错误
                }
            })
    }

    private fun applyPurchaseContextToProducts() {
        if (products.isEmpty()) return
        products.forEach { product ->
            product.accountHasMonthlyPurchase = accountHasMonthlyPurchase
        }
    }

    /**
     * 显示产品信息
     */
    private fun displayProducts() {
        if (!canUpdateUi()) return
        Log.d(TAG, "displayProducts called, products count: ${products.size}")

        if (products.isEmpty()) {
            Log.w(TAG, "No products to display")
            return
        }

        try {
            // 打印每个产品的详细信息
            products.forEachIndexed { index, product ->
                Log.d(
                    TAG,
                    "Raw Product[$index]: id=${product.id}, productId=${product.productId}, name=${product.name}, period=${product.period}, sortOrder=${product.sortOrder}, userPurchaseCount=${product.userPurchaseCount}"
                )
                Log.d(
                    TAG,
                    "  basePrice: priceCents=${product.priceCents}, priceDisplay=${product.priceDisplay}, originalPriceCents=${product.originalPriceCents}, originalPriceDisplay=${product.originalPriceDisplay}"
                )
                Log.d(
                    TAG,
                    "  resolvedDisplay: displayPrice=${product.displayPrice}, displayOriginalPrice=${product.displayOriginalPrice}, displayBadge=${product.displayBadge}, hasPromo=${product.hasPromo}"
                )
                Log.d(TAG, "  offers count=${product.offers?.size ?: 0}")
                product.offers?.forEachIndexed { offerIndex, offer ->
                    Log.d(
                        TAG,
                        "    offer[$offerIndex]: id=${offer.id}, identifier=${offer.identifier}, purchaseCount=${offer.purchaseCount}, priceCents=${offer.priceCents}, priceDisplay=${offer.priceDisplay}, originalPriceDisplay=${offer.originalPriceDisplay}, badge=${offer.badge}"
                    )
                }
                product.activeOffer?.let { offer ->
                    Log.d(
                        TAG,
                        "  activeOffer: id=${offer.id}, identifier=${offer.identifier}, purchaseCount=${offer.purchaseCount}, priceCents=${offer.priceCents}, priceDisplay=${offer.priceDisplay}, originalPriceDisplay=${offer.originalPriceDisplay}, badge=${offer.badge}"
                    )
                } ?: run {
                    Log.d(TAG, "  activeOffer: null")
                }
            }

            // 按sortOrder排序（如果有的话），否则按周期排序
            val sortedProducts = products.sortedBy { product ->
                product.sortOrder ?: when (product.period) {
                    "month" -> 100
                    "quarter" -> 200
                    "year" -> 300
                    else -> 400
                }
            }

            Log.d(TAG, "Sorted products count: ${sortedProducts.size}")
            productAdapter.setProducts(sortedProducts)

            // 选中第一个产品后更新按钮
            sortedProducts.firstOrNull()?.let { firstProduct ->
                Log.d(TAG, "Setting first product as selected: ${firstProduct.name}")
                selectedCardItem = SubscriptionProductAdapter.SubscriptionCardItem(product = firstProduct)
                selectedProduct = firstProduct
                updateSubscribeButton(selectedCardItem!!)
            }

            updateProductLoadingState(false)
            updateBenefitRowsForViewport()
        } catch (e: Exception) {
            Log.e(TAG, "Error in displayProducts", e)
        }
    }

    private fun updateRenewalInfo(item: SubscriptionProductAdapter.SubscriptionCardItem) {
        val renewalText = SubscriptionDto.DEFAULT_RENEWAL_DESCRIPTION

        if (renewalText.isNullOrBlank()) {
            binding.tvRenewalInfo.visibility = View.GONE
        } else {
            binding.tvRenewalInfo.text = renewalText
            binding.tvRenewalInfo.visibility = View.VISIBLE
        }
    }

    private fun formatPrice(price: Double): String {
        return if (price % 1.0 == 0.0) {
            price.toInt().toString()
        } else {
            String.format("%.2f", price).trimEnd('0').trimEnd('.')
        }
    }

    /**
     * 开始订阅支付流程
     */
    private fun startSubscription(product: SubscriptionDto.Product) {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }

        // 禁用按钮防止重复点击
        binding.btnSubscribe.isEnabled = false
        binding.btnSubscribe.text = "正在创建订单..."

        when (paymentMethod) {
            "wechat" -> createWechatPayOrder(product, token)
            "alipay" -> createAlipayOrder(product, token)
            else -> {
                Toast.makeText(this, "请选择支付方式", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
        }
    }

    /**
     * 创建微信支付订单
     */
    private fun createWechatPayOrder(product: SubscriptionDto.Product, token: String) {
        if (!wxApi.isWXAppInstalled) {
            Toast.makeText(this, "请先安装微信", Toast.LENGTH_SHORT).show()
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
                            Toast.makeText(this@VipSubscribeActivity, "支付参数错误", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                    } else {
                        val errorMsg = body?.message ?: "创建订单失败"
                        Log.e(TAG, "Create order failed: $errorMsg")
                        Toast.makeText(this@VipSubscribeActivity, errorMsg, Toast.LENGTH_SHORT).show()
                        resetButtonState()
                    }
                }

                override fun onFailure(call: Call<ApiResponse<PaymentDto.WechatPayData>>, t: Throwable) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Create order error", t)
                    Toast.makeText(this@VipSubscribeActivity, "网络错误：${t.message}", Toast.LENGTH_SHORT).show()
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

        val payReq = PayReq().apply {
            appId = params.appId
            partnerId = params.partnerId
            prepayId = params.prepayId
            packageValue = params.packageValue ?: "Sign=WXPay"
            nonceStr = params.nonceStr
            timeStamp = params.timeStamp
            sign = params.sign
        }

        binding.btnSubscribe.text = "正在调起微信..."

        val result = wxApi.sendReq(payReq)
        Log.d(TAG, "WXApi sendReq result: $result")

        if (!result) {
            Toast.makeText(this, "调起微信支付失败", Toast.LENGTH_SHORT).show()
            resetButtonState()
        }
    }

    /**
     * 创建支付宝支付订单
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
                                val outerData = body.getAsJsonObject("data")
                                val innerData = outerData?.getAsJsonObject("data") ?: outerData

                                val orderId = innerData?.get("orderId")?.asLong
                                val orderString = innerData?.get("order_string")?.asString
                                    ?: innerData?.get("orderString")?.asString

                                Log.d(TAG, "Parsed orderId=$orderId, orderString length=${orderString?.length}")

                                if (!orderString.isNullOrBlank()) {
                                    currentOrderId = orderId
                                    invokeAlipay(orderString)
                                } else {
                                    Log.e(TAG, "Alipay orderString is null or empty")
                                    Toast.makeText(this@VipSubscribeActivity, "支付参数错误", Toast.LENGTH_SHORT).show()
                                    resetButtonState()
                                }
                            } else {
                                val message = body.get("message")?.asString ?: "创建订单失败"
                                Log.e(TAG, "Create alipay order failed: code=$code, message=$message")
                                Toast.makeText(this@VipSubscribeActivity, message, Toast.LENGTH_SHORT).show()
                                resetButtonState()
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Parse alipay response error", e)
                            Toast.makeText(this@VipSubscribeActivity, "解析响应失败", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                    } else {
                        Log.e(TAG, "Create alipay order failed: response not successful")
                        Toast.makeText(this@VipSubscribeActivity, "创建订单失败", Toast.LENGTH_SHORT).show()
                        resetButtonState()
                    }
                }

                override fun onFailure(call: Call<com.google.gson.JsonObject>, t: Throwable) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Create alipay order error", t)
                    Toast.makeText(this@VipSubscribeActivity, "网络错误：${t.message}", Toast.LENGTH_SHORT).show()
                    resetButtonState()
                }
            })
    }

    /**
     * 调起支付宝支付
     */
    private fun invokeAlipay(orderInfo: String) {
        if (!canUpdateUi()) return
        Log.d(TAG, "Invoking Alipay with orderInfo length: ${orderInfo.length}")
        binding.btnSubscribe.text = "正在调起支付宝..."

        AlipayHelper.pay(this, orderInfo, object : AlipayHelper.AlipayCallback {
            override fun onSuccess(resultInfo: String?) {
                if (!canUpdateUi()) return
                Log.d(TAG, "Alipay payment success")
                Toast.makeText(this@VipSubscribeActivity, "支付成功", Toast.LENGTH_SHORT).show()
                queryOrderAndFinish()
            }

            override fun onCancel() {
                if (!canUpdateUi()) return
                Log.d(TAG, "Alipay payment cancelled")
                Toast.makeText(this@VipSubscribeActivity, "已取消支付", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }

            override fun onFailure(errorCode: String?, errorMsg: String?) {
                if (!canUpdateUi()) return
                Log.e(TAG, "Alipay payment failed: code=$errorCode, msg=$errorMsg")
                Toast.makeText(this@VipSubscribeActivity, errorMsg ?: "支付失败", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(this, "支付成功", Toast.LENGTH_SHORT).show()
                queryOrderAndFinish()
            }
            WXPayEntryActivity.PAY_RESULT_CANCEL -> {
                Toast.makeText(this, "已取消支付", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
            else -> {
                Toast.makeText(this, errorStr ?: "支付失败", Toast.LENGTH_SHORT).show()
                resetButtonState()
            }
        }
    }

    /**
     * 查询订单状态并完成
     */
    private fun queryOrderAndFinish() {
        pollCount = 0
        binding.btnSubscribe.text = "正在确认支付结果..."
        pollOrderStatus()
    }

    /**
     * 轮询订单状态
     */
    private fun pollOrderStatus() {
        val orderId = currentOrderId
        val token = SessionManager.token(this)

        if (orderId == null || token.isNullOrBlank()) {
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
                            orderData.user?.let { userVip ->
                                Log.d(TAG, "Updating VIP status from order response: level=${userVip.vipLevel}, expire=${userVip.vipExpireTime}")
                                SessionManager.updateVipStatus(this@VipSubscribeActivity, userVip.vipLevel, userVip.vipExpireTime)
                            }
                            onPaymentSuccess()
                        }
                        "in_progress" -> {
                            if (pollCount < maxPollCount) {
                                countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                            } else {
                                Log.d(TAG, "Max poll reached, assuming success")
                                onPaymentSuccess()
                            }
                        }
                        "failed", "cancelled" -> {
                            Toast.makeText(this@VipSubscribeActivity, "支付未完成，请重试", Toast.LENGTH_SHORT).show()
                            resetButtonState()
                        }
                        else -> {
                            if (pollCount < maxPollCount) {
                                countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                            } else {
                                onPaymentSuccess()
                            }
                        }
                    }
                }

                override fun onFailure(call: Call<ApiResponse<PaymentDto.OrderStatusResponse>>, t: Throwable) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Query order error", t)
                    if (pollCount < maxPollCount) {
                        countdownHandler.postDelayed({ pollOrderStatus() }, pollInterval)
                    } else {
                        onPaymentSuccess()
                    }
                }
            })
    }

    /**
     * 支付成功处理
     */
    private fun onPaymentSuccess() {
        Toast.makeText(this, "VIP开通成功", Toast.LENGTH_SHORT).show()
        refreshUserVipStatus()
        sendVipStatusChangedBroadcast()
        finish()
    }

    /**
     * 刷新用户VIP状态
     */
    private fun refreshUserVipStatus() {
        val token = SessionManager.token(this) ?: return

        RetrofitClient.getInstance().userApi
            .getUserDetail("Bearer $token")
            .enqueue(object : Callback<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    response: Response<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>
                ) {
                    if (!canUpdateUi()) return
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0 && body.data != null) {
                        val userDetail = body.data
                        Log.d(TAG, "User detail refreshed, vipLevel: ${userDetail.vipLevel}, vipExpireAt: ${userDetail.vipExpireAt}")
                        lifecycleScope.launch(Dispatchers.IO) {
                            SessionManager.saveUserDetailToDb(this@VipSubscribeActivity, userDetail)
                        }
                    } else {
                        Log.w(TAG, "Refresh user detail failed: code=${body?.code}, message=${body?.message}")
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    t: Throwable
                ) {
                    if (!canUpdateUi()) return
                    Log.e(TAG, "Refresh user detail failed", t)
                }
            })
    }

    /**
     * 发送VIP状态变化广播
     */
    private fun sendVipStatusChangedBroadcast() {
        val intent = Intent(VipUpgradeDialog.ACTION_VIP_STATUS_CHANGED)
        intent.setPackage(packageName)
        sendBroadcast(intent)
        Log.d(TAG, "VIP status changed broadcast sent")
    }

    /**
     * 重置按钮状态
     */
    private fun resetButtonState() {
        val product = selectedProduct
        binding.btnSubscribe.text = if (product != null) {
            "${product.displayPrice} 开通会员"
        } else {
            "开通会员"
        }
        binding.btnSubscribe.isEnabled = binding.cbAgreement.isChecked && selectedProduct != null
    }

    private fun displaySubscriptionInfo(state: SubscriptionDto.SubscriptionState) {
        // 可以在 UI 上显示当前订阅状态
    }

    private fun useDefaultProducts() {
        products = listOf(
            SubscriptionDto.Product(
                id = 1,
                productId = "com.example.lumiscan.monthly",
                period = "month",
                level = "standard",
                priceCents = 1800,
                currency = "CNY",
                priceDisplay = "¥18",
                originalPriceCents = 4500,
                originalPriceDisplay = "¥45",
                name = "月度会员"
            ),
            SubscriptionDto.Product(
                id = 2,
                productId = "com.example.lumiscan.quarterly",
                period = "quarter",
                level = "standard",
                priceCents = 3800,
                currency = "CNY",
                priceDisplay = "¥38",
                originalPriceCents = 9800,
                originalPriceDisplay = "¥98",
                name = "季度会员"
            ),
            SubscriptionDto.Product(
                id = 3,
                productId = "com.example.lumiscan.yearly",
                period = "year",
                level = "standard",
                priceCents = 8800,
                currency = "CNY",
                priceDisplay = "¥88",
                originalPriceCents = 30000,
                originalPriceDisplay = "¥300",
                name = "年度会员"
            )
        )
        displayProducts()
    }

    private fun startCountdown() {
        val productWithOffer = products.firstOrNull { product ->
            product.offers?.isNotEmpty() == true
        }
        val firstOffer = productWithOffer?.offers?.firstOrNull()
        val endTimeStr = firstOffer?.endsAt

        if (endTimeStr != null) {
            parseAndStartCountdown(endTimeStr)
        }
        // 倒计时组件已移除，无需设置可见性
    }

    private fun parseAndStartCountdown(endTimeStr: String) {
        try {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            dateFormat.timeZone = TimeZone.getTimeZone("UTC")
            val endDate = dateFormat.parse(endTimeStr)

            if (endDate != null) {
                countdownEndTime = endDate.time
                updateCountdown()
            }
            // 倒计时组件已移除，无需设置可见性
        } catch (e: Exception) {
            // 倒计时组件已移除，无需设置可见性
        }
    }

    private fun updateCountdown() {
        val currentTime = System.currentTimeMillis()
        val remainingTime = countdownEndTime - currentTime

        if (remainingTime <= 0) {
            stopCountdown()
            return
        }

        // 倒计时组件已移除，只保留倒计时逻辑以便后续可能恢复
        countdownRunnable = Runnable { updateCountdown() }
        countdownHandler.postDelayed(countdownRunnable!!, 1000)
    }

    private fun stopCountdown() {
        countdownRunnable?.let { countdownHandler.removeCallbacks(it) }
        countdownRunnable = null
    }

    private fun setLoading(loading: Boolean) {
        isPaywallLoading = loading
        updateProductLoadingState(loading)
        if (loading) {
            binding.btnSubscribe.text = "正在加载套餐..."
            binding.btnSubscribe.isEnabled = false
        } else {
            resetButtonState()
        }
    }

    private fun updateProductLoadingState(loading: Boolean) {
        binding.layoutProductsSkeleton.visibility = if (loading) View.VISIBLE else View.GONE
        binding.rvProducts.visibility = if (loading) View.INVISIBLE else View.VISIBLE
    }

    private fun showError(message: String) {
        if (!canUpdateUi()) return
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun canUpdateUi(): Boolean {
        return !isFinishing && !isDestroyed
    }

    override fun onDestroy() {
        super.onDestroy()
        stopCountdown()
        countdownHandler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(payResultReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Unregister receiver failed", e)
        }
    }
}

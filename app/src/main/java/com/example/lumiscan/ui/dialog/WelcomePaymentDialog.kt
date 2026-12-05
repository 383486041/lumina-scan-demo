package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.gson.Gson
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.PaymentDto
import com.example.lumiscan.data.remote.dto.SubscriptionDto
import com.example.lumiscan.util.AlipayHelper
import com.example.lumiscan.wxapi.WXPayEntryActivity
import com.tencent.mm.opensdk.modelpay.PayReq
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import kotlin.math.roundToInt
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.util.Locale

class WelcomePaymentDialog : BottomSheetDialogFragment() {

    private enum class PendingResultDialog {
        SUCCESS,
        FAILURE
    }

    companion object {
        const val TAG = "WelcomePaymentDialog"
        private const val ARG_AMOUNT = "amount"
        private const val ARG_STOREKIT_PRODUCT_ID = "storekit_product_id"
        private const val ARG_CATALOG_PRODUCT_ID = "catalog_product_id"
        private const val ARG_PRODUCT_JSON = "product_json"
        private const val ARG_OFFER_ID = "offer_id"
        private const val DEFAULT_AMOUNT = 8.0
        private const val DEFAULT_PACKAGE_NAME = "首月特惠套餐"
        private const val CUSTOM_PACKAGE_NAME = "活动特惠套餐"
        private const val MAX_POLL_COUNT = 10
        private const val POLL_INTERVAL = 2000L

        @JvmStatic
        fun show(
            fragmentManager: FragmentManager,
            paymentConfig: ActivityPopupDto.PaymentConfig? = null,
            amount: Double? = null,
            productId: String? = null
        ) {
            val resolvedAmount = paymentConfig?.resolvedAmount() ?: amount
            val resolvedStorekitProductId = paymentConfig?.storekitProductId ?: productId
            val resolvedCatalogProductId = paymentConfig?.catalogProductId
            val resolvedProduct = paymentConfig?.product
            val resolvedOfferId = paymentConfig?.resolvedOfferId()
            Log.d(
                TAG,
                "PopupPayTrace/paymentDialog.show: paymentConfig=${paymentConfig?.debugSummary()}, " +
                    "resolvedAmount=$resolvedAmount, " +
                    "resolvedStorekitProductId=$resolvedStorekitProductId, " +
                    "resolvedCatalogProductId=$resolvedCatalogProductId, " +
                    "resolvedOfferId=$resolvedOfferId, " +
                    "hasResolvedProduct=${resolvedProduct != null}"
            )

            WelcomePaymentDialog().apply {
                arguments = Bundle().apply {
                    resolvedAmount?.let { putDouble(ARG_AMOUNT, it) }
                    resolvedStorekitProductId?.takeIf { it.isNotBlank() }
                        ?.let { putString(ARG_STOREKIT_PRODUCT_ID, it) }
                    resolvedCatalogProductId?.let { putInt(ARG_CATALOG_PRODUCT_ID, it) }
                    resolvedProduct?.let { putString(ARG_PRODUCT_JSON, Gson().toJson(it)) }
                    resolvedOfferId?.let { putInt(ARG_OFFER_ID, it) }
                }
            }.show(fragmentManager, TAG)
        }
    }

    private lateinit var wxApi: IWXAPI
    private val paymentApi = RetrofitClient.getInstance().paymentApi
    private var paymentMethod = "alipay" // alipay or wechat
    private var currentOrderId: Long? = null
    private var configuredAmount: Double? = null
    private var configuredStorekitProductId: String? = null
    private var configuredCatalogProductId: Int? = null
    private var configuredProduct: SubscriptionDto.Product? = null
    private var configuredOfferId: Int? = null
    private var targetProductId: Int? = null
    private var accountHasMonthlyPurchase: Boolean? = null
    private var isProductLoading = true
    private var displayAmount: Double? = DEFAULT_AMOUNT
    private var displayPackageName: String = DEFAULT_PACKAGE_NAME

    private lateinit var ivAlipayCheck: ImageView
    private lateinit var ivWechatCheck: ImageView
    private lateinit var tvPrice: TextView
    private lateinit var tvPackageName: TextView
    private lateinit var btnPayNow: TextView
    private var pendingResultDialog: PendingResultDialog? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingResultDialogRunnable = Runnable { showPendingResultDialogIfPossible() }
    private val pollOrderStatusRunnable = Runnable { pollOrderStatus() }
    private var pollCount = 0
    
    private val payResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WXPayEntryActivity.ACTION_WECHAT_PAY_RESULT) {
                val resultCode = intent.getIntExtra(WXPayEntryActivity.EXTRA_PAY_RESULT_CODE, -1)
                val errorStr = intent.getStringExtra(WXPayEntryActivity.EXTRA_PAY_ERROR_STR)
                handleWechatPayResult(resultCode, errorStr)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isCancelable = false
        configuredAmount = arguments?.takeIf { it.containsKey(ARG_AMOUNT) }?.getDouble(ARG_AMOUNT)
        configuredStorekitProductId = arguments?.getString(ARG_STOREKIT_PRODUCT_ID)?.takeIf { it.isNotBlank() }
        configuredCatalogProductId = arguments
            ?.takeIf { it.containsKey(ARG_CATALOG_PRODUCT_ID) }
            ?.getInt(ARG_CATALOG_PRODUCT_ID)
        configuredProduct = arguments?.getString(ARG_PRODUCT_JSON)
            ?.takeIf { it.isNotBlank() }
            ?.let { Gson().fromJson(it, SubscriptionDto.Product::class.java) }
        configuredOfferId = arguments
            ?.takeIf { it.containsKey(ARG_OFFER_ID) }
            ?.getInt(ARG_OFFER_ID)

        if (configuredCatalogProductId == null) {
            configuredCatalogProductId = configuredProduct?.id
        }
        if (configuredStorekitProductId.isNullOrBlank()) {
            configuredStorekitProductId = configuredProduct?.productId?.takeIf { it.isNotBlank() }
        }

        if (configuredProduct != null) {
            displayAmount = configuredAmount ?: resolveProductAmount(configuredProduct!!)
            displayPackageName = configuredProduct!!.name.ifBlank { CUSTOM_PACKAGE_NAME }
        } else if (hasConfiguredProductHint()) {
            displayAmount = configuredAmount
            displayPackageName = CUSTOM_PACKAGE_NAME
        }
        wxApi = WXAPIFactory.createWXAPI(requireContext(), BuildConfig.WX_APP_ID, true)
        wxApi.registerApp(BuildConfig.WX_APP_ID)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_welcome_payment, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        registerPayResultReceiver()
        loadSpecialProduct()
    }

    override fun onResume() {
        super.onResume()
        showPendingResultDialogIfPossible()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            bottomSheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = false
            }
        }
        return dialog
    }

    private fun initViews(view: View) {
        ivAlipayCheck = view.findViewById(R.id.iv_alipay_check)
        ivWechatCheck = view.findViewById(R.id.iv_wechat_check)
        tvPrice = view.findViewById(R.id.tv_price)
        tvPackageName = view.findViewById(R.id.tv_package_name)
        btnPayNow = view.findViewById(R.id.btn_pay_now)

        view.findViewById<View>(R.id.fl_close).setOnClickListener {
            showExitConfirmation()
        }
        
        view.findViewById<View>(R.id.rl_pay_alipay).setOnClickListener {
            updatePaymentMethod("alipay")
        }
        
        view.findViewById<View>(R.id.rl_pay_wechat).setOnClickListener {
            updatePaymentMethod("wechat")
        }

        btnPayNow.setOnClickListener {
            startPayment()
        }

        updatePaymentMethod("alipay")
        updatePriceUi()
    }

    private fun showExitConfirmation() {
        if (parentFragmentManager.findFragmentByTag(WelcomeExitDialog.TAG) != null) {
            return
        }
        val exitDialog = WelcomeExitDialog.newInstance(displayAmount)
        exitDialog.onStayClicked = {
            // Do nothing, just stay
        }
        exitDialog.onExitClicked = {
            dismiss()
        }
        exitDialog.show(parentFragmentManager, WelcomeExitDialog.TAG)
    }

    private fun updatePaymentMethod(method: String) {
        paymentMethod = method
        if (method == "alipay") {
            ivAlipayCheck.setImageResource(R.drawable.ic_radio_checked_blue)
            ivWechatCheck.setImageResource(R.drawable.ic_radio_unchecked_gray)
        } else {
            ivAlipayCheck.setImageResource(R.drawable.ic_radio_unchecked_gray)
            ivWechatCheck.setImageResource(R.drawable.ic_radio_checked_blue)
        }
    }

    private fun loadSpecialProduct() {
        loadSubscriptionStateForProductSelection {
            loadSpecialProductAfterPurchaseContext()
        }
    }

    private fun loadSpecialProductAfterPurchaseContext() {
        if (applyConfiguredProduct()) {
            return
        }

        RetrofitClient.getInstance().getSubscriptionApi().getPaywallConfig("android")
            .enqueue(object : Callback<ApiResponse<SubscriptionDto.PaywallResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<SubscriptionDto.PaywallResponse>>,
                    response: Response<ApiResponse<SubscriptionDto.PaywallResponse>>
                ) {
                    isProductLoading = false
                    val products = response.body()?.data?.products.orEmpty()
                    applyPurchaseContextToProducts(products)
                    val targetProduct = resolveTargetProduct(products)

                    if (targetProduct != null) {
                        targetProductId = targetProduct.id
                        if (configuredAmount == null) {
                            displayAmount = resolveProductAmount(targetProduct)
                        }
                        displayPackageName = targetProduct.name.ifBlank {
                            if (hasConfiguredProductHint()) {
                                CUSTOM_PACKAGE_NAME
                            } else {
                                DEFAULT_PACKAGE_NAME
                            }
                        }
                        updatePriceUi()
                        Log.d(
                            TAG,
                            "支付商品匹配成功: targetProductId=$targetProductId, configuredAmount=$configuredAmount, configuredStorekitProductId=$configuredStorekitProductId, configuredCatalogProductId=$configuredCatalogProductId"
                        )
                    } else {
                        Log.w(
                            TAG,
                            "未找到匹配的支付商品: configuredAmount=$configuredAmount, configuredStorekitProductId=$configuredStorekitProductId, configuredCatalogProductId=$configuredCatalogProductId"
                        )
                    }
                }

                override fun onFailure(call: Call<ApiResponse<SubscriptionDto.PaywallResponse>>, t: Throwable) {
                    isProductLoading = false
                    Log.e(TAG, "加载支付商品失败", t)
                }
            })
    }

    private fun loadSubscriptionStateForProductSelection(onReady: () -> Unit) {
        val token = context?.let { SessionManager.token(it) }
        if (token.isNullOrBlank()) {
            onReady()
            return
        }

        RetrofitClient.getInstance().getSubscriptionApi()
            .getSubscriptionState("Bearer $token")
            .enqueue(object : Callback<ApiResponse<SubscriptionDto.SubscriptionState>> {
                override fun onResponse(
                    call: Call<ApiResponse<SubscriptionDto.SubscriptionState>>,
                    response: Response<ApiResponse<SubscriptionDto.SubscriptionState>>
                ) {
                    if (!isAdded) return
                    val body = response.body()
                    if (response.isSuccessful && body?.code == 0) {
                        accountHasMonthlyPurchase = body.data?.hasMonthlyPurchaseRecord()
                        Log.d(
                            TAG,
                            "优惠弹窗订阅状态: accountHasMonthlyPurchase=$accountHasMonthlyPurchase"
                        )
                    } else {
                        Log.w(
                            TAG,
                            "优惠弹窗订阅状态加载失败: httpCode=${response.code()}, apiCode=${body?.code}, message=${body?.message}"
                        )
                    }
                    onReady()
                }

                override fun onFailure(
                    call: Call<ApiResponse<SubscriptionDto.SubscriptionState>>,
                    t: Throwable
                ) {
                    if (!isAdded) return
                    Log.e(TAG, "优惠弹窗订阅状态请求失败", t)
                    onReady()
                }
            })
    }

    private fun startPayment() {
        val productId = targetProductId
        if (productId == null) {
            val message = if (isProductLoading) "正在加载商品信息..." else "未找到匹配的支付商品"
            Log.w(
                TAG,
                "优惠弹窗支付无法开始: productId为空, isProductLoading=$isProductLoading, configuredStorekitProductId=$configuredStorekitProductId, configuredCatalogProductId=$configuredCatalogProductId, configuredAmount=$configuredAmount"
            )
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return
        }

        val token = SessionManager.token(requireContext())
        if (token.isNullOrBlank()) {
            Log.w(TAG, "优惠弹窗支付无法开始: 用户未登录, targetProductId=$productId")
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }

        Log.d(
            TAG,
            "优惠弹窗开始支付: method=$paymentMethod, targetProductId=$productId, configuredStorekitProductId=$configuredStorekitProductId, configuredCatalogProductId=$configuredCatalogProductId, configuredAmount=$configuredAmount, displayAmount=$displayAmount"
        )
        btnPayNow.isEnabled = false
        btnPayNow.text = "正在创建订单..."

        if (paymentMethod == "wechat") {
            createWechatOrder(token, productId)
        } else {
            createAlipayOrder(token, productId)
        }
    }

    private fun createWechatOrder(token: String, productId: Int) {
        if (!wxApi.isWXAppInstalled) {
            Toast.makeText(context, "请先安装微信", Toast.LENGTH_SHORT).show()
            resetButton()
            return
        }

        val request = PaymentDto.CreateOrderRequest(
            productId = productId,
            payChannel = "wechat",
            appType = "app",
            offerId = configuredOfferId
        )

        paymentApi.createPaymentOrder("Bearer $token", request)
            .enqueue(object : Callback<ApiResponse<PaymentDto.WechatPayData>> {
                override fun onResponse(call: Call<ApiResponse<PaymentDto.WechatPayData>>, response: Response<ApiResponse<PaymentDto.WechatPayData>>) {
                    val body = response.body()
                    val data = body?.data
                    Log.d(
                        TAG,
                        "优惠弹窗创建微信订单返回: httpCode=${response.code()}, apiCode=${body?.code}, message=${body?.message}, hasData=${data != null}"
                    )
                    if (data != null && data.hasWechatPayParams()) {
                        currentOrderId = data.orderId
                        Log.d(
                            TAG,
                            "优惠弹窗微信订单创建成功: orderId=${data.orderId}, outTradeNo=${data.outTradeNo}, hasWechatParams=true"
                        )
                        val payReq = PayReq().apply {
                            appId = data.appId
                            partnerId = data.partnerId
                            prepayId = data.prepayId
                            packageValue = data.packageValue ?: "Sign=WXPay"
                            nonceStr = data.nonceStr
                            timeStamp = data.timeStamp
                            sign = data.sign
                        }
                        wxApi.sendReq(payReq)
                    } else {
                        Log.w(
                            TAG,
                            "优惠弹窗微信订单创建失败: httpCode=${response.code()}, apiCode=${body?.code}, message=${body?.message}, orderId=${data?.orderId}"
                        )
                        Toast.makeText(context, "创建订单失败", Toast.LENGTH_SHORT).show()
                        resetButton()
                    }
                }
                override fun onFailure(call: Call<ApiResponse<PaymentDto.WechatPayData>>, t: Throwable) {
                    Log.e(TAG, "优惠弹窗创建微信订单请求失败: ${t.message}", t)
                    resetButton()
                }
            })
    }

    private fun createAlipayOrder(token: String, productId: Int) {
        val request = PaymentDto.CreateOrderRequest(
            productId = productId,
            payChannel = "alipay",
            appType = "app",
            offerId = configuredOfferId
        )

        paymentApi.createAlipayOrder("Bearer $token", request)
            .enqueue(object : Callback<com.google.gson.JsonObject> {
                override fun onResponse(call: Call<com.google.gson.JsonObject>, response: Response<com.google.gson.JsonObject>) {
                    val body = response.body()
                    val apiCode = body?.get("code")?.asInt
                    Log.d(
                        TAG,
                        "优惠弹窗创建支付宝订单返回: httpCode=${response.code()}, hasBody=${body != null}, apiCode=$apiCode"
                    )
                    if (body != null && apiCode == 0) {
                        val outerData = body.getAsJsonObject("data")
                        val innerData = outerData?.getAsJsonObject("data") ?: outerData
                        val orderString = innerData?.get("order_string")?.asString ?: innerData?.get("orderString")?.asString
                        if (!orderString.isNullOrBlank()) {
                            currentOrderId = innerData?.get("orderId")?.asLong
                            Log.d(
                                TAG,
                                "优惠弹窗支付宝订单创建成功: orderId=$currentOrderId, hasOrderString=true"
                            )
                            invokeAlipay(orderString)
                            return
                        }
                    }
                    val hasData = body?.get("data") != null
                    Log.w(
                        TAG,
                        "优惠弹窗支付宝订单创建失败: httpCode=${response.code()}, apiCode=$apiCode, hasData=$hasData"
                    )
                    Toast.makeText(context, "创建订单失败", Toast.LENGTH_SHORT).show()
                    resetButton()
                }
                override fun onFailure(call: Call<com.google.gson.JsonObject>, t: Throwable) {
                    Log.e(TAG, "优惠弹窗创建支付宝订单请求失败: ${t.message}", t)
                    resetButton()
                }
            })
    }

    private fun invokeAlipay(orderInfo: String) {
        val activity = activity ?: return
        Log.d(TAG, "优惠弹窗调起支付宝: orderId=$currentOrderId, orderInfoLength=${orderInfo.length}")
        AlipayHelper.pay(activity, orderInfo, object : AlipayHelper.AlipayCallback {
            override fun onSuccess(resultInfo: String?) {
                Log.d(TAG, "优惠弹窗支付宝 SDK 返回成功/待确认: orderId=$currentOrderId")
                queryOrderAndFinish("alipay_sdk_success")
            }
            override fun onCancel() {
                Log.w(TAG, "优惠弹窗支付宝支付取消: orderId=$currentOrderId")
                showPayFailureDialog()
            }
            override fun onFailure(errorCode: String?, errorMsg: String?) {
                Log.e(
                    TAG,
                    "优惠弹窗支付宝支付失败: orderId=$currentOrderId, errorCode=$errorCode, errorMsg=$errorMsg"
                )
                showPayFailureDialog()
            }
        })
    }

    private fun handleWechatPayResult(resultCode: Int, errorStr: String?) {
        Log.d(
            TAG,
            "优惠弹窗收到微信支付回调: orderId=$currentOrderId, resultCode=$resultCode, errorStr=$errorStr"
        )
        if (resultCode == WXPayEntryActivity.PAY_RESULT_SUCCESS) {
            queryOrderAndFinish("wechat_sdk_success")
        } else {
            showPayFailureDialog()
        }
    }

    private fun queryOrderAndFinish(trigger: String) {
        pollCount = 0
        mainHandler.removeCallbacks(pollOrderStatusRunnable)
        btnPayNow.text = "正在确认支付结果..."
        Log.d(
            TAG,
            "优惠弹窗开始确认支付结果: trigger=$trigger, orderId=$currentOrderId, paymentMethod=$paymentMethod"
        )
        pollOrderStatus()
    }

    private fun pollOrderStatus() {
        val orderId = currentOrderId
        val ctx = context

        if (orderId == null) {
            Log.w(TAG, "优惠弹窗查单跳过: orderId为空，走本地刷新兜底")
            onPaymentSuccess(confirmedByOrder = false, finalOrderState = "missing_order_id")
            return
        }

        if (ctx == null) {
            Log.w(TAG, "优惠弹窗查单跳过: context不可用, orderId=$orderId")
            onPaymentSuccess(confirmedByOrder = false, finalOrderState = "missing_context")
            return
        }

        val token = SessionManager.token(ctx)
        if (token.isNullOrBlank()) {
            Log.w(TAG, "优惠弹窗查单跳过: context或token不可用, orderId=$orderId")
            onPaymentSuccess(confirmedByOrder = false, finalOrderState = "missing_token")
            return
        }

        pollCount++
        Log.d(TAG, "优惠弹窗轮询订单状态: orderId=$orderId, attempt=$pollCount")

        paymentApi.getOrderStatus("Bearer $token", orderId)
            .enqueue(object : Callback<ApiResponse<PaymentDto.OrderStatusResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<PaymentDto.OrderStatusResponse>>,
                    response: Response<ApiResponse<PaymentDto.OrderStatusResponse>>
                ) {
                    if (!isAdded) return

                    val body = response.body()
                    val orderData = body?.data
                    val orderState = orderData?.orderState
                    Log.d(
                        TAG,
                        "优惠弹窗订单状态返回: orderId=$orderId, attempt=$pollCount, httpCode=${response.code()}, apiCode=${body?.code}, message=${body?.message}, orderState=$orderState"
                    )

                    when (orderState) {
                        "succeeded" -> {
                            orderData.user?.let { userVip ->
                                Log.d(
                                    TAG,
                                    "优惠弹窗订单确认成功并返回VIP信息: orderId=$orderId, vipLevel=${userVip.vipLevel}, vipExpireTime=${userVip.vipExpireTime}, vipName=${userVip.vipName}"
                                )
                                SessionManager.updateVipStatus(ctx, userVip.vipLevel, userVip.vipExpireTime)
                            } ?: Log.w(TAG, "优惠弹窗订单成功但未返回VIP信息: orderId=$orderId")
                            onPaymentSuccess(confirmedByOrder = true, finalOrderState = orderState)
                        }
                        "in_progress" -> {
                            if (pollCount < MAX_POLL_COUNT) {
                                Log.d(
                                    TAG,
                                    "优惠弹窗订单仍在处理中，继续轮询: orderId=$orderId, nextAttempt=${pollCount + 1}"
                                )
                                mainHandler.removeCallbacks(pollOrderStatusRunnable)
                                mainHandler.postDelayed(pollOrderStatusRunnable, POLL_INTERVAL)
                            } else {
                                Log.w(
                                    TAG,
                                    "优惠弹窗订单长时间未确认成功，走前端兜底成功流程: orderId=$orderId, finalState=$orderState, attempts=$pollCount。若会员未到账，优先排查服务端异步处理/回调"
                                )
                                onPaymentSuccess(confirmedByOrder = false, finalOrderState = orderState)
                            }
                        }
                        "failed", "cancelled" -> {
                            Log.w(
                                TAG,
                                "优惠弹窗订单确认失败: orderId=$orderId, orderState=$orderState, message=${body.message}"
                            )
                            Toast.makeText(context, "支付未完成，请重试", Toast.LENGTH_SHORT).show()
                            showPayFailureDialog()
                        }
                        else -> {
                            if (pollCount < MAX_POLL_COUNT) {
                                Log.w(
                                    TAG,
                                    "优惠弹窗订单状态未知，继续轮询: orderId=$orderId, orderState=$orderState, nextAttempt=${pollCount + 1}"
                                )
                                mainHandler.removeCallbacks(pollOrderStatusRunnable)
                                mainHandler.postDelayed(pollOrderStatusRunnable, POLL_INTERVAL)
                            } else {
                                Log.w(
                                    TAG,
                                    "优惠弹窗订单状态持续未知，走前端兜底成功流程: orderId=$orderId, finalState=$orderState, attempts=$pollCount"
                                )
                                onPaymentSuccess(confirmedByOrder = false, finalOrderState = orderState ?: "unknown")
                            }
                        }
                    }
                }

                override fun onFailure(call: Call<ApiResponse<PaymentDto.OrderStatusResponse>>, t: Throwable) {
                    Log.e(
                        TAG,
                        "优惠弹窗查询订单状态失败: orderId=$orderId, attempt=$pollCount, error=${t.message}",
                        t
                    )
                    if (!isAdded) return

                    if (pollCount < MAX_POLL_COUNT) {
                        mainHandler.removeCallbacks(pollOrderStatusRunnable)
                        mainHandler.postDelayed(pollOrderStatusRunnable, POLL_INTERVAL)
                    } else {
                        Log.w(
                            TAG,
                            "优惠弹窗查单连续失败，走前端兜底成功流程: orderId=$orderId, attempts=$pollCount。若会员未到账，需排查服务端订单状态接口或支付回调"
                        )
                        onPaymentSuccess(confirmedByOrder = false, finalOrderState = "query_failed")
                    }
                }
            })
    }

    private fun dismissBackgroundMarketingDialogs() {
        (parentFragmentManager.findFragmentByTag(WelcomeDialog.TAG) as? DialogFragment)?.dismiss()
        ActivityPopupDialog.dismissIfShowing(parentFragmentManager)
    }

    private fun onPaymentSuccess(confirmedByOrder: Boolean, finalOrderState: String?) {
        Log.d(
            TAG,
            "优惠弹窗支付成功收口: orderId=$currentOrderId, confirmedByOrder=$confirmedByOrder, finalOrderState=$finalOrderState"
        )
        refreshUserVipStatus()
        sendVipStatusChangedBroadcast()
        showPaySuccessDialog()
    }

    private fun showPaySuccessDialog() {
        pendingResultDialog = PendingResultDialog.SUCCESS
        showPendingResultDialogIfPossible()
    }

    private fun showPayFailureDialog() {
        resetButton()
        pendingResultDialog = PendingResultDialog.FAILURE
        showPendingResultDialogIfPossible()
    }

    private fun showPendingResultDialogIfPossible() {
        val pendingDialog = pendingResultDialog ?: return

        if (!isAdded) {
            Log.d(TAG, "支付结果弹窗暂缓展示：Fragment 尚未附着")
            schedulePendingResultDialogRetry()
            return
        }

        val hostActivity = activity
        if (hostActivity == null || hostActivity.isFinishing || hostActivity.isDestroyed) {
            Log.d(TAG, "支付结果弹窗暂缓展示：宿主 Activity 不可用")
            schedulePendingResultDialogRetry()
            return
        }

        val fragmentManager = parentFragmentManager
        if (fragmentManager.isStateSaved) {
            Log.d(TAG, "支付结果弹窗暂缓展示：FragmentManager 已保存状态")
            schedulePendingResultDialogRetry()
            return
        }

        when (pendingDialog) {
            PendingResultDialog.SUCCESS -> showSuccessDialogNow(fragmentManager)
            PendingResultDialog.FAILURE -> showFailureDialogNow(fragmentManager)
        }
        pendingResultDialog = null
    }

    private fun showSuccessDialogNow(fragmentManager: FragmentManager) {
        if (fragmentManager.findFragmentByTag(WelcomePaySuccessDialog.TAG) != null) {
            pendingResultDialog = null
            return
        }

        val dialog = WelcomePaySuccessDialog.newInstance()
        dialog.onConfirmClicked = {
            dismissBackgroundMarketingDialogs()
            dismiss()
        }
        dialog.show(fragmentManager, WelcomePaySuccessDialog.TAG)
    }

    private fun showFailureDialogNow(fragmentManager: FragmentManager) {
        if (fragmentManager.findFragmentByTag(WelcomePayFailureDialog.TAG) != null) {
            pendingResultDialog = null
            return
        }

        val dialog = WelcomePayFailureDialog.newInstance(displayAmount)
        dialog.onRetryClicked = {
            startPayment()
        }
        dialog.onCloseClicked = {
            dismiss()
        }
        dialog.show(fragmentManager, WelcomePayFailureDialog.TAG)
    }

    private fun refreshUserVipStatus() {
        val ctx = context ?: run {
            Log.w(TAG, "优惠弹窗刷新用户VIP状态失败: context为空")
            return
        }
        val token = SessionManager.token(ctx)
        if (token.isNullOrBlank()) {
            Log.w(TAG, "优惠弹窗刷新用户VIP状态失败: token为空")
            return
        }

        RetrofitClient.getInstance().userApi
            .getUserDetail("Bearer $token")
            .enqueue(object : Callback<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    response: Response<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>
                ) {
                    val body = response.body()
                    val userDetail = body?.data
                    if (response.isSuccessful && body?.code == 0 && userDetail != null) {
                        Log.d(
                            TAG,
                            "优惠弹窗刷新用户详情成功: vipLevel=${userDetail.vipLevel}, vipExpireAt=${userDetail.vipExpireAt}, userId=${userDetail.id}"
                        )
                        SessionManager.saveUserDetailToDbAsync(ctx, userDetail)
                    } else {
                        Log.w(
                            TAG,
                            "优惠弹窗刷新用户详情失败: httpCode=${response.code()}, apiCode=${body?.code}, message=${body?.message}"
                        )
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<com.example.lumiscan.data.remote.dto.UserDto.UserDetailResponse>>,
                    t: Throwable
                ) {
                    Log.e(TAG, "优惠弹窗刷新用户详情请求失败: ${t.message}", t)
                }
            })
    }

    private fun sendVipStatusChangedBroadcast() {
        val ctx = context ?: run {
            Log.w(TAG, "优惠弹窗发送VIP状态广播失败: context为空")
            return
        }
        val intent = Intent(VipUpgradeDialog.ACTION_VIP_STATUS_CHANGED).apply {
            setPackage(ctx.packageName)
        }
        ctx.sendBroadcast(intent)
        Log.d(TAG, "优惠弹窗已发送VIP状态变化广播: action=${VipUpgradeDialog.ACTION_VIP_STATUS_CHANGED}")
    }

    private fun schedulePendingResultDialogRetry() {
        mainHandler.removeCallbacks(pendingResultDialogRunnable)
        mainHandler.postDelayed(pendingResultDialogRunnable, 50L)
    }

    private fun resetButton() {
        btnPayNow.isEnabled = true
        updatePriceUi()
    }

    private fun updatePriceUi() {
        val amountText = displayAmount?.let { formatAmount(it) }
        tvPrice.text = amountText ?: "--"
        tvPackageName.text = displayPackageName
        btnPayNow.text = amountText?.let { "立即支付￥$it" } ?: "立即支付"
    }

    private fun applyConfiguredProduct(): Boolean {
        val product = configuredProduct ?: return false
        applyPurchaseContextToProduct(product)
        targetProductId = configuredCatalogProductId ?: product.id
        displayAmount = configuredAmount ?: resolveProductAmount(product)
        displayPackageName = product.name.ifBlank { CUSTOM_PACKAGE_NAME }
        isProductLoading = false
        updatePriceUi()
        Log.d(
            TAG,
            "支付商品使用透传配置: targetProductId=$targetProductId, configuredStorekitProductId=$configuredStorekitProductId, configuredCatalogProductId=$configuredCatalogProductId, displayAmount=$displayAmount"
        )
        return true
    }

    private fun hasConfiguredProductHint(): Boolean {
        return configuredAmount != null ||
            !configuredStorekitProductId.isNullOrBlank() ||
            configuredCatalogProductId != null ||
            configuredProduct != null
    }

    private fun applyPurchaseContextToProducts(products: List<SubscriptionDto.Product>) {
        products.forEach { product ->
            applyPurchaseContextToProduct(product)
        }
    }

    private fun applyPurchaseContextToProduct(product: SubscriptionDto.Product) {
        product.accountHasMonthlyPurchase = accountHasMonthlyPurchase
    }

    private fun resolveTargetProduct(products: List<SubscriptionDto.Product>): SubscriptionDto.Product? {
        configuredCatalogProductId?.let { expectedProductId ->
            products.firstOrNull { it.id == expectedProductId }?.let {
                return it
            }
        }

        configuredStorekitProductId?.let { expectedProductId ->
            products.firstOrNull { it.productId.equals(expectedProductId, ignoreCase = true) }?.let {
                return it
            }
        }

        configuredAmount?.let { amount ->
            val targetCents = (amount * 100).roundToInt()
            products.firstOrNull { resolveProductAmountCents(it) == targetCents }?.let {
                return it
            }
            products.firstOrNull { it.priceCents == targetCents }?.let {
                return it
            }
        }

        if (hasConfiguredProductHint()) {
            return null
        }

        return products.firstOrNull { resolveProductAmountCents(it) == (DEFAULT_AMOUNT * 100).roundToInt() }
            ?: products.firstOrNull { it.period == "month" }
    }

    private fun resolveProductAmount(product: SubscriptionDto.Product): Double {
        return resolveProductAmountCents(product) / 100.0
    }

    private fun resolveProductAmountCents(product: SubscriptionDto.Product): Int {
        return product.activeOffer?.priceCents ?: product.priceCents
    }

    private fun formatAmount(amount: Double): String {
        return String.format(Locale.CHINA, "%.2f", amount)
    }

    private fun registerPayResultReceiver() {
        val filter = IntentFilter(WXPayEntryActivity.ACTION_WECHAT_PAY_RESULT)
        requireContext().registerReceiver(payResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        mainHandler.removeCallbacks(pendingResultDialogRunnable)
        mainHandler.removeCallbacks(pollOrderStatusRunnable)
        try {
            requireContext().unregisterReceiver(payResultReceiver)
        } catch (e: Exception) {}
    }
}

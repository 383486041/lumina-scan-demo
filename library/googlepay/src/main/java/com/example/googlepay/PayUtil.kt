package com.example.googlepay

import android.app.Activity
import android.util.Log
import android.widget.Toast
import com.android.billingclient.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.*

class PayUtil {
    private val TAG: String = PayUtil::class.java.name
    private var mIsServiceConnected = false
    private var activity: Activity? = null
    private var listener: IPayListener? = null
    private var billingClient:Billing
    private val purchasesUpdatedListener =
        PurchasesUpdatedListener { billingResult, purchases ->
            // To be implemented in a later section.
        }

    fun init(activity: Activity, listener: IPayListener) {
        this.activity = activity
        this.listener = listener
        connectionService()
    }

    private var billingClient = activity?.let {
        BillingClient.newBuilder(it)
            .setListener(purchasesUpdatedListener)
            .enablePendingPurchases()
            .build()
    }

    /**
     * 购买 Google Sub 订阅 商品
     *
     * @param sku 商品id
     * @return
     */
    fun startSubPurchase(sku: String) {
        requireNotNull(billingClient) { "startSubPurchase(); error . Please call init(); first!" }

        //判断是否连接
        if (!mIsServiceConnected) connectionService()
        val skuDetailsParams = SkuDetailsParams.newBuilder()
            .setType(BillingClient.SkuType.SUBS)
            .setSkusList(listOf(sku)) //转换成数组
            .build()

        billingClient!!.querySkuDetailsAsync(skuDetailsParams,
            object : SkuDetailsResponseListener {

                override fun onSkuDetailsResponse(p0: BillingResult, p1: MutableList<SkuDetails>?) {
                    // Retrieve a value for "skuDetails" by calling querySkuDetailsAsync()
                    val billingFlowParams = BillingFlowParams.newBuilder()
                        .setSkuDetails(p1!![0])
                        .build()
                    val responseCode =
                        billingClient!!.launchBillingFlow(activity!!, billingFlowParams).responseCode
                    Log.e("nice","good")
                    // Handle the result.
                }
            })


    }

    private fun connectionService() {
        billingClient?.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    // The BillingClient is ready. You can query purchases here.
                    mIsServiceConnected = true
                }
            }

            override fun onBillingServiceDisconnected() {
                // Try to restart the connection on the next request to
                // Google Play by calling the startConnection() method.
                mIsServiceConnected = false
            }
        })

    }
}
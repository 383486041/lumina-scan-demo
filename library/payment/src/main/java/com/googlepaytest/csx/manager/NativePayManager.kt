package com.googlepaytest.csx.manager

import android.app.Activity
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.Purchase
import com.googlepaytest.csx.native_google_pay.NativeBillingClientManager
import com.googlepaytest.csx.native_google_pay.OnPurchaseCallBack

class NativePayManager : IPayManager {

    private val TAG = "PayTestActivity"

    private var mIPayListener: IPayListener? = null

    override fun init(activity: Activity, listener: IPayListener?) {
        mIPayListener = listener
        NativeBillingClientManager.init(activity, object : OnPurchaseCallBack {
            override fun responseCode(code: Int) {
                Log.d(TAG, "responseCode:  code = $code")
                mIPayListener?.responseCode(code, "")
            }

            override fun onPaySuccess(purchaseList: List<Purchase>) {
                Log.d(TAG, "onPaySuccess: $purchaseList")
                if (purchaseList.isNotEmpty()) {
//                    curPurchase = purchaseList[0]
//                    mProductId = purchaseList[0].sku
//                    mPurchaseToken = purchaseList[0].purchaseToken
                    mIPayListener?.onPaySuccess(purchaseList[0].skus[0], purchaseList[0].purchaseToken)
                } else {
                    mIPayListener?.responseCode(-1, "")
                }
            }

            override fun onUserCancel() {
                Log.d(TAG, "onUserCancel")
                mIPayListener?.onUserCancel()
            }
        })
    }

    override fun queryInAppDetail(purchaseId: String) {
        NativeBillingClientManager.queryInappDeatil(purchaseId) { _, skuDetailsList ->
        }
    }

    override fun startInAppPurchase(purchaseId: String) {
        NativeBillingClientManager.startInAppPurchase(purchaseId)
    }

    override fun startSubPurchase(purchaseId: String) {
        NativeBillingClientManager.startSubPurchase(purchaseId)
    }

    /**
     * 非订阅商品需要消费
     */
    override fun consumeAsync(curPurchase: Purchase) {
        NativeBillingClientManager.consumeAsync(
            curPurchase
        ) { billingResult, _ ->
//            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
//            }
        }
    }

    override fun queryPurchaseHistoryInApp() {
        NativeBillingClientManager.queryPurchaseHistoryAsync(
            BillingClient.SkuType.INAPP
        ) { _, purchaseHistoryRecordList ->
//            for (i in purchaseHistoryRecordList.indices) {
//
//            }
        }
    }

    override fun queryPurchaseHistorySub() {
        NativeBillingClientManager.queryPurchaseHistoryAsync(
            BillingClient.SkuType.SUBS
        ) { _, purchaseHistoryRecordList ->
//            for (i in purchaseHistoryRecordList.indices) {
//
//            }
        }
    }


}
package com.googlepaytest.csx.manager

import android.app.Activity
import android.util.Log
import com.android.billingclient.api.Purchase
import com.anjlab.android.iab.v3.BillingProcessor
import com.anjlab.android.iab.v3.BillingProcessor.IBillingHandler
import com.anjlab.android.iab.v3.PurchaseInfo
import com.googlepaytest.csx.github_google_pay.BillingManager

class GitPayManager : IPayManager {

    private var mActivity: Activity? = null

    private var mIPayListener: IPayListener? = null

    var mBillingProcessor: BillingProcessor? = null

    override fun init(activity: Activity, listener: IPayListener?) {
        val key="MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAqtxh0KAv8QkTbhTRU95FJTH4xzA9Lv4lDxDpcQgpMhUK99X00bbYMXUZgxZ3GQXKyclSjAD6fHuRmMG2SfoAP7SN1beuQFScZJhg8TQh2MV4JDh13TPBuul2uegxsvU1CrY2/VhpcSoSWPhZXUfrY0REesDoPO0iafDkaZfUiU7Hd1gj0fyypMvulH84/F3t0Hdw91kGfzmFByOwTsWloei8NJ7cfaq07f4822zGtdTMhSI5K2/mhXgzoaO9QyK5WCJ809loRhjS70IRyTV1Okg58ibalRfDBcETY67GvNcqkmoaocqq9G9foq7cPgcqNQQMgKEbNbPVEUjEllwGvwIDAQAB"
        mActivity = activity
        mIPayListener = listener
        BillingManager.init(activity, key, object : IBillingHandler {
            override fun onProductPurchased(productId: String, details: PurchaseInfo?) {
                mIPayListener?.onPaySuccess(
                    productId,
                    details?.purchaseData?.purchaseToken ?: ""
                )
            }

            override fun onPurchaseHistoryRestored() {
            }

            override fun onBillingError(errorCode: Int, error: Throwable?) {
                mIPayListener?.responseCode(errorCode, error?.message ?: "")
            }

            override fun onBillingInitialized() {
            }
        })

        mBillingProcessor = BillingManager.getBillingProcessor()
    }

    override fun queryInAppDetail(purchaseId: String) {
    }

    override fun startInAppPurchase(purchaseId: String) {
    }

    override fun startSubPurchase(purchaseId: String) {
//        mBillingProcessor?.subscribe(mActivity, purchaseId)
        Log.e("data",purchaseId)
        mBillingProcessor?.subscribe(mActivity, purchaseId)
        mBillingProcessor?.consumePurchaseAsync(purchaseId,object :
            BillingProcessor.IPurchasesResponseListener {
            override fun onPurchasesSuccess() {
                Log.e("good","ok")
            }

            override fun onPurchasesError() {
            }
        })
    }

    /**
     * 非订阅商品需要消费
     */
    override fun consumeAsync(curPurchase: Purchase) {
    }

    override fun queryPurchaseHistoryInApp() {
    }

    override fun queryPurchaseHistorySub() {
    }


}
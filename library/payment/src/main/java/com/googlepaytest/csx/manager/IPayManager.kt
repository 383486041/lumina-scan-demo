package com.googlepaytest.csx.manager

import android.app.Activity
import com.android.billingclient.api.Purchase

interface IPayManager {
    fun init(activity: Activity, listener: IPayListener?)

    fun queryInAppDetail(purchaseId: String)

    fun startInAppPurchase(purchaseId: String)

    fun startSubPurchase(purchaseId: String)

    fun consumeAsync(curPurchase: Purchase)

    fun queryPurchaseHistoryInApp()

    fun queryPurchaseHistorySub()
}
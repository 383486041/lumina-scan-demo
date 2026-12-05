package com.googlepaytest.csx.manager

interface IPayListener {
    fun onPaySuccess(productId: String, purchaseToken: String)

    fun responseCode(code: Int, msg: String)

    fun onUserCancel()
}
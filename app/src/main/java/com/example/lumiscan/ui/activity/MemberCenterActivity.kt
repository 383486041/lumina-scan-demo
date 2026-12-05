package com.example.lumiscan.ui.activity

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * 兼容旧入口的中转页。
 * 会员中心已并入订阅/充值中心，保留 Activity 仅用于承接历史路由。
 */
class MemberCenterActivity : AppCompatActivity() {

    companion object {
        @JvmStatic
        fun start(context: Context) {
            VipSubscribeActivity.start(context, entrySource = "member_center_compat")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 保留旧 Activity 入口，但实际页面统一落到新的订阅中心。
        VipSubscribeActivity.start(this, entrySource = "member_center_compat")
        finish()
    }
}

package com.example.lumiscan.ui.fragment

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.graphics.PorterDuff
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.ui.activity.AboutActivity
import com.example.lumiscan.ui.activity.AccountSecurityActivity
import com.example.lumiscan.ui.activity.CloudStorageActivity
import com.example.lumiscan.ui.activity.DocumentManagementActivity
import com.example.lumiscan.ui.activity.EditAvatarActivity
import com.example.lumiscan.ui.activity.FavoriteListActivity
import com.example.lumiscan.ui.activity.FeedbackActivity
import com.example.lumiscan.ui.activity.InviteFriendsActivity
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.activity.PrivacySettingsActivity
import com.example.lumiscan.ui.activity.VipSubscribeActivity
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.dialog.PrivacyPolicyBottomSheetDialogFragment
import com.example.lumiscan.ui.viewmodel.ProfileViewModel
import com.example.lumiscan.util.StableGlideUrl
import com.example.lumiscan.util.UrlHelper
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.events.PageEvents

/**
 * 我的Fragment
 */
class ProfileFragment : Fragment() {

    private lateinit var viewModel: ProfileViewModel

    // 缓存当前显示的头像URL，避免重复加载
    private var currentAvatarUrl: String? = null
    // 缓存当前显示的昵称，避免UI跳动
    private var currentNickname: String? = null
    private var lastUserSnapshot: UserSnapshot? = null

    // UI组件
    private lateinit var ivAvatar: ImageView
    private lateinit var tvNickname: TextView
    private lateinit var tvPhone: TextView
    private lateinit var tvLoginHint: TextView
    private lateinit var ivVerified: ImageView
    private lateinit var llVipCard: LinearLayout
    private lateinit var btnUpgradeVip: TextView
    private lateinit var tvVipTitle: TextView
    private lateinit var tvVipSubtitle: TextView
    private lateinit var tvDocumentCount: TextView
    private lateinit var tvFavoriteCount: TextView
    private lateinit var tvIdCardCount: TextView
    
    // 统计卡片
    private lateinit var llScanStat: LinearLayout
    private lateinit var llFavoriteStat: LinearLayout

    // 菜单项
    private lateinit var llAccountInfo: LinearLayout
    private lateinit var llMemberCenter: LinearLayout
    private lateinit var llIdCardFolder: LinearLayout
    private lateinit var llInviteFriends: LinearLayout
    private lateinit var llRestorePurchase: LinearLayout
    private lateinit var llCloudStorage: LinearLayout
    private lateinit var llPrivacyPolicy: LinearLayout
    private lateinit var llFeedback: LinearLayout
    private lateinit var llAboutUs: LinearLayout
    private lateinit var vMemberCenterDivider: View

    // 滚动容器
    private lateinit var scrollView: NestedScrollView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_profile, container, false)
        
        // 初始化ViewModel
        viewModel = ViewModelProvider(this)[ProfileViewModel::class.java]
        
        // 初始化UI组件
        initViews(view)
        
        // 设置点击监听
        setupClickListeners()
        
        // 观察数据变化
        observeViewModel()
        
        return view
    }

    override fun onResume() {
        super.onResume()
        // 埋点：我的页浏览
        PageEvents.trackMy(requireContext())

        val snapshot = buildUserSnapshot()
        if (snapshot != lastUserSnapshot) {
            initUserInfoFromCache()
            lastUserSnapshot = snapshot
        }
        // 始终刷新统计数据，确保扫描文件数和收藏数及时更新
        if (SessionManager.isLoggedIn(requireContext())) {
            viewModel.refreshStatisticsOnly()
        }
    }

    override fun onPause() {
        super.onPause()
        // 埋点：页面离开
        PageEvents.leave(EventIds.PAGE_MY)
    }

    /**
     * 跳转到登录页面（用于头像、昵称、VIP区域）
     */
    private fun navigateToLogin() {
        startActivity(Intent(requireContext(), PhoneLoginActivity::class.java))
    }

    /**
     * 显示登录弹窗（用于功能按钮）
     */
    private fun showLoginDialog(onSuccess: (() -> Unit)? = null) {
        val dialog = LoginBottomSheetDialogFragment()
        dialog.onLoginSuccess = {
            // 刷新界面数据
            viewModel.refresh()
            onSuccess?.invoke()
        }
        dialog.show(childFragmentManager, "LoginBottomSheet")
    }

    /**
     * 初始化UI组件
     */
    private fun initViews(view: View) {
        // 滚动容器 - 应用iOS风格弹性回弹效果
        scrollView = view.findViewById(R.id.scroll_view)
        setupBounceOverscroll(scrollView)

        // 用户信息组件
        ivAvatar = view.findViewById(R.id.ivAvatar)
        tvNickname = view.findViewById(R.id.tvNickname)
        tvPhone = view.findViewById(R.id.tvPhone)
        tvLoginHint = view.findViewById(R.id.tvLoginHint)
        ivVerified = view.findViewById(R.id.ivVerified)

        // VIP卡片
        llVipCard = view.findViewById(R.id.llVipCard)
        btnUpgradeVip = view.findViewById(R.id.btnUpgradeVip)
        tvVipTitle = view.findViewById(R.id.tvVipTitle)
        tvVipSubtitle = view.findViewById(R.id.tvVipSubtitle)

        // 统计数据
        tvDocumentCount = view.findViewById(R.id.tvDocumentCount)
        tvFavoriteCount = view.findViewById(R.id.tvFavoriteCount)
        tvIdCardCount = view.findViewById(R.id.tvIdCardCount)
        llScanStat = view.findViewById(R.id.llScanStat)
        llFavoriteStat = view.findViewById(R.id.llFavoriteStat)

        // 菜单项
        llAccountInfo = view.findViewById(R.id.llAccountInfo)
        llMemberCenter = view.findViewById(R.id.llMemberCenter)
        llIdCardFolder = view.findViewById(R.id.llIdCardFolder)
        vMemberCenterDivider = view.findViewById(R.id.vMemberCenterDivider)
        llInviteFriends = view.findViewById(R.id.llInviteFriends)
        llRestorePurchase = view.findViewById(R.id.llRestorePurchase)
        llCloudStorage = view.findViewById(R.id.llCloudStorage)
        llPrivacyPolicy = view.findViewById(R.id.llPrivacyPolicy)
        llFeedback = view.findViewById(R.id.llFeedback)
        llAboutUs = view.findViewById(R.id.llAboutUs)

        hideInviteFriendsEntry()

        // 同步初始化用户信息（避免占位符闪烁）
        initUserInfoFromCache()
    }

    private fun hideInviteFriendsEntry() {
        llInviteFriends.visibility = View.GONE

        val parent = llInviteFriends.parent as? ViewGroup ?: return
        val inviteIndex = parent.indexOfChild(llInviteFriends)
        if (inviteIndex <= 0) return

        val divider = parent.getChildAt(inviteIndex - 1)
        if (divider !is ViewGroup) {
            divider.visibility = View.GONE
        }
    }

    /**
     * 从本地缓存同步初始化用户信息（避免异步加载导致的UI闪烁）
     */
    private fun initUserInfoFromCache() {
        val context = requireContext()

        // 同步读取 SharedPreferences 中的缓存数据
        val nickname = SessionManager.getUserNickname(context)
        val phone = SessionManager.getUserPhone(context)
        val avatar = SessionManager.getUserAvatar(context)
        val vipLevel = SessionManager.getUserVipLevel(context)
        val isLoggedIn = SessionManager.isLoggedIn(context)

        if (!isLoggedIn) {
            // 未登录状态：显示默认头像和"点击登录"
            currentNickname = null
            tvNickname.text = "点击登录"
            tvNickname.setTextColor(ContextCompat.getColor(context, R.color.blue))
            tvPhone.visibility = View.GONE
            tvLoginHint.visibility = View.VISIBLE
            ivVerified.visibility = View.GONE
            ivAvatar.setImageResource(R.mipmap.default_avatar)
            ivAvatar.setBackgroundResource(R.drawable.bg_avatar_circle_normal)
            currentAvatarUrl = null
            tvDocumentCount.text = "-"
            tvFavoriteCount.text = "-"
            // 未登录显示默认VIP卡片
            updateVipCard(false, null)
            return
        }

        // 已登录状态：隐藏登录提示
        tvLoginHint.visibility = View.GONE
        // 已登录状态：显示手机号
        tvPhone.visibility = View.VISIBLE

        // 已登录状态：恢复正常颜色
        tvNickname.setTextColor(ContextCompat.getColor(context, R.color.text_primary))

        // 初始化昵称
        if (!nickname.isNullOrBlank()) {
            currentNickname = nickname
            tvNickname.text = nickname
        } else {
            tvNickname.text = ""
        }

        // 初始化手机号（脱敏显示）
        if (!phone.isNullOrBlank()) {
            tvPhone.text = maskPhone(phone)
        } else {
            tvPhone.text = ""
        }

        // 初始化 VIP 标记和头像描边
        val isVip = vipLevel > 0
        ivVerified.visibility = View.VISIBLE
        if (isVip) {
            ivVerified.setImageResource(R.drawable.vip1)
            ivVerified.clearColorFilter()
            ivAvatar.setBackgroundResource(R.drawable.bg_avatar_circle)
        } else {
            ivVerified.setImageResource(R.drawable.not_vip)
            ivVerified.clearColorFilter()
            ivAvatar.setBackgroundResource(R.drawable.bg_avatar_circle_normal)
        }

        // 初始化 VIP 卡片
        val vipExpireAt = SessionManager.getUserVipExpire(context)
        updateVipCard(isVip, vipExpireAt)

        // 初始化头像
        if (!avatar.isNullOrBlank()) {
            currentAvatarUrl = avatar
            loadAvatar(avatar)
        } else {
            ivAvatar.setImageResource(R.mipmap.default_avatar)
        }

        // 已登录状态：不重置统计数据，保持 LiveData 观察的值
        // 统计数据由 ViewModel 的 LiveData 控制，避免每次 onResume 都显示 "-"
    }

    private fun buildUserSnapshot(): UserSnapshot {
        val context = requireContext()
        return UserSnapshot(
            isLoggedIn = SessionManager.isLoggedIn(context),
            userId = SessionManager.getUserId(context),
            nickname = SessionManager.getUserNickname(context),
            phone = SessionManager.getUserPhone(context),
            avatar = SessionManager.getUserAvatar(context),
            vipLevel = SessionManager.getUserVipLevel(context),
            vipExpireAt = SessionManager.getUserVipExpire(context)
        )
    }

    /**
     * 手机号脱敏
     */
    private fun maskPhone(phone: String): String {
        return if (phone.length >= 11) {
            phone.substring(0, 3) + "****" + phone.substring(7)
        } else {
            phone
        }
    }

    /**
     * 设置点击监听
     */
    private fun setupClickListeners() {
        // VIP升级
        btnUpgradeVip.setOnClickListener { openVipSubscribe() }
        llVipCard.setOnClickListener { openVipSubscribe() }

        // 扫描文件点击
        llScanStat.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    DocumentManagementActivity.start(requireContext())
                }
            } else {
                DocumentManagementActivity.start(requireContext())
            }
        }

        // 收藏点击
        llFavoriteStat.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    FavoriteListActivity.start(requireContext())
                }
            } else {
                FavoriteListActivity.start(requireContext())
            }
        }

        // 证件夹点击
        llIdCardFolder.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    startActivity(Intent(requireContext(), com.example.lumiscan.ui.activity.idphoto.IdPhotoGalleryActivity::class.java))
                }
            } else {
                startActivity(Intent(requireContext(), com.example.lumiscan.ui.activity.idphoto.IdPhotoGalleryActivity::class.java))
            }
        }

        // 会员中心入口，实际打开充值中心
        llMemberCenter.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    openVipSubscribe()
                }
            } else {
                openVipSubscribe()
            }
        }

        // 头像点击
        ivAvatar.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                navigateToLogin()
            } else {
                val intent = Intent(requireContext(), EditAvatarActivity::class.java)
                startActivityForResult(intent, REQUEST_CODE_EDIT_AVATAR)
            }
        }

        // 昵称点击（未登录时显示"点击登录"）
        tvNickname.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                navigateToLogin()
            }
        }
        
        // 账号信息
        llAccountInfo.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    startActivity(Intent(requireContext(), AccountSecurityActivity::class.java))
                }
            } else {
                startActivity(Intent(requireContext(), AccountSecurityActivity::class.java))
            }
        }

        // 邀请有礼
        llInviteFriends.setOnClickListener {
            InviteFriendsActivity.start(requireContext())
        }

        // 恢复购买
        llRestorePurchase.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    openVipSubscribe()
                }
            } else {
                openVipSubscribe()
            }
        }

        // 云储存管理
        llCloudStorage.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    startActivity(Intent(requireContext(), CloudStorageActivity::class.java))
                }
            } else {
                startActivity(Intent(requireContext(), CloudStorageActivity::class.java))
            }
        }

        // 隐私协议
        llPrivacyPolicy.setOnClickListener {
            PrivacySettingsActivity.start(requireContext())
        }

        // 建议与反馈
        llFeedback.setOnClickListener {
            if (!SessionManager.isLoggedIn(requireContext())) {
                showLoginDialog {
                    startActivity(Intent(requireContext(), FeedbackActivity::class.java))
                }
            } else {
                startActivity(Intent(requireContext(), FeedbackActivity::class.java))
            }
        }

        // 关于我们
        llAboutUs.setOnClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
        }
    }

    /**
     * 观察ViewModel数据变化
     */
    private fun observeViewModel() {
        // 观察用户信息
        viewModel.userDetail.observe(viewLifecycleOwner) { user ->
            user?.let {
                // 只有昵称变化时才更新（避免UI跳动）
                if (currentNickname != it.nickname) {
                    currentNickname = it.nickname
                    tvNickname.text = it.nickname
                }

                // 更新手机号（脱敏）
                tvPhone.text = it.getMaskedPhone()

                // 根据 VIP 状态更新认证标记和头像描边
                ivVerified.visibility = View.VISIBLE
                if (it.isVip) {
                    ivVerified.setImageResource(R.drawable.vip1)
                    ivVerified.clearColorFilter()
                    ivAvatar.setBackgroundResource(R.drawable.bg_avatar_circle)
                } else {
                    ivVerified.setImageResource(R.drawable.not_vip)
                    ivVerified.clearColorFilter()
                    ivAvatar.setBackgroundResource(R.drawable.bg_avatar_circle_normal)
                }

                // 更新VIP卡片显示
                updateVipCard(it.isVip, it.vipExpireAt)

                // 计算实际生效的头像URL（本地缓存优先）
                val cachedAvatar = SessionManager.getUserAvatar(requireContext())
                val effectiveUrl = if (!cachedAvatar.isNullOrBlank()) cachedAvatar else it.avatar
                // 只有头像URL变化时才加载（避免重复加载导致闪烁）
                if (currentAvatarUrl != effectiveUrl) {
                    loadAvatar(effectiveUrl)
                }
            }
        }
        
        // 观察文档数量
        viewModel.documentCount.observe(viewLifecycleOwner) { count ->
            tvDocumentCount.text = count.toString()
        }
        
        // 观察收藏数量
        viewModel.favoriteCount.observe(viewLifecycleOwner) { count ->
            tvFavoriteCount.text = count.toString()
        }

        // 观察证件夹数量
        viewModel.idCardCount.observe(viewLifecycleOwner) { count ->
            tvIdCardCount.text = count.toString()
        }
        
        // 观察加载状态
        viewModel.isLoading.observe(viewLifecycleOwner) { _ ->
            // TODO: 显示/隐藏加载动画
        }
        
        // 观察错误信息
        viewModel.errorMessage.observe(viewLifecycleOwner) { message ->
            message?.let {
                showToast(it)
            }
        }
    }

    /**
     * 加载头像
     */
    private fun loadAvatar(avatarUrl: String?) {
        // 优先使用本地缓存
        val cachedAvatar = SessionManager.getUserAvatar(requireContext())
        val sourceUrl = if (!cachedAvatar.isNullOrBlank()) {
            cachedAvatar  // 优先使用本地缓存
        } else {
            avatarUrl  // 降级使用API返回的
        }

        if (sourceUrl.isNullOrBlank()) {
            currentAvatarUrl = null
            ivAvatar.setImageResource(R.mipmap.default_avatar)
            return
        }

        // 更新缓存的头像URL
        currentAvatarUrl = sourceUrl

        // 检查是否需要签名URL（私有bucket）
        val ossManager = OSSManager.getInstance(requireContext())
        if (ossManager.isPrivateOssUrl(sourceUrl)) {
            // 使用协程生成签名URL
            viewLifecycleOwner.lifecycleScope.launch {
                val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(sourceUrl)
                if (isAdded) {
                    // 使用 StableGlideUrl 避免因签名变化导致的重复加载闪烁
                    Glide.with(requireContext())
                        .load(StableGlideUrl(signedUrl, sourceUrl))
                        .transform(CircleCrop())
                        .placeholder(R.mipmap.default_avatar)
                        .error(R.mipmap.default_avatar)
                        .into(ivAvatar)
                }
            }
        } else {
            // 非私有URL，直接加载
            Glide.with(this)
                .load(sourceUrl)
                .transform(CircleCrop())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(ivAvatar)
        }
    }

    /**
     * 更新VIP卡片显示
     */
    private fun updateVipCard(isVip: Boolean, vipExpireAt: String?) {
        llVipCard.visibility = View.VISIBLE

        // 会员中心菜单项对所有已登录用户可见
        val isLoggedIn = SessionManager.isLoggedIn(requireContext())
        llMemberCenter.visibility = if (isLoggedIn) View.VISIBLE else View.GONE
        vMemberCenterDivider.visibility = if (isLoggedIn) View.VISIBLE else View.GONE

        if (isVip) {
            // 已经是VIP，显示VIP会员信息
            tvVipTitle.text = "VIP会员"
            tvVipSubtitle.text = formatVipExpireDate(vipExpireAt)
            btnUpgradeVip.text = "去续费"
        } else {
            // 非VIP，显示升级提示
            tvVipTitle.text = "升级VIP享更多专属权益"
            tvVipSubtitle.text = "升级VIP享更多专属权益"
            btnUpgradeVip.text = "去升级"
        }
    }

    /**
     * 格式化VIP到期日期
     * @param isoDate ISO 8601格式的日期字符串，如"2026-01-01T00:00:00.000Z"
     * @return 格式化后的日期，如"有效期至2026年1月1日"
     */
    private fun formatVipExpireDate(isoDate: String?): String {
        if (isoDate.isNullOrBlank()) {
            return "永久有效"
        }
        return try {
            val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.getDefault())
            inputFormat.timeZone = java.util.TimeZone.getTimeZone("UTC")
            // 处理可能带毫秒和Z后缀的情况
            val cleanDate = isoDate.replace(Regex("\\.\\d{3}Z$"), "").replace("Z", "")
            val date = inputFormat.parse(cleanDate)
            if (date != null) {
                val outputFormat = java.text.SimpleDateFormat("yyyy年M月d日", java.util.Locale.CHINESE)
                "有效期至${outputFormat.format(date)}"
            } else {
                "永久有效"
            }
        } catch (e: Exception) {
            "永久有效"
        }
    }

    /**
     * 显示Toast提示
     */
    private fun showToast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private fun openVipSubscribe() {
        // 个人页统一从这里进入订阅中心，减少散落的会员跳转分支。
        if (!SessionManager.isLoggedIn(requireContext())) {
            navigateToLogin()
            return
        }
        VipSubscribeActivity.start(requireContext(), entrySource = "profile")
    }

    /**
     * 刷新数据
     */
    fun refresh() {
        viewModel.refresh()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == Activity.RESULT_OK) {
            when (requestCode) {
                REQUEST_CODE_EDIT_AVATAR -> {
                    // 刷新头像显示
                    val avatar = SessionManager.getUserAvatar(requireContext())
                    loadAvatar(avatar)
                    // 刷新ViewModel数据
                    viewModel.refresh()
                }
            }
        }
    }

    /**
     * 为 NestedScrollView 添加iOS风格弹性回弹效果
     * 当滚动到顶部或底部边界时，内容会跟随手指移动（显示空白区域），
     * 松手后会像橡皮筋一样弹回原位
     */
    private fun setupBounceOverscroll(scrollView: NestedScrollView) {
        val contentView = scrollView.getChildAt(0) ?: return

        var startY = 0f
        var isDragging = false
        var totalDragDistance = 0f
        val maxOverscroll = 500f // 最大过度滚动距离
        val dragResistance = 2.5f // 拖拽阻力系数

        // 创建弹簧动画 - 使用较低的刚度使回弹更慢更柔和
        val springAnimation = SpringAnimation(contentView, SpringAnimation.TRANSLATION_Y, 0f).apply {
            spring = SpringForce(0f).apply {
                stiffness = SpringForce.STIFFNESS_LOW  // 降低刚度，使动画更慢
                dampingRatio = SpringForce.DAMPING_RATIO_LOW_BOUNCY  // 增加一点弹性
            }
        }

        scrollView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.y
                    isDragging = false
                    totalDragDistance = 0f
                    springAnimation.cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = event.y - startY
                    val canScrollUp = scrollView.canScrollVertically(-1)
                    val canScrollDown = scrollView.canScrollVertically(1)

                    // 检测是否到达边界
                    val atTop = !canScrollUp && deltaY > 0
                    val atBottom = !canScrollDown && deltaY < 0

                    if (atTop || atBottom) {
                        if (!isDragging) {
                            isDragging = true
                            startY = event.y
                        }
                        totalDragDistance = event.y - startY

                        // 应用阻力效果，越拉越难拉
                        val overscroll = totalDragDistance / dragResistance
                        val clampedOverscroll = overscroll.coerceIn(-maxOverscroll, maxOverscroll)
                        contentView.translationY = clampedOverscroll

                        return@setOnTouchListener true
                    } else if (isDragging) {
                        // 从边界返回正常滚动区域
                        isDragging = false
                        springAnimation.start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging || contentView.translationY != 0f) {
                        isDragging = false
                        springAnimation.start()
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    private data class UserSnapshot(
        val isLoggedIn: Boolean,
        val userId: Long,
        val nickname: String?,
        val phone: String?,
        val avatar: String?,
        val vipLevel: Int,
        val vipExpireAt: String?
    )

    companion object {
        private const val REQUEST_CODE_EDIT_AVATAR = 1001

        fun newInstance() = ProfileFragment()
    }
}

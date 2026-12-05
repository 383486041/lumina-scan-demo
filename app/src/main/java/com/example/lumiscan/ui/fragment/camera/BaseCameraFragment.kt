package com.example.lumiscan.ui.fragment.camera

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.viewmodel.UnifiedCameraViewModel

/**
 * 相机Fragment基类
 * 提供相机操作的通用功能
 */
abstract class BaseCameraFragment : Fragment(), UnifiedCameraActivity.OnBackPressedHandler {

    companion object {
        protected const val PAGE_MODE_ANIMATION_DURATION_MS = 160L
    }

    protected lateinit var viewModel: UnifiedCameraViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[UnifiedCameraViewModel::class.java]
    }

    /**
     * 获取此Fragment对应的相机模式
     */
    abstract fun getCameraMode(): CameraMode

    /**
     * 获取拍摄控制区域布局ID
     */
    abstract fun getCaptureControlLayoutId(): Int

    /**
     * 拍照成功回调
     */
    abstract fun onPhotoTaken(path: String)

    /**
     * 设置拍摄控制区域
     */
    abstract fun setupCaptureControls(container: ViewGroup)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 填充拍摄控制区域
        val activity = requireActivity() as? UnifiedCameraActivity
        val container = activity?.getCaptureControlContainer() as? FrameLayout
        container?.let {
            it.removeAllViews()
            val controlView = LayoutInflater.from(requireContext())
                .inflate(getCaptureControlLayoutId(), it, false)
            it.addView(controlView)
            setupCaptureControls(it)
        }
    }

    /**
     * 执行拍照
     */
    protected fun takePhoto() {
        viewModel.cameraManager.takePhoto(
            onSuccess = { path ->
                onPhotoTaken(path)
            },
            onError = { e ->
                Toast.makeText(
                    requireContext(),
                    "拍照失败: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    /**
     * 显示加载
     */
    protected fun showLoading(message: String = "") {
        viewModel.showLoading(message)
    }

    /**
     * 隐藏加载
     */
    protected fun hideLoading() {
        viewModel.hideLoading()
    }

    /**
     * 更新单页/多页切换滑块的位置与宽度。
     * 这类分段控件目前只在相机页使用，因此收敛到基类。
     */
    protected fun updateSegmentedIndicator(
        toggle: View,
        indicator: View,
        selectedButton: View,
        animate: Boolean,
        durationMs: Long = PAGE_MODE_ANIMATION_DURATION_MS
    ) {
        if (toggle.width == 0 || selectedButton.width == 0) {
            toggle.doOnLayout {
                updateSegmentedIndicator(
                    toggle = toggle,
                    indicator = indicator,
                    selectedButton = selectedButton,
                    animate = false,
                    durationMs = durationMs
                )
            }
            return
        }

        indicator.animate().cancel()

        val layoutParams = indicator.layoutParams
        if (layoutParams.width != selectedButton.width) {
            layoutParams.width = selectedButton.width
            indicator.layoutParams = layoutParams
        }

        val targetTranslationX = selectedButton.left.toFloat()
        if (!animate) {
            indicator.translationX = targetTranslationX
            return
        }

        if (indicator.translationX == targetTranslationX) {
            return
        }

        indicator.animate()
            .translationX(targetTranslationX)
            .setDuration(durationMs)
            .start()
    }

    /**
     * 默认返回处理（不消费事件）
     */
    override fun handleBackPressed(): Boolean = false
}

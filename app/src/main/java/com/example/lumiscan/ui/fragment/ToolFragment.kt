package com.example.lumiscan.ui.fragment

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.fragment.app.Fragment
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.ui.activity.DocumentConvertActivity
import com.example.lumiscan.ui.activity.MainActivity
import com.example.lumiscan.ui.activity.PdfSignActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.fragment.DocumentAction
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.ScanEvents
import com.example.lumiscan.analytics.enums.EntrySource
import com.example.lumiscan.analytics.enums.ScanMode

/**
 * 工具Fragment - 提供文档扫描、格式转换、导入等功能
 */
class ToolFragment : Fragment() {

    // 文档扫描
    private lateinit var llSmartScan: LinearLayout
    private lateinit var llScanId: LinearLayout
    private lateinit var llExtractText: LinearLayout
    private lateinit var llPdfSign: LinearLayout

    // 格式转换
    private lateinit var llConvertWord: LinearLayout
    private lateinit var llConvertPdf: LinearLayout
    private lateinit var llConvertExcel: LinearLayout
    private lateinit var llConvertPicture: LinearLayout
    private lateinit var llPdfSignSecondary: LinearLayout
    private lateinit var llPdfEdit: LinearLayout
    private lateinit var llPdfTextExtract: LinearLayout
    private lateinit var llPdfWatermarkRemove: LinearLayout
    private lateinit var llPdfHandwritingRemove: LinearLayout
    private lateinit var llPdfToExcel: LinearLayout
    private lateinit var llPdfToWord: LinearLayout
    private lateinit var llPdfToImages: LinearLayout
    private lateinit var llPdfToLongImage: LinearLayout
    private lateinit var llPdfContentEdit: LinearLayout

    // 证件证照
    private lateinit var llHdIdPhoto: LinearLayout
    private lateinit var llIdFolder: LinearLayout

    // 导入
    private lateinit var llImportDoc: LinearLayout
    private lateinit var llImportAlbum: LinearLayout
    private lateinit var llNewFolder: LinearLayout

    // 学习工具
    private lateinit var llTestPaperErasure: LinearLayout
    private lateinit var llRemoveWatermark: LinearLayout
    private lateinit var llCapturePpt: LinearLayout
    private lateinit var llCaptureWhiteboard: LinearLayout
    private lateinit var llCaptureHandwriting: LinearLayout

    // 滚动容器
    private lateinit var scrollView: NestedScrollView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_tool, container, false)

        initViews(view)
        setupListeners()

        return view
    }

    override fun onResume() {
        super.onResume()
        // 埋点：工具页浏览
        PageEvents.trackTools(requireContext())
    }

    override fun onPause() {
        super.onPause()
        // 埋点：页面离开
        PageEvents.leave(EventIds.PAGE_TOOLS)
    }

    private fun initViews(view: View) {
        // 滚动容器 - 应用iOS风格弹性回弹效果
        scrollView = view.findViewById(R.id.scroll_view)
        setupBounceOverscroll(scrollView)

        // 文档扫描
        llSmartScan = view.findViewById(R.id.ll_smart_scan)
        llScanId = view.findViewById(R.id.ll_scan_id)
        llExtractText = view.findViewById(R.id.ll_extract_text)
        llPdfSign = view.findViewById(R.id.ll_pdf_sign)

        // 格式转换
        llConvertWord = view.findViewById(R.id.ll_convert_word)
        llConvertPdf = view.findViewById(R.id.ll_convert_pdf)
        llConvertExcel = view.findViewById(R.id.ll_convert_excel)
        llConvertPicture = view.findViewById(R.id.ll_convert_picture)
        llPdfSignSecondary = view.findViewById(R.id.ll_pdf_sign_secondary)
        llPdfEdit = view.findViewById(R.id.ll_pdf_edit)
        llPdfTextExtract = view.findViewById(R.id.ll_pdf_text_extract)
        llPdfWatermarkRemove = view.findViewById(R.id.ll_pdf_watermark_remove)
        llPdfHandwritingRemove = view.findViewById(R.id.ll_pdf_handwriting_remove)
        llPdfToExcel = view.findViewById(R.id.ll_pdf_to_excel)
        llPdfToWord = view.findViewById(R.id.ll_pdf_to_word)
        llPdfToImages = view.findViewById(R.id.ll_pdf_to_images)
        llPdfToLongImage = view.findViewById(R.id.ll_pdf_to_long_image)
        llPdfContentEdit = view.findViewById(R.id.ll_pdf_content_edit)

        // 证件证照
        llHdIdPhoto = view.findViewById(R.id.ll_hd_id_photo)
        llIdFolder = view.findViewById(R.id.ll_id_folder)

        // 导入
        llImportDoc = view.findViewById(R.id.ll_import_doc)
        llImportAlbum = view.findViewById(R.id.ll_import_album)
        llNewFolder = view.findViewById(R.id.ll_new_folder)

        // 学习工具
        llTestPaperErasure = view.findViewById(R.id.ll_test_paper_erasure)
        llRemoveWatermark = view.findViewById(R.id.ll_remove_watermark)
        llCapturePpt = view.findViewById(R.id.ll_capture_ppt)
        llCaptureWhiteboard = view.findViewById(R.id.ll_capture_whiteboard)
        llCaptureHandwriting = view.findViewById(R.id.ll_capture_handwriting)
    }

    private fun setupListeners() {
        // 为所有功能按钮添加点击效果
        llSmartScan.addPressEffect()
        llScanId.addPressEffect()
        llExtractText.addPressEffect()
        llPdfSign.addPressEffect()
        llConvertWord.addPressEffect()
        llConvertPdf.addPressEffect()
        llConvertExcel.addPressEffect()
        llConvertPicture.addPressEffect()
        llPdfSignSecondary.addPressEffect()
        llPdfEdit.addPressEffect()
        llPdfTextExtract.addPressEffect()
        llPdfWatermarkRemove.addPressEffect()
        llPdfHandwritingRemove.addPressEffect()
        llPdfToExcel.addPressEffect()
        llPdfToWord.addPressEffect()
        llPdfToImages.addPressEffect()
        llPdfToLongImage.addPressEffect()
        llPdfContentEdit.addPressEffect()
        llHdIdPhoto.addPressEffect()
        llIdFolder.addPressEffect()
        llImportDoc.addPressEffect()
        llImportAlbum.addPressEffect()
        llNewFolder.addPressEffect()
        llTestPaperErasure.addPressEffect()
        llRemoveWatermark.addPressEffect()
        llCapturePpt.addPressEffect()
        llCaptureWhiteboard.addPressEffect()
        llCaptureHandwriting.addPressEffect()

        // 文档扫描功能
        llSmartScan.setOnClickListener {
            startScanActivity()
        }

        llScanId.setOnClickListener {
            startIdCardScanActivity()
        }

        llExtractText.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.TEXT_EXTRACT)
        }

        llPdfSign.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.start(requireContext())
            }
        }

        // 格式转换功能
        llConvertWord.setOnClickListener {
            requireLoginThen { startConvertActivity("word") }
        }

        llConvertPdf.setOnClickListener {
            requireLoginThen { startConvertActivity("pdf") }
        }

        llConvertExcel.setOnClickListener {
            requireLoginThen { startConvertActivity("excel") }
        }

        llConvertPicture.setOnClickListener {
            requireLoginThen { startConvertActivity("picture") }
        }

        llPdfSignSecondary.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.start(requireContext())
            }
        }

        llPdfEdit.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startEdit(requireContext())
            }
        }

        llPdfTextExtract.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startTextExtract(requireContext())
            }
        }

        llPdfWatermarkRemove.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startWatermarkRemove(requireContext())
            }
        }

        llPdfHandwritingRemove.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startHandwritingRemove(requireContext())
            }
        }

        llPdfToExcel.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startPdfToExcel(requireContext())
            }
        }

        llPdfToWord.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startPdfToWord(requireContext())
            }
        }

        llPdfToImages.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startPdfToImages(requireContext())
            }
        }

        llPdfToLongImage.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startPdfToLongImage(requireContext())
            }
        }

        llPdfContentEdit.setOnClickListener {
            requireLoginThen {
                PdfSignActivity.startContentEdit(requireContext())
            }
        }

        // 证件证照功能
        llHdIdPhoto.setOnClickListener {
            requireLoginThen {
                startActivity(Intent(requireContext(), com.example.lumiscan.ui.activity.idphoto.IdPhotoHomeActivity::class.java))
            }
        }

        llIdFolder.setOnClickListener {
            requireLoginThen {
                startActivity(Intent(requireContext(), com.example.lumiscan.ui.activity.idphoto.IdPhotoGalleryActivity::class.java))
            }
        }

        // 导入功能
        llImportDoc.setOnClickListener {
            requireLoginThen { openDocumentAction(DocumentAction.IMPORT_DOCUMENT) }
        }

        llImportAlbum.setOnClickListener {
            requireLoginThen { openDocumentAction(DocumentAction.IMPORT_IMAGE) }
        }

        llNewFolder.setOnClickListener {
            requireLoginThen { openDocumentAction(DocumentAction.OPEN_FOLDER_MANAGEMENT) }
        }

        // 学习工具功能
        llTestPaperErasure.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.EXAM_ERASE)
        }

        llRemoveWatermark.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.WATERMARK_REMOVE)
        }

        llCapturePpt.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.PPT_SCAN)
        }

        llCaptureWhiteboard.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.WHITEBOARD_SCAN)
        }

        llCaptureHandwriting.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.HANDWRITING_SCAN)
        }
    }

    /**
     * 为 View 添加透明度+下沉的点击效果
     */
    private fun View.addPressEffect(
        alpha: Float = 0.6f,
        translationY: Float = 4f,
        duration: Long = 80L
    ) {
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .alpha(alpha)
                        .translationY(translationY)
                        .setDuration(duration)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(duration)
                        .start()
                }
            }
            false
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

    /**
     * 启动扫描页面
     */
    private fun startScanActivity() {
        try {
            // 埋点：扫描开始
            ScanEvents.trackStart(requireContext(), ScanMode.DOCUMENT, EntrySource.TOOL_PAGE)
            UnifiedCameraActivity.start(requireContext(), CameraMode.DOCUMENT_SCAN)
        } catch (e: Exception) {
            showToast("扫描功能暂未实现")
        }
    }

    /**
     * 启动证件扫描页面
     */
    private fun startIdCardScanActivity() {
        try {
            // 埋点：证件扫描开始
            ScanEvents.trackStart(requireContext(), ScanMode.ID_CARD, EntrySource.TOOL_PAGE)
            UnifiedCameraActivity.start(requireContext(), CameraMode.ID_CARD_SCAN)
        } catch (e: Exception) {
            showToast("证件扫描功能暂未实现")
        }
    }

    /**
     * 检查登录状态，如果未登录则弹出登录弹窗，登录成功后执行回调
     */
    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(requireContext())) {
            action()
        } else {
            val loginDialog = LoginBottomSheetDialogFragment()
            loginDialog.onLoginSuccess = {
                action()
            }
            loginDialog.show(childFragmentManager, "LoginBottomSheetDialogFragment")
        }
    }

    /**
     * 启动转换页面
     * 非VIP用户也可以进入，VIP检查在点击"开始转换"按钮时进行
     */
    private fun startConvertActivity(format: String) {
        // 直接进入转换页面，VIP检查在开始转换时进行
        DocumentConvertActivity.start(requireContext(), format)
    }

    private fun showToast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    private fun openDocumentAction(action: DocumentAction) {
        val mainActivity = activity as? MainActivity
        if (mainActivity != null) {
            mainActivity.openDocumentTab(action)
        } else {
            MainActivity.start(requireContext(), MainActivity.TAB_DOCUMENT)
        }
    }

    companion object {
        fun newInstance() = ToolFragment()
    }
}

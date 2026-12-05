package com.example.lumiscan.ui.fragment.camera

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import android.graphics.RectF
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.TranslateAnimation
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.databinding.FragmentQrScanBinding

/**
 * 二维码扫描 Fragment
 * 使用 ML Kit 进行实时条码识别
 */
class QrScanFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = QrScanFragment()
    }

    private var _binding: FragmentQrScanBinding? = null
    private val binding get() = _binding!!

    private var barcodeScanner: BarcodeScanner? = null
    private var isProcessing = false
    private var scanAnimation: Animation? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            Toast.makeText(requireContext(), "从相册识别二维码功能开发中", Toast.LENGTH_SHORT).show()
        }
    }

    private val pickPdfLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            Toast.makeText(requireContext(), "PDF导入功能开发中", Toast.LENGTH_SHORT).show()
        }
    }

    override fun getCameraMode() = CameraMode.QR_SCAN

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_qr

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentQrScanBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initBarcodeScanner()
        setupImageAnalyzer()
        startScanAnimation()
        setupScanOverlay()
    }

    private fun setupScanOverlay() {
        binding.scanFrame.post {
            if (_binding == null) return@post
            
            val overlayLocation = IntArray(2)
            binding.scanOverlay.getLocationOnScreen(overlayLocation)
            
            val frameLocation = IntArray(2)
            binding.scanFrame.getLocationOnScreen(frameLocation)
            
            val left = (frameLocation[0] - overlayLocation[0]).toFloat()
            val top = (frameLocation[1] - overlayLocation[1]).toFloat()
            val right = left + binding.scanFrame.width
            val bottom = top + binding.scanFrame.height
            
            binding.scanOverlay.setTransparentRect(RectF(left, top, right, bottom))
        }
    }

    private fun startScanAnimation() {
        binding.ivScanLine.visibility = View.VISIBLE
        scanAnimation = TranslateAnimation(
            Animation.RELATIVE_TO_PARENT, 0f,
            Animation.RELATIVE_TO_PARENT, 0f,
            Animation.RELATIVE_TO_PARENT, 0f,
            Animation.RELATIVE_TO_PARENT, 0.98f
        ).apply {
            duration = 2000
            repeatCount = Animation.INFINITE
            repeatMode = Animation.REVERSE
            interpolator = LinearInterpolator()
        }
        binding.ivScanLine.startAnimation(scanAnimation)
    }

    private fun initBarcodeScanner() {
        try {
            val options = BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_QR_CODE,
                    Barcode.FORMAT_EAN_13,
                    Barcode.FORMAT_EAN_8,
                    Barcode.FORMAT_CODE_128,
                    Barcode.FORMAT_CODE_39,
                    Barcode.FORMAT_CODE_93,
                    Barcode.FORMAT_CODABAR,
                    Barcode.FORMAT_ITF,
                    Barcode.FORMAT_UPC_A,
                    Barcode.FORMAT_UPC_E
                )
                .build()
            barcodeScanner = BarcodeScanning.getClient(options)
        } catch (e: Exception) {
            barcodeScanner = null
            Toast.makeText(requireContext(), "条码扫描功能暂不可用", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupImageAnalyzer() {
        viewModel.cameraManager.setImageAnalyzer(QrCodeAnalyzer())
    }

    override fun setupCaptureControls(container: ViewGroup) {
        // 拍摄按钮（二维码模式下仅作为提示）
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            Toast.makeText(requireContext(), "请将二维码对准扫描框", Toast.LENGTH_SHORT).show()
        }

        // PDF导入
        container.findViewById<View>(R.id.btnImportPdf)?.setOnClickListener {
            pickPdfLauncher.launch("application/pdf")
        }

        // 相册导入
        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }
    }

    override fun onPhotoTaken(path: String) {
        // 二维码模式不使用拍照
    }

    /**
     * 二维码分析器
     */
    private inner class QrCodeAnalyzer : ImageAnalysis.Analyzer {
        @androidx.camera.core.ExperimentalGetImage
        override fun analyze(imageProxy: ImageProxy) {
            val scanner = barcodeScanner
            if (scanner == null) {
                imageProxy.close()
                return
            }

            val mediaImage = imageProxy.image
            if (mediaImage == null || isProcessing) {
                imageProxy.close()
                return
            }

            val image = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )

            isProcessing = true

            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    if (barcodes.isNotEmpty()) {
                        val barcode = barcodes[0]
                        requireActivity().runOnUiThread {
                            handleBarcodeResult(barcode)
                        }
                    } else {
                        isProcessing = false
                    }
                }
                .addOnFailureListener {
                    isProcessing = false
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        }
    }

    private fun handleBarcodeResult(barcode: Barcode) {
        val rawValue = barcode.rawValue ?: return

        val typeTag = if (barcode.format == Barcode.FORMAT_QR_CODE) "二维码" else "条形码"

        showBarcodeResultDialog(typeTag, rawValue)
    }

    private fun showBarcodeResultDialog(typeTag: String, content: String) {
        val dialogView = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_barcode_result, null)

        val txtTypeTag = dialogView.findViewById<TextView>(R.id.txt_type_tag)
        val txtContent = dialogView.findViewById<TextView>(R.id.txt_content)
        val btnRescan = dialogView.findViewById<Button>(R.id.btn_cancel)
        val btnDone = dialogView.findViewById<Button>(R.id.btn_copy)
        val btnCopyIcon = dialogView.findViewById<View>(R.id.btn_copy_icon)

        txtTypeTag?.text = typeTag
        txtContent?.text = content

        val dialog = MaterialAlertDialogBuilder(requireContext(), R.style.Theme_MaterialComponents_Dialog)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // 重新扫描
        btnRescan?.setOnClickListener {
            dialog.dismiss()
        }

        // 完成
        btnDone?.setOnClickListener {
            dialog.dismiss()
        }

        // 复制到剪贴板
        btnCopyIcon?.setOnClickListener {
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("扫描结果", content)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(requireContext(), "已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }

        dialog.setOnDismissListener {
            isProcessing = false
        }

        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.ivScanLine.clearAnimation()
        scanAnimation = null
        viewModel.cameraManager.setImageAnalyzer(null)
        barcodeScanner?.close()
        _binding = null
    }
}

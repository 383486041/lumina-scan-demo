package com.example.lumiscan.ui.fragment.camera

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.databinding.FragmentTextExtractBinding
import com.example.lumiscan.ui.activity.TextSelectionActivity
import com.yalantis.ucrop.UCrop
import java.io.File
import java.io.FileOutputStream

/**
 * 文字提取 Fragment
 * 支持拍照、裁剪、OCR识别
 */
class TextExtractFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = TextExtractFragment()
    }

    private var _binding: FragmentTextExtractBinding? = null
    private val binding get() = _binding!!

    private var tempCropSourceFile: File? = null
    private var tempCropOutputFile: File? = null
    private var currentPhotoPath: String? = null

    private val cropLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val resultUri = UCrop.getOutput(result.data!!)
            resultUri?.let { uri ->
                // 立即跳转到 TextSelectionActivity，OCR 在目标页面进行
                // 这样用户可以更快看到界面，提升响应速度
                navigateToTextSelection(uri)
            }
        }
        cleanupTempFiles()
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { startCrop(it) }
    }

    override fun getCameraMode() = CameraMode.TEXT_EXTRACT

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_text

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTextExtractBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
    }

    override fun setupCaptureControls(container: ViewGroup) {
        // 拍摄按钮
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            takePhoto()
        }

        // PDF导入
        container.findViewById<View>(R.id.btnImportPdf)?.setOnClickListener {
            Toast.makeText(requireContext(), "PDF导入功能开发中", Toast.LENGTH_SHORT).show()
        }

        // 相册导入
        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }
    }

    override fun onPhotoTaken(path: String) {
        currentPhotoPath = path
        startCrop(Uri.fromFile(File(path)))
    }

    private fun startCrop(sourceUri: Uri) {
        try {
            var actualSourceUri = sourceUri

            // 如果是 content:// URI，先复制到临时文件
            if ("content" == sourceUri.scheme) {
                tempCropSourceFile = File(
                    requireContext().cacheDir,
                    "crop_source_${System.currentTimeMillis()}.jpg"
                )
                requireContext().contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tempCropSourceFile!!).use { output ->
                        input.copyTo(output)
                    }
                }
                actualSourceUri = FileProvider.getUriForFile(
                    requireContext(),
                    "${requireContext().packageName}.fileprovider",
                    tempCropSourceFile!!
                )
            }

            tempCropOutputFile = File(
                requireContext().cacheDir,
                "crop_result_${System.currentTimeMillis()}.jpg"
            )
            val destinationUri = Uri.fromFile(tempCropOutputFile)

            // 配置 UCrop 选项
            val options = UCrop.Options().apply {
                setCompressionQuality(95)
                setToolbarColor(Color.BLACK)
                setStatusBarColor(Color.BLACK)
                setToolbarWidgetColor(Color.WHITE)  // 工具栏按钮颜色（包括确认勾选）
                setRootViewBackgroundColor(Color.BLACK)
                setActiveControlsWidgetColor(requireContext().getColor(R.color.colorPrimary))
                setFreeStyleCropEnabled(true)
                setShowCropFrame(true)
                setShowCropGrid(true)
                setToolbarTitle("选择识别区域")
            }

            val cropIntent = UCrop.of(actualSourceUri, destinationUri)
                .withOptions(options)
                .getIntent(requireContext())

            cropLauncher.launch(cropIntent)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "启动裁剪失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 裁剪完成后立即跳转到 TextSelectionActivity
     * OCR 识别将在目标页面进行，这样用户可以更快看到界面
     */
    private fun navigateToTextSelection(imageUri: Uri) {
        val tempPath = if ("file" == imageUri.scheme) {
            imageUri.path
        } else {
            // content:// 协议，复制到临时文件
            val tempFile = File(
                requireContext().externalCacheDir,
                "album_import_${System.currentTimeMillis()}.jpg"
            )
            requireContext().contentResolver.openInputStream(imageUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
            tempFile.absolutePath
        }

        if (tempPath == null) {
            Toast.makeText(requireContext(), "无法获取图片路径", Toast.LENGTH_SHORT).show()
            return
        }

        // 将裁剪后的图片复制到持久化目录，避免临时文件被清理后上传失败
        val persistentPath = copyToPersistentStorage(tempPath)
        if (persistentPath == null) {
            Toast.makeText(requireContext(), "保存图片失败", Toast.LENGTH_SHORT).show()
            return
        }

        // 裁剪完成后直接进入文字提取页面，不在此处做会员拦截
        TextSelectionActivity.startWithPendingOcr(requireActivity(), persistentPath)
        requireActivity().finish()
    }

    /**
     * 将图片复制到持久化存储目录
     * 避免临时文件在 Fragment 销毁时被清理
     */
    private fun copyToPersistentStorage(sourcePath: String): String? {
        return try {
            val sourceFile = File(sourcePath)
            if (!sourceFile.exists()) return null

            // 使用 filesDir 下的 text_extract 目录存储
            val destDir = File(requireContext().filesDir, "text_extract")
            if (!destDir.exists()) destDir.mkdirs()

            val destFile = File(destDir, "ocr_${System.currentTimeMillis()}.jpg")
            sourceFile.copyTo(destFile, overwrite = true)

            destFile.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 清理裁剪临时源文件（裁剪完成后调用）
     * 注意：不要删除输出文件，因为 OCR 还需要读取
     */
    private fun cleanupTempFiles() {
        tempCropSourceFile?.delete()
        tempCropSourceFile = null
    }

    /**
     * 清理所有临时文件（Fragment 销毁时调用）
     */
    private fun cleanupAllTempFiles() {
        tempCropSourceFile?.delete()
        tempCropOutputFile?.delete()
        tempCropSourceFile = null
        tempCropOutputFile = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cleanupAllTempFiles()
        _binding = null
    }
}

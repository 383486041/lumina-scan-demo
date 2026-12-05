package com.example.lumiscan.ui.activity

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import android.view.View
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.UserDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 编辑头像页面
 */
class EditAvatarActivity : AppCompatActivity() {

    private lateinit var ivAvatar: ImageView
    private lateinit var btnSelectFromGallery: Button
    private lateinit var btnTakePhoto: Button
    private lateinit var btnSave: Button
    private lateinit var layoutPermissionOverlay: View
    private lateinit var btnPermissionBack: Button
    private lateinit var btnPermissionGrant: Button

    private var selectedImageUri: Uri? = null
    private var currentPhotoPath: String? = null
    private var isUploading = false
    private var pendingPermissionAction: (() -> Unit)? = null

    companion object {
        private const val TAG = "EditAvatarActivity"
        private const val REQUEST_IMAGE_PICK = 1001
        private const val REQUEST_IMAGE_CAPTURE = 1002
        private const val REQUEST_PERMISSION = 1003
        private const val MAX_IMAGE_SIZE = 512 // 压缩后最大尺寸512x512
        private const val IMAGE_QUALITY = 85 // JPEG压缩质量
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit_avatar)

        initViews()
        setupListeners()
        loadCurrentAvatar()

        // 检查权限，如果没有权限则显示权限引导对话框
        checkAndShowPermissionDialog()
    }

    /**
     * 检查权限状态，如果没有权限则显示权限引导对话框
     */
    private fun checkAndShowPermissionDialog() {
        if (!checkAllPermissionsGranted()) {
            showPermissionDialog()
        }
    }

    /**
     * 检查所有需要的权限是否已授予（存储权限和相机权限）
     */
    private fun checkAllPermissionsGranted(): Boolean {
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        val cameraGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        return storageGranted && cameraGranted
    }

    /**
     * 显示权限引导悬浮层
     */
    private fun showPermissionDialog() {
        layoutPermissionOverlay.visibility = View.VISIBLE
    }

    private fun initViews() {
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        ivAvatar = findViewById(R.id.ivAvatar)
        btnSelectFromGallery = findViewById(R.id.btnSelectFromGallery)
        btnTakePhoto = findViewById(R.id.btnTakePhoto)
        btnSave = findViewById(R.id.btnSave)

        // 权限悬浮层
        layoutPermissionOverlay = findViewById(R.id.layoutPermissionOverlay)
        btnPermissionBack = findViewById(R.id.btnPermissionBack)
        btnPermissionGrant = findViewById(R.id.btnPermissionGrant)

        // 权限悬浮层按钮监听
        btnPermissionBack.setOnClickListener {
            // 返回 - 关闭页面
            finish()
        }
        btnPermissionGrant.setOnClickListener {
            // 立即授权 - 请求权限
            layoutPermissionOverlay.visibility = View.GONE
            requestPermission()
        }
    }

    private fun setupListeners() {
        btnSelectFromGallery.setOnClickListener {
            if (checkPermission()) {
                selectFromGallery()
            } else {
                pendingPermissionAction = { selectFromGallery() }
                requestPermission()
            }
        }

        btnTakePhoto.setOnClickListener {
            if (checkCameraPermission()) {
                takePhoto()
            } else {
                pendingPermissionAction = { takePhoto() }
                requestPermission()
            }
        }

        btnSave.setOnClickListener {
            uploadAvatar()
        }
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadCurrentAvatar() {
        val avatar = SessionManager.getUserAvatar(this)
        if (!avatar.isNullOrBlank()) {
            Glide.with(this)
                .load(avatar)
                .transform(CircleCrop())
                .placeholder(R.drawable.ic_default_avatar)
                .error(R.drawable.ic_default_avatar)
                .into(ivAvatar)
        } else {
            ivAvatar.setImageResource(R.drawable.ic_default_avatar)
        }
    }

    private fun checkPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermission() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.CAMERA)
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.CAMERA
            )
        }
        ActivityCompat.requestPermissions(this, permissions, REQUEST_PERMISSION)
    }

    private fun selectFromGallery() {
        val intent = Intent(Intent.ACTION_PICK).apply {
            type = "image/*"
        }
        startActivityForResult(intent, REQUEST_IMAGE_PICK)
    }

    private fun takePhoto() {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        val photoFile: File? = try {
            createImageFile()
        } catch (ex: IOException) {
            Log.e(TAG, "Error creating image file", ex)
            null
        }

        photoFile?.also {
            val photoURI: Uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                it
            )
            currentPhotoPath = it.absolutePath
            intent.putExtra(MediaStore.EXTRA_OUTPUT, photoURI)
            startActivityForResult(intent, REQUEST_IMAGE_CAPTURE)
        }
    }

    @Throws(IOException::class)
    private fun createImageFile(): File {
        val timeStamp = System.currentTimeMillis()
        val imageFileName = "AVATAR_$timeStamp"
        val storageDir = cacheDir
        return File.createTempFile(imageFileName, ".jpg", storageDir)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == Activity.RESULT_OK) {
            when (requestCode) {
                REQUEST_IMAGE_PICK -> {
                    data?.data?.let { uri ->
                        selectedImageUri = uri
                        displaySelectedImage(uri)
                    }
                }
                REQUEST_IMAGE_CAPTURE -> {
                    currentPhotoPath?.let { path ->
                        selectedImageUri = Uri.fromFile(File(path))
                        displaySelectedImage(Uri.fromFile(File(path)))
                    }
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSION) {
            // 检查所有请求的权限是否都已授予
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (allGranted) {
                // 权限授予后执行之前保存的操作
                pendingPermissionAction?.invoke()
            } else {
                Toast.makeText(this, "需要权限才能选择图片", Toast.LENGTH_SHORT).show()
            }
            pendingPermissionAction = null
        }
    }

    private fun displaySelectedImage(uri: Uri) {
        try {
            Glide.with(this)
                .load(uri)
                .transform(CircleCrop())
                .into(ivAvatar)
            btnSave.isEnabled = true
        } catch (e: Exception) {
            Log.e(TAG, "Error displaying image", e)
            Toast.makeText(this, "图片加载失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun uploadAvatar() {
        if (isUploading) {
            return
        }

        val uri = selectedImageUri
        if (uri == null) {
            Toast.makeText(this, "请先选择头像", Toast.LENGTH_SHORT).show()
            return
        }

        isUploading = true
        btnSave.isEnabled = false
        btnSave.text = "上传中..."

        lifecycleScope.launch {
            try {
                val compressedFile = withContext(Dispatchers.IO) { compressImage(uri) }
                if (compressedFile == null) {
                    showUploadError("图片处理失败")
                    return@launch
                }

                val token = SessionManager.token(this@EditAvatarActivity)
                if (token.isNullOrBlank()) {
                    showUploadError("未登录，请重新登录")
                    return@launch
                }

                // 调试：打印用户ID
                val userId = SessionManager.getUserId(this@EditAvatarActivity)
                Log.d(TAG, "Current userId in SessionManager: $userId")

                val uploadResult = uploadAvatarToOss(compressedFile)
                if (uploadResult.isSuccess) {
                    val avatarUrl = uploadResult.getOrThrow()
                    Log.d(TAG, "Avatar uploaded to OSS: $avatarUrl")
                    updateUserProfile(avatarUrl)
                } else {
                    val error = uploadResult.exceptionOrNull()
                    Log.e(TAG, "Avatar upload failed: ${error?.message}")
                    showUploadError(OSSManager.getUserFriendlyError(error))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error uploading avatar", e)
                showUploadError(OSSManager.getUserFriendlyError(e))
            }
        }
    }

    /**
     * 上传头像到 OSS，返回可用的头像 URL
     */
    private suspend fun uploadAvatarToOss(file: File): Result<String> {
        val ossManager = OSSManager.getInstance(applicationContext)
        return ossManager.uploadFile(
            localFilePath = file.absolutePath,
            fileType = LocalFileEntity.TYPE_AVATAR
        ) { progress ->
            runOnUiThread {
                btnSave.text = "上传中...${progress}%"
            }
        }
    }

    private fun compressImage(uri: Uri): File? {
        return try {
            val inputStream = contentResolver.openInputStream(uri)
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream?.close()

            if (originalBitmap == null) {
                return null
            }

            // 修正图片旋转
            val rotatedBitmap = rotateImageIfRequired(uri, originalBitmap)

            // 计算缩放比例
            val width = rotatedBitmap.width
            val height = rotatedBitmap.height
            val maxDimension = maxOf(width, height)

            val scaledBitmap = if (maxDimension > MAX_IMAGE_SIZE) {
                val scale = MAX_IMAGE_SIZE.toFloat() / maxDimension
                val newWidth = (width * scale).toInt()
                val newHeight = (height * scale).toInt()
                Bitmap.createScaledBitmap(rotatedBitmap, newWidth, newHeight, true)
            } else {
                rotatedBitmap
            }

            // 保存到临时文件
            val compressedFile = File(cacheDir, "avatar_compressed_${System.currentTimeMillis()}.jpg")
            FileOutputStream(compressedFile).use { out ->
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, IMAGE_QUALITY, out)
            }

            // 回收Bitmap
            if (scaledBitmap != rotatedBitmap) {
                scaledBitmap.recycle()
            }
            if (rotatedBitmap != originalBitmap) {
                rotatedBitmap.recycle()
            }
            originalBitmap.recycle()

            Log.d(TAG, "Compressed image size: ${compressedFile.length() / 1024}KB")
            compressedFile
        } catch (e: Exception) {
            Log.e(TAG, "Error compressing image", e)
            null
        }
    }

    @Throws(IOException::class)
    private fun rotateImageIfRequired(uri: Uri, bitmap: Bitmap): Bitmap {
        val inputStream = contentResolver.openInputStream(uri) ?: return bitmap
        
        val exif = ExifInterface(inputStream)
        inputStream.close()

        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )

        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> rotateImage(bitmap, 90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> rotateImage(bitmap, 180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> rotateImage(bitmap, 270f)
            else -> bitmap
        }
    }

    private fun rotateImage(bitmap: Bitmap, degree: Float): Bitmap {
        val matrix = Matrix()
        matrix.postRotate(degree)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun updateUserProfile(avatarUrl: String) {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            showUploadError("未登录，请重新登录")
            return
        }

        val userApi = RetrofitClient.getInstance().getUserApi()
        val request = UserDto.UpdateAvatarRequest(avatar = avatarUrl)

        Log.d(TAG, "========== Updating User Profile ==========")
        Log.d(TAG, "Avatar URL: $avatarUrl")
        Log.d(TAG, "Request - avatar: ${request.avatar}")
        Log.d(TAG, "==========================================")

        userApi.updateUserDetail("Bearer $token", request)
            .enqueue(object : Callback<ApiResponse<UserDto.UserDetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<UserDto.UserDetailResponse>>,
                    response: Response<ApiResponse<UserDto.UserDetailResponse>>
                ) {
                    if (response.isSuccessful) {
                        val body = response.body()
                        if (body?.code == 0) {
                            Log.d(TAG, "Profile update success")
                            // 更新成功，保存到本地并关闭页面
                            handleUploadSuccess(avatarUrl)
                        } else {
                            Log.e(TAG, "Profile update failed: ${body?.message}")
                            showUploadError(body?.message ?: "更新资料失败")
                        }
                    } else {
                        Log.e(TAG, "Profile update error: ${response.code()}")
                        if (response.code() == 401) {
                            showUploadError("登录已过期，请重新登录")
                        } else {
                            showUploadError("更新资料失败: ${response.code()}")
                        }
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<UserDto.UserDetailResponse>>,
                    t: Throwable
                ) {
                    Log.e(TAG, "Profile update network error", t)
                    showUploadError("网络错误: ${t.message}")
                }
            })
    }

    private fun handleUploadSuccess(avatarUrl: String) {
        // 更新本地缓存
        SessionManager.saveUserAvatar(this, avatarUrl)

        Toast.makeText(this, "头像上传成功", Toast.LENGTH_SHORT).show()

        // 返回结果
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun showUploadError(message: String) {
        isUploading = false
        btnSave.isEnabled = true
        btnSave.text = "保存"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}

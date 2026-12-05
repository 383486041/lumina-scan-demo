package com.example.lumiscan.ui.activity

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.UserApi
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.ui.adapter.DeviceAdapter
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.util.DeviceInfoUtil
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 登录设备管理页面
 */
class DeviceManageActivity : AppCompatActivity() {

    private lateinit var rvDeviceList: RecyclerView
    private lateinit var layoutLoading: View
    private lateinit var layoutEmpty: View
    private lateinit var layoutError: View
    private lateinit var btnRetry: Button

    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var userApi: UserApi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_device_manage)

        userApi = RetrofitClient.getInstance().userApi
        initViews()
        setupListeners()
        loadDeviceList()
    }

    private fun initViews() {
        // 返回按钮
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        // 各种状态布局
        rvDeviceList = findViewById(R.id.rvDeviceList)
        layoutLoading = findViewById(R.id.layoutLoading)
        layoutEmpty = findViewById(R.id.layoutEmpty)
        layoutError = findViewById(R.id.layoutError)
        btnRetry = findViewById(R.id.btnRetry)

        // 设置RecyclerView
        deviceAdapter = DeviceAdapter(mutableListOf()) { device ->
            showLogoutConfirmDialog(device)
        }
        rvDeviceList.layoutManager = LinearLayoutManager(this)
        rvDeviceList.adapter = deviceAdapter
    }

    private fun setupListeners() {
        btnRetry.setOnClickListener {
            loadDeviceList()
        }
    }

    /**
     * 加载设备列表
     */
    private fun loadDeviceList() {
        showLoading()

        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            showError()
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }

        val authorization = "Bearer $token"
        userApi.getDeviceList(authorization).enqueue(object : Callback<ApiResponse<UserDto.DeviceListResponse>> {
            override fun onResponse(
                call: Call<ApiResponse<UserDto.DeviceListResponse>>,
                response: Response<ApiResponse<UserDto.DeviceListResponse>>
            ) {
                if (response.isSuccessful) {
                    val apiResponse = response.body()
                    if (apiResponse != null && apiResponse.code == 0) {
                        val devices = apiResponse.data?.devices ?: emptyList()
                        if (devices.isEmpty()) {
                            showEmpty()
                        } else {
                            // 增强设备信息显示
                            val enrichedDevices = enrichDeviceInfo(devices)
                            showDeviceList(enrichedDevices)
                        }
                    } else {
                        showError()
                        Toast.makeText(
                            this@DeviceManageActivity,
                            apiResponse?.message ?: "加载失败",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    showError()
                    Toast.makeText(
                        this@DeviceManageActivity,
                        "网络错误: ${response.code()}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            override fun onFailure(call: Call<ApiResponse<UserDto.DeviceListResponse>>, t: Throwable) {
                showError()
                Toast.makeText(
                    this@DeviceManageActivity,
                    "网络错误: ${t.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
    }

    /**
     * 显示退出登录确认对话框
     */
    private fun showLogoutConfirmDialog(device: UserDto.DeviceInfo) {
        ConfirmDialogs.showConfirm(
            context = this,
            title = getString(R.string.device_logout_confirm_title),
            message = getString(R.string.device_logout_confirm_message),
            positiveText = getString(R.string.common_confirm),
            negativeText = getString(R.string.common_cancel)
        ) {
            logoutDevice(device)
        }
    }

    /**
     * 退出登录设备
     */
    private fun logoutDevice(device: UserDto.DeviceInfo) {
        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }

        val authorization = "Bearer $token"
        userApi.logoutDevice(authorization, device.id).enqueue(object : Callback<ApiResponse<Any>> {
            override fun onResponse(
                call: Call<ApiResponse<Any>>,
                response: Response<ApiResponse<Any>>
            ) {
                if (response.isSuccessful) {
                    val apiResponse = response.body()
                    if (apiResponse != null && apiResponse.code == 0) {
                        Toast.makeText(
                            this@DeviceManageActivity,
                            R.string.device_logout_success,
                            Toast.LENGTH_SHORT
                        ).show()
                        // 从列表中移除该设备
                        deviceAdapter.removeDevice(device.id)
                        
                        // 如果列表为空，显示空状态
                        if (deviceAdapter.itemCount == 0) {
                            showEmpty()
                        }
                    } else {
                        Toast.makeText(
                            this@DeviceManageActivity,
                            apiResponse?.message ?: getString(R.string.device_logout_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        this@DeviceManageActivity,
                        getString(R.string.device_logout_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                Toast.makeText(
                    this@DeviceManageActivity,
                    getString(R.string.device_logout_failed) + ": ${t.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
    }

    /**
     * 显示加载中状态
     */
    private fun showLoading() {
        layoutLoading.visibility = View.VISIBLE
        layoutEmpty.visibility = View.GONE
        layoutError.visibility = View.GONE
        rvDeviceList.visibility = View.GONE
    }

    /**
     * 显示设备列表
     */
    private fun showDeviceList(devices: List<UserDto.DeviceInfo>) {
        layoutLoading.visibility = View.GONE
        layoutEmpty.visibility = View.GONE
        layoutError.visibility = View.GONE
        rvDeviceList.visibility = View.VISIBLE
        deviceAdapter.updateDevices(devices)
    }

    /**
     * 显示空状态
     */
    private fun showEmpty() {
        layoutLoading.visibility = View.GONE
        layoutEmpty.visibility = View.VISIBLE
        layoutError.visibility = View.GONE
        rvDeviceList.visibility = View.GONE
    }

    /**
     * 显示错误状态
     */
    private fun showError() {
        layoutLoading.visibility = View.GONE
        layoutEmpty.visibility = View.GONE
        layoutError.visibility = View.VISIBLE
        rvDeviceList.visibility = View.GONE
    }

    /**
     * 增强设备信息
     * 对于当前设备，如果服务器返回的信息不完整，使用本地设备信息补充
     */
    private fun enrichDeviceInfo(devices: List<UserDto.DeviceInfo>): List<UserDto.DeviceInfo> {
        val currentDeviceInfo = DeviceInfoUtil.getDeviceSummary(this)
        val currentDeviceName = currentDeviceInfo.deviceName.takeIf { it.isNotBlank() }
            ?: currentDeviceInfo.deviceModel

        return devices.map { device ->
            if (device.isCurrent) {
                // 当前设备：使用本地信息补充
                UserDto.DeviceInfo(
                    id = device.id,
                    deviceId = device.deviceId,
                    deviceName = device.deviceName?.takeIf { it.isNotBlank() }
                        ?: currentDeviceName,
                    deviceType = device.deviceType?.takeIf { it.isNotBlank() }
                        ?: currentDeviceInfo.deviceType,
                    deviceModel = device.deviceModel?.takeIf { it.isNotBlank() }
                        ?: currentDeviceInfo.deviceModel,
                    platform = device.platform?.takeIf { it.isNotBlank() }
                        ?: currentDeviceInfo.platform,
                    ipAddress = device.ipAddress,
                    location = device.location,
                    loginTime = device.loginTime,
                    lastActiveTime = device.lastActiveTime,
                    isCurrent = true
                )
            } else {
                device
            }
        }
    }
}

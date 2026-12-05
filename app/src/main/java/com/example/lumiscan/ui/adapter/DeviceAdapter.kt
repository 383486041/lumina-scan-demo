package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.UserDto
import java.text.SimpleDateFormat
import java.util.*

/**
 * 设备列表适配器
 */
class DeviceAdapter(
    private val devices: MutableList<UserDto.DeviceInfo>,
    private val onLogoutClick: (UserDto.DeviceInfo) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_device, parent, false)
        return DeviceViewHolder(view)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        val device = devices[position]
        holder.bind(device)
    }

    override fun getItemCount(): Int = devices.size

    /**
     * 更新设备列表
     */
    fun updateDevices(newDevices: List<UserDto.DeviceInfo>) {
        devices.clear()
        devices.addAll(newDevices)
        notifyDataSetChanged()
    }

    /**
     * 移除设备
     */
    fun removeDevice(deviceId: Long) {
        val position = devices.indexOfFirst { it.id == deviceId }
        if (position != -1) {
            devices.removeAt(position)
            notifyItemRemoved(position)
        }
    }

    inner class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivDeviceIcon: ImageView = itemView.findViewById(R.id.ivDeviceIcon)
        private val tvDeviceName: TextView = itemView.findViewById(R.id.tvDeviceName)
        private val tvCurrentDevice: TextView = itemView.findViewById(R.id.tvCurrentDevice)
        private val tvDeviceModel: TextView = itemView.findViewById(R.id.tvDeviceModel)
        private val layoutLoginTime: View = itemView.findViewById(R.id.layoutLoginTime)
        private val tvLoginTime: TextView = itemView.findViewById(R.id.tvLoginTime)
        private val layoutLoginLocation: View = itemView.findViewById(R.id.layoutLoginLocation)
        private val tvLoginLocation: TextView = itemView.findViewById(R.id.tvLoginLocation)
        private val layoutLoginIp: View = itemView.findViewById(R.id.layoutLoginIp)
        private val tvLoginIp: TextView = itemView.findViewById(R.id.tvLoginIp)
        private val btnLogoutDevice: TextView = itemView.findViewById(R.id.btnLogoutDevice)

        fun bind(device: UserDto.DeviceInfo) {
            // 设置设备名称 - 优先显示设备型号，其次设备名称，最后显示设备类型
            val deviceName = when {
                !device.deviceModel.isNullOrBlank() -> device.deviceModel!!
                !device.deviceName.isNullOrBlank() -> device.deviceName!!
                else -> getDeviceTypeString(device.deviceType)
            }
            tvDeviceName.text = deviceName

            // 设置设备型号和操作系统版本
            val modelText = buildString {
                // 如果设备名称已经显示了型号，这里就只显示系统版本
                if (device.deviceModel.isNullOrBlank() || device.deviceModel != deviceName) {
                    device.deviceModel?.let { append(it) }
                    if (!device.deviceModel.isNullOrBlank() && !device.osVersion.isNullOrBlank()) {
                        append(" · ")
                    }
                }
                device.osVersion?.let { append(it) }
            }
            tvDeviceModel.text = modelText.ifBlank { 
                getDeviceTypeString(device.deviceType)
            }

            // 设置登录时间
            val loginTimeText = if (!device.lastActiveTime.isNullOrBlank()) {
                "最后活跃: " + formatTime(device.lastActiveTime)
            } else if (!device.loginTime.isNullOrBlank()) {
                "登录时间: " + formatTime(device.loginTime)
            } else {
                ""
            }
            tvLoginTime.text = loginTimeText
            layoutLoginTime.visibility = if (loginTimeText.isBlank()) View.GONE else View.VISIBLE

            // 设置登录地点
            val locationText = device.loginLocation ?: ""
            tvLoginLocation.text = if (locationText.isNotBlank()) "地点: $locationText" else ""
            layoutLoginLocation.visibility = if (locationText.isBlank()) View.GONE else View.VISIBLE

            // 设置登录IP
            val ipText = device.loginIp ?: ""
            tvLoginIp.text = if (ipText.isNotBlank()) "IP: $ipText" else ""
            layoutLoginIp.visibility = if (ipText.isBlank()) View.GONE else View.VISIBLE

            // 设置设备图标 - 根据 platform 或 deviceType 判断
            val iconRes = when {
                device.platform?.lowercase()?.contains("android") == true -> R.drawable.ic_device_android
                device.platform?.lowercase()?.contains("ios") == true -> R.drawable.ic_device_ios
                device.deviceType?.lowercase()?.contains("android") == true -> R.drawable.ic_device_android
                device.deviceType?.lowercase()?.contains("iphone") == true -> R.drawable.ic_device_ios
                device.deviceType?.lowercase()?.contains("ipad") == true -> R.drawable.ic_device_ios
                device.deviceType?.lowercase()?.contains("ios") == true -> R.drawable.ic_device_ios
                device.deviceType?.lowercase()?.contains("web") == true -> R.drawable.ic_device_web
                else -> R.drawable.ic_device_unknown
            }
            ivDeviceIcon.setImageResource(iconRes)

            // 当前设备标签和退出按钮
            if (device.isCurrent) {
                tvCurrentDevice.visibility = View.VISIBLE
                btnLogoutDevice.visibility = View.GONE  // 当前设备不显示退出登录按钮
            } else {
                tvCurrentDevice.visibility = View.GONE
                btnLogoutDevice.visibility = View.VISIBLE
                btnLogoutDevice.setOnClickListener {
                    onLogoutClick(device)
                }
            }
        }

        /**
         * 获取设备类型字符串
         */
        private fun getDeviceTypeString(deviceType: String?): String {
            val type = deviceType?.lowercase() ?: ""
            return when {
                type.contains("android") -> itemView.context.getString(R.string.device_type_android)
                type.contains("iphone") || type.contains("ipad") || type.contains("ios") ->
                    itemView.context.getString(R.string.device_type_ios)
                type.contains("web") -> itemView.context.getString(R.string.device_type_web)
                else -> itemView.context.getString(R.string.device_type_unknown)
            }
        }

        /**
         * 格式化时间
         * 将UTC时间转换为本地时间显示，使用当前系统时间计算时间差
         */
        private fun formatTime(timeString: String?): String {
            if (timeString.isNullOrBlank()) return ""
            
            return try {
                // 尝试多种ISO 8601格式
                val formats = listOf(
                    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss",
                    "yyyy-MM-dd HH:mm:ss"
                )
                
                var date: Date? = null
                for (format in formats) {
                    try {
                        val inputFormat = SimpleDateFormat(format, Locale.getDefault())
                        inputFormat.timeZone = TimeZone.getTimeZone("UTC")
                        date = inputFormat.parse(timeString)
                        if (date != null) break
                    } catch (e: Exception) {
                        continue
                    }
                }
                
                if (date != null) {
                    // 获取当前系统时间
                    val now = System.currentTimeMillis()
                    val diff = now - date.time
                    
                    // 处理未来时间（可能是时区问题）
                    if (diff < 0) {
                        val outputFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        return outputFormat.format(date)
                    }
                    
                    val seconds = diff / 1000
                    val minutes = seconds / 60
                    val hours = minutes / 60
                    val days = hours / 24

                    when {
                        days >= 1 -> {
                            // 超过1天，显示具体日期时间
                            val outputFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                            outputFormat.format(date)
                        }
                        hours >= 1 -> "${hours}小时前"
                        minutes >= 1 -> "${minutes}分钟前"
                        seconds >= 10 -> "${seconds}秒前"
                        else -> "刚刚"
                    }
                } else {
                    timeString
                }
            } catch (e: Exception) {
                e.printStackTrace()
                timeString
            }
        }
    }
}


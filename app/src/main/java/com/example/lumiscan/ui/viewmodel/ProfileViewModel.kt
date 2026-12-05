package com.example.lumiscan.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.UserApi
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.data.local.database.mapper.UserMapper
import com.example.lumiscan.domain.model.User
import com.example.lumiscan.util.DebugHelper
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 我的页面ViewModel
 */
class ProfileViewModel(application: Application) : AndroidViewModel(application) {

    private val userApi: UserApi = RetrofitClient.getInstance().getUserApi()
    private val documentDao = AppDatabase.getDatabase(application).documentDao()

    // 用户信息（可空，因为登出时需要设置为null）
    private val _userDetail = MutableLiveData<User?>()
    val userDetail: LiveData<User?> = _userDetail

    // 加载状态
    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    // 错误信息
    private val _errorMessage = MutableLiveData<String>()
    val errorMessage: LiveData<String> = _errorMessage

    // 文档数量
    private val _documentCount = MutableLiveData(0)
    val documentCount: LiveData<Int> = _documentCount

    // 收藏数量
    private val _favoriteCount = MutableLiveData(0)
    val favoriteCount: LiveData<Int> = _favoriteCount

    // 证件夹数量
    private val _idCardCount = MutableLiveData(0)
    val idCardCount: LiveData<Int> = _idCardCount

    init {
        val context = getApplication<Application>()

        // 打印调试信息
        DebugHelper.printSessionInfo(context)

        // 观察本地数据库计数，确保本地变更能立即反映到UI
        observeLocalCounts()

        if (SessionManager.isLoggedIn(context)) {
            Log.d("ProfileViewModel", "User is logged in, loading user detail...")
            // 优先从数据库加载用户信息
            loadUserFromDatabase()
            // 加载统计数据
            loadStatistics()
        } else {
            Log.w("ProfileViewModel", "User is NOT logged in")
            // 未登录状态下不显示错误提示，由UI层处理显示"点击登录"
        }
    }

    /**
     * 观察本地数据库的文档数和收藏数，实现即时更新
     */
    private fun observeLocalCounts() {
        viewModelScope.launch {
            documentDao.getDocumentCount().collectLatest { count ->
                // 本地文档数量取本地和云端的较大值，避免云端数据还没同步时显示较小的数
                val currentCloud = _documentCount.value ?: 0
                _documentCount.postValue(maxOf(count, currentCloud))
            }
        }
        viewModelScope.launch {
            documentDao.getFavoriteCount().collectLatest { count ->
                val currentCloud = _favoriteCount.value ?: 0
                _favoriteCount.postValue(maxOf(count, currentCloud))
            }
        }
        // 加载证件夹数量
        viewModelScope.launch {
            try {
                val count = documentDao.getCountByDocType("id_photo")
                _idCardCount.postValue(count)
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Failed to load id card count", e)
            }
        }
    }

    /**
     * 从数据库加载用户信息（优先使用本地缓存）
     */
    private fun loadUserFromDatabase() {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val user = SessionManager.getUserFromDb(context)

            if (user != null) {
                Log.d("ProfileViewModel", "User loaded from database: ${user.nickname}")
                _userDetail.postValue(user)
                // 登录接口只返回 userId，会导致数据库里只有半成品数据，这里补一次网络刷新
                if (isUserInfoIncomplete(user)) {
                    Log.d("ProfileViewModel", "Local user info incomplete, fetching detail from server")
                    loadUserDetail(forceRefresh = true)
                }
            } else {
                Log.d("ProfileViewModel", "No user found in database, fetching from server...")
                // 数据库中没有数据，从服务器获取
                loadUserDetail(forceRefresh = true)
            }
        }
    }

    private fun isUserInfoIncomplete(user: User): Boolean {
        return user.nickname.isBlank() || user.phone.isBlank()
    }

    /**
     * 加载用户详细信息
     * @param forceRefresh 是否强制从服务器刷新，默认false（使用数据库缓存）
     */
    fun loadUserDetail(forceRefresh: Boolean = false) {
        if (!forceRefresh) {
            // 如果不是强制刷新，先尝试从数据库加载
            loadUserFromDatabase()
            return
        }

        _isLoading.value = true

        val context = getApplication<Application>()
        val token = SessionManager.token(context)
        
        Log.d("ProfileViewModel", "Loading user detail...")
        Log.d("ProfileViewModel", "Token exists: ${!token.isNullOrEmpty()}")
        Log.d("ProfileViewModel", "Token: ${token?.take(30)}...")
        
        if (token.isNullOrEmpty()) {
            _isLoading.value = false
            // 未登录状态下不显示错误提示，由UI层处理
            Log.w("ProfileViewModel", "Token is null or empty, user not logged in")
            return
        }

        val authHeader = "Bearer $token"
        Log.d("ProfileViewModel", "Calling API with auth header: ${authHeader.take(40)}...")
        
        userApi.getUserDetail(authHeader).enqueue(object : Callback<ApiResponse<UserDto.UserDetailResponse>> {
            override fun onResponse(
                call: Call<ApiResponse<UserDto.UserDetailResponse>>,
                response: Response<ApiResponse<UserDto.UserDetailResponse>>
            ) {
                _isLoading.value = false
                
                Log.d("ProfileViewModel", "API Response received")
                Log.d("ProfileViewModel", "Response code: ${response.code()}")
                Log.d("ProfileViewModel", "Is successful: ${response.isSuccessful}")
                
                if (response.isSuccessful) {
                    val apiResponse = response.body()
                    Log.d("ProfileViewModel", "API Response body code: ${apiResponse?.code}")
                    Log.d("ProfileViewModel", "API Response message: ${apiResponse?.message}")
                    
                    if (apiResponse?.code == 0 && apiResponse.data != null) {
                        val userData: UserDto.UserDetailResponse = apiResponse.data

                        // 使用 UserMapper 转换为领域模型（包含测试账号VIP逻辑）
                        val user = UserMapper.toUser(userData)
                        val displayVipLevel = maxOf(user.vipLevel, SessionManager.getUserVipLevel(context))
                        _userDetail.value = user.copy(vipLevel = displayVipLevel)

                        // 使用云端返回的统计数据
                        _documentCount.postValue(userData.totalScanCount)
                        _favoriteCount.postValue(userData.favoriteCount)

                        // 保存到本地
                        saveUserToLocal(userData)
                    } else {
                        _errorMessage.value = apiResponse?.message ?: "获取用户信息失败"
                        loadUserFromLocal()
                    }
                } else {
                    val errorBody = response.errorBody()?.string()
                    Log.e("ProfileViewModel", "API Error - Code: ${response.code()}")
                    Log.e("ProfileViewModel", "Error body: $errorBody")
                    
                    if (response.code() == 401) {
                        // 使用协程同步清理用户数据
                        viewModelScope.launch {
                            SessionManager.logoutSync(context)
                        }
                        // 401时不显示弹窗，由UI层处理未登录状态
                        _userDetail.value = null
                        Log.w("ProfileViewModel", "401 Unauthorized - clearing session")
                        return
                    }
                    _errorMessage.value = "网络请求失败: ${response.code()} - $errorBody"
                    loadUserFromLocal()
                }
            }

            override fun onFailure(call: Call<ApiResponse<UserDto.UserDetailResponse>>, t: Throwable) {
                _isLoading.value = false
                _errorMessage.value = "网络错误: ${t.message}"
                Log.e("ProfileViewModel", "API Failure: ${t.message}", t)
                DebugHelper.printApiError("loadUserDetail", -1, "Network failure", t)
                // 加载本地缓存数据
                loadUserFromLocal()
            }
        })
    }

    /**
     * 从本地加载用户信息（离线缓存）- 回退到 SharedPreferences
     */
    private fun loadUserFromLocal() {
        viewModelScope.launch {
            val context = getApplication<Application>()

            // 优先从数据库读取
            val user = SessionManager.getUserFromDb(context)
            if (user != null) {
                _userDetail.postValue(user)
                return@launch
            }

            // 回退到从 SharedPreferences 读取
            val userId = SessionManager.getUserId(context)
            if (userId > 0) {
                val localUser = User(
                    id = userId,
                    phone = SessionManager.getUserPhone(context) ?: "",
                    nickname = SessionManager.getUserNickname(context) ?: "用户",
                    avatar = SessionManager.getUserAvatar(context),
                    vipLevel = SessionManager.getUserVipLevel(context),
                    vipExpireAt = SessionManager.getUserVipExpire(context),
                    inviteCode = null,
                    storageUsed = SessionManager.getStorageUsed(context),
                    storageTotal = SessionManager.getStorageTotal(context),
                    createdAt = null
                )
                _userDetail.postValue(localUser)
            }
        }
    }

    /**
     * 保存用户信息到本地（同时保存到数据库和 SharedPreferences）
     */
    private fun saveUserToLocal(userData: UserDto.UserDetailResponse) {
        val context = getApplication<Application>()

        // 使用 SessionManager 统一保存（包含测试账号VIP逻辑）
        viewModelScope.launch {
            try {
                SessionManager.saveUserDetailToDb(context, userData)
                Log.d("ProfileViewModel", "User detail saved to database successfully")
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Failed to save user detail to database", e)
            }
        }
    }

    /**
     * 加载统计数据（从云端获取）
     */
    private fun loadStatistics() {
        // 通过刷新用户详情来获取云端统计数据
        loadUserDetail(forceRefresh = true)
    }

    /**
     * 刷新数据（强制从服务器获取）
     */
    fun refresh() {
        loadUserDetail(forceRefresh = true)
    }

    /**
     * 只刷新统计数据（通过刷新用户详情获取云端统计）
     */
    fun refreshStatisticsOnly() {
        loadUserDetail(forceRefresh = true)
        // 刷新证件夹数量
        viewModelScope.launch {
            try {
                val count = documentDao.getCountByDocType("id_photo")
                _idCardCount.postValue(count)
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Failed to refresh id card count", e)
            }
        }
    }

    /**
     * 退出登录（同步清理所有用户数据）
     */
    fun logout() {
        val context = getApplication<Application>()
        viewModelScope.launch {
            SessionManager.logoutSync(context)
        }
    }

}


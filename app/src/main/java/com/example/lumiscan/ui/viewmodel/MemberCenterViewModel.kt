package com.example.lumiscan.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.FeatureQuotaApi
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto
import kotlinx.coroutines.launch

/**
 * 会员中心ViewModel
 * 加载功能配额数据
 */
class MemberCenterViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MemberCenterVM"
    }

    private val featureQuotaApi: FeatureQuotaApi = RetrofitClient.getInstance().featureQuotaApi

    private val _quotas = MutableLiveData<FeatureQuotaDto.AllQuotasResponse?>()
    val quotas: LiveData<FeatureQuotaDto.AllQuotasResponse?> = _quotas

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    fun loadQuotas() {
        val context = getApplication<Application>()
        if (SessionManager.getUserVipLevel(context) <= 0) {
            Log.d(TAG, "Non-VIP user, skip loading quota section")
            _quotas.postValue(null)
            return
        }
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.w(TAG, "Token is empty, cannot load quotas")
            return
        }

        _isLoading.value = true
        viewModelScope.launch {
            try {
                val response = featureQuotaApi.getAllQuotas("Bearer $token")
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body?.code == 0 && body.data != null) {
                        _quotas.postValue(body.data)
                        Log.d(TAG, "Quotas loaded successfully")
                    } else {
                        _errorMessage.postValue(body?.message ?: "获取配额失败")
                        Log.w(TAG, "API error: ${body?.message}")
                    }
                } else {
                    _errorMessage.postValue("请求失败: ${response.code()}")
                    Log.e(TAG, "HTTP error: ${response.code()}")
                }
            } catch (e: Exception) {
                _errorMessage.postValue("网络错误: ${e.message}")
                Log.e(TAG, "Network error", e)
            } finally {
                _isLoading.postValue(false)
            }
        }
    }
}

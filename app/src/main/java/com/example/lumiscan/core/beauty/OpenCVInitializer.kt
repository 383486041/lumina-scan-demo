package com.example.lumiscan.core.beauty

import android.util.Log
import org.opencv.android.OpenCVLoader

/**
 * OpenCV 初始化助手
 * 用于在使用 OpenCV API 前确保原生库已加载，避免 UnsatisfiedLinkError
 */
object OpenCVInitializer {

    private const val TAG = "OpenCVInitializer"

    @Volatile
    private var loaded = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            try {
                // 先尝试官方方式
                if (OpenCVLoader.initDebug()) {
                    loaded = true
                    Log.d(TAG, "OpenCV loaded via OpenCVLoader.initDebug()")
                    return true
                }
            } catch (e: Throwable) {
                Log.w(TAG, "OpenCVLoader.initDebug() failed", e)
            }

            // 再尝试直接加载 so
            return try {
                System.loadLibrary("opencv_java4")
                loaded = true
                Log.d(TAG, "OpenCV loaded via System.loadLibrary(opencv_java4)")
                true
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load opencv_java4", e)
                false
            }
        }
    }
}

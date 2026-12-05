package com.pianolog.base.utils

import java.io.File
import java.security.MessageDigest

fun String.md5(): String {
    try {
        // 创建MessageDigest实例并指定算法为MD5
        val md = MessageDigest.getInstance("MD5")
        // 将字符串转换为字节数组并更新摘要
        val bytes = this.toByteArray(Charsets.UTF_8)
        md.update(bytes)
        // 获取计算结果的字节数组，并将其转换为16进制表示的字符串
        val digestBytes = md.digest()
        return digestBytes.joinToString(separator = "") {
            "%02x".format(it) // 使用16进制格式化每个字节
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return this
}
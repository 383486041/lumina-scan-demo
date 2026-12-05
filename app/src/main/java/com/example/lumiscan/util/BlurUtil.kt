package com.example.lumiscan.util

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * StackBlur 高斯模糊工具，纯 Kotlin 实现，无需额外依赖。
 */
object BlurUtil {

    /**
     * 对 Bitmap 进行高斯模糊。
     * @param source 源 Bitmap
     * @param radius 模糊半径 (1..100)
     * @param scale  先缩小再模糊以提升性能，默认 0.25
     */
    fun blur(source: Bitmap, radius: Int = 25, scale: Float = 0.25f): Bitmap {
        val scaledWidth = (source.width * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (source.height * scale).toInt().coerceAtLeast(1)
        val input = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        val output = stackBlur(input, radius.coerceIn(1, 100))
        if (input != source && input != output) input.recycle()
        return output
    }

    private fun stackBlur(bitmap: Bitmap, radius: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        val a = IntArray(wh)

        val vmin = IntArray(maxOf(w, h))
        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in dv.indices) dv[i] = i / divsum

        val stack = Array(div) { IntArray(4) }

        // Horizontal pass
        var yi = 0
        var yw = 0
        for (y in 0 until h) {
            var rsum = 0; var gsum = 0; var bsum = 0; var asum = 0
            var rinsum = 0; var ginsum = 0; var binsum = 0; var ainsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0; var aoutsum = 0

            for (i in -radius..radius) {
                val p = pix[yi + i.coerceIn(0, wm)]
                val sir = stack[i + radius]
                sir[0] = (p and 0x00ff0000) shr 16
                sir[1] = (p and 0x0000ff00) shr 8
                sir[2] = (p and 0x000000ff)
                sir[3] = (p ushr 24)
                val rbs = radius + 1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs; asum += sir[3] * rbs
                if (i > 0) { rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]; ainsum += sir[3] }
                else { routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]; aoutsum += sir[3] }
            }
            var stackpointer = radius

            for (x in 0 until w) {
                r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]; a[yi] = dv[asum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum; asum -= aoutsum

                val sir = stack[(stackpointer - radius + div) % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]; aoutsum -= sir[3]

                if (y == 0) vmin[x] = (x + radius + 1).coerceAtMost(wm)
                val p = pix[yw + vmin[x]]
                sir[0] = (p and 0x00ff0000) shr 16
                sir[1] = (p and 0x0000ff00) shr 8
                sir[2] = (p and 0x000000ff)
                sir[3] = (p ushr 24)
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]; ainsum += sir[3]
                rsum += rinsum; gsum += ginsum; bsum += binsum; asum += ainsum

                stackpointer = (stackpointer + 1) % div
                val sir2 = stack[stackpointer % div]
                routsum += sir2[0]; goutsum += sir2[1]; boutsum += sir2[2]; aoutsum += sir2[3]
                rinsum -= sir2[0]; ginsum -= sir2[1]; binsum -= sir2[2]; ainsum -= sir2[3]
                yi++
            }
            yw += w
        }

        // Vertical pass
        for (x in 0 until w) {
            var rsum = 0; var gsum = 0; var bsum = 0; var asum = 0
            var rinsum = 0; var ginsum = 0; var binsum = 0; var ainsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0; var aoutsum = 0

            var yp = -radius * w
            for (i in -radius..radius) {
                yi = yp.coerceAtLeast(0) + x
                val sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]; sir[3] = a[yi]
                val rbs = radius + 1 - abs(i)
                rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs; asum += a[yi] * rbs
                if (i > 0) { rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]; ainsum += sir[3] }
                else { routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]; aoutsum += sir[3] }
                if (i < hm) yp += w
            }
            yi = x
            var stackpointer = radius

            for (y in 0 until h) {
                pix[yi] = (dv[asum] shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum; asum -= aoutsum

                val sir = stack[(stackpointer - radius + div) % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]; aoutsum -= sir[3]

                if (x == 0) vmin[y] = (y + radius + 1).coerceAtMost(hm) * w
                val p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]; sir[3] = a[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]; ainsum += sir[3]
                rsum += rinsum; gsum += ginsum; bsum += binsum; asum += ainsum

                stackpointer = (stackpointer + 1) % div
                val sir2 = stack[stackpointer]
                routsum += sir2[0]; goutsum += sir2[1]; boutsum += sir2[2]; aoutsum += sir2[3]
                rinsum -= sir2[0]; ginsum -= sir2[1]; binsum -= sir2[2]; ainsum -= sir2[3]
                yi += w
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(pix, 0, w, 0, 0, w, h)
        return result
    }
}

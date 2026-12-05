package com.al.jmsearcher.ui.components

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrCodeTest {

    @Test
    fun `分享链接二维码可被解码`() {
        val url = "http://192.168.1.23:8088/t/ab12cd34/"
        val matrix = encodeQrMatrix(url)
        assertNotNull(matrix)

        val decoded = decode(matrix!!)
        assertEquals(url, decoded)
    }

    @Test
    fun `IPv6 分享链接二维码可被解码`() {
        val url = "http://[2408:8207:1234:5678::1]:8088/t/ab12cd34/"
        val matrix = encodeQrMatrix(url)
        assertNotNull(matrix)

        assertEquals(url, decode(matrix!!))
    }

    @Test
    fun `空内容不生成二维码`() {
        assertNull(encodeQrMatrix("   "))
    }

    private fun decode(matrix: com.google.zxing.common.BitMatrix): String {
        // 最小矩阵只有 1 像素/模块，ZXing 的检测器需要放大到实际屏幕上的尺寸。
        val scale = maxOf(1, 256 / matrix.width)
        val width = matrix.width * scale
        val height = matrix.height * scale
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dark = matrix.get(x / scale, y / scale)
                pixels[y * width + x] =
                    if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        val source = RGBLuminanceSource(width, height, pixels)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }
}
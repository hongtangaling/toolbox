package com.al.jmsearcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 生成二维码矩阵；[size] 为 0 时返回满足内容的最小尺寸。
 *
 * 使用 M 级纠错并提供 4 个模块的标准静区，便于手机摄像头识别。
 */
internal fun encodeQrMatrix(
    content: String,
    size: Int = 0,
    errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
): BitMatrix? {
    if (content.isBlank()) return null
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 4,
        EncodeHintType.ERROR_CORRECTION to errorCorrection,
    )
    return runCatching {
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
    }.getOrNull()
}

/**
 * 二维码展示组件。
 *
 * 始终使用白底黑码，避免深色主题下反色导致部分扫码器识别失败；
 * 内容变化时重新编码，尺寸变化只影响绘制。
 */
@Composable
fun QrCode(
    content: String,
    modifier: Modifier = Modifier,
    dimension: Dp = 220.dp,
    errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
    errorText: String = "二维码生成失败，请复制链接",
) {
    val matrix = remember(content, errorCorrection) { encodeQrMatrix(content, errorCorrection = errorCorrection) }
    Box(
        modifier = modifier
            .size(dimension)
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (matrix == null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFB3261E),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = minOf(size.width / matrix.width, size.height / matrix.height)
                val left = (size.width - cell * matrix.width) / 2f
                val top = (size.height - cell * matrix.height) / 2f
                val path = Path()
                for (y in 0 until matrix.height) {
                    for (x in 0 until matrix.width) {
                        if (!matrix.get(x, y)) continue
                        path.addRect(
                            Rect(
                                offset = Offset(left + x * cell, top + y * cell),
                                // 稍微重叠，避免相邻模块之间出现缝隙。
                                size = Size(cell + 0.5f, cell + 0.5f),
                            ),
                        )
                    }
                }
                drawPath(path, Color.Black)
            }
        }
    }
}
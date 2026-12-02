package com.al.jmsearcher.tools.network.jm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream

/** 一张已经还原、可直接写入相册的图片。 */
internal data class JmSaveableImage(
    val bytes: ByteArray,
    val extension: String,
    val mimeType: String,
)

/** 负责把网络字节解码成 Bitmap，并按 jmcomic 规则还原乱序切片。 */
internal object JmImageDecoder {

    /** 解码图片；[segments] 大于 0 时顺带还原乱序。 */
    fun decode(bytes: ByteArray, segments: Int): Bitmap? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        if (segments <= 0) return bitmap

        val decoded = descramble(bitmap, segments)
        if (decoded !== bitmap) bitmap.recycle()
        return decoded
    }

    /**
     * 还原被横向切乱的图片。
     *
     * 对应 jmcomic `JmImageTool.decode_and_save`：从底部向上取片，
     * 依次贴回顶部；第一片额外包含 `height % segments` 的余量。
     */
    fun descramble(source: Bitmap, segments: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (segments <= 0 || width <= 0 || height <= 0) return source

        val output = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)

        val over = height % segments
        for (i in 0 until segments) {
            var move = height / segments
            val sourceTop = height - move * (i + 1) - over
            var destinationTop = move * i
            if (i == 0) {
                move += over
            } else {
                destinationTop += over
            }
            if (move <= 0) continue
            canvas.drawBitmap(
                source,
                Rect(0, sourceTop, width, sourceTop + move),
                Rect(0, destinationTop, width, destinationTop + move),
                null,
            )
        }
        return output
    }

    /**
     * 生成用于保存的字节。
     *
     * 未乱序的图片保留原格式；乱序图片解码后重新编码为 JPEG（PNG 保持 PNG）。
     * 乱序的 GIF 只保留首帧，避免把未还原的画面写入相册。
     */
    fun toSaveable(bytes: ByteArray, segments: Int, fileName: String): JmSaveableImage {
        val extension = fileName.substringAfterLast('.', "jpg").lowercase()
        val mimeType = mimeTypeOf(extension)
        if (segments <= 0) {
            return JmSaveableImage(bytes, extension, mimeType)
        }

        val bitmap = decode(bytes, segments) ?: throw JmQueryException("图片解码失败")
        val output = ByteArrayOutputStream()
        val result = if (extension == "png") {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            JmSaveableImage(output.toByteArray(), "png", "image/png")
        } else {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            JmSaveableImage(output.toByteArray(), "jpg", "image/jpeg")
        }
        bitmap.recycle()
        return result
    }

    private fun mimeTypeOf(extension: String): String = when (extension) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }
}
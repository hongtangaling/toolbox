package com.al.jmsearcher.core.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import com.al.jmsearcher.R

/**
 * 复制文本到剪贴板。
 *
 * Android 13 起系统会自行展示复制提示，旧版本才需要额外 Toast。
 */
fun copyToClipboard(context: Context, text: String, label: String = "ToolBox") {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
        Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
    }
}
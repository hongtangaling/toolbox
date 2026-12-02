package com.al.jmsearcher.tools.codec

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ResultBox
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import java.net.URLDecoder
import java.net.URLEncoder

object UrlCodecTool : Tool {

    override val metadata = ToolMetadata(
        id = "url-codec",
        name = "URL 编解码",
        description = "处理 URL 查询参数中的中文与特殊字符",
        category = ToolCategory.CODEC,
        icon = Icons.Outlined.Link,
        keywords = listOf("url", "urlencode", "urldecode", "编码", "解码", "链接", "参数"),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var decodeMode by rememberSaveable { mutableStateOf(false) }
        var input by rememberSaveable { mutableStateOf("") }

        val outcome = remember(input, decodeMode) {
            if (input.isEmpty()) null else runCatching { convert(input, decodeMode) }
        }
        val output = outcome?.getOrNull()

        ToolBody(modifier) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolFilterChip(
                    selected = !decodeMode,
                    onClick = { decodeMode = false },
                    label = "编码",
                )
                ToolFilterChip(
                    selected = decodeMode,
                    onClick = { decodeMode = true },
                    label = "解码",
                )
            }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (decodeMode) "已编码内容" else "原始文本") },
                minLines = 4,
            )

            when {
                outcome == null -> Text(
                    text = "输入内容后自动转换",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                outcome.isFailure -> Text(
                    text = "转换失败：${outcome.exceptionOrNull()?.message.orEmpty()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                else -> ResultBox(
                    text = output.orEmpty(),
                    label = if (decodeMode) "解码结果" else "编码结果",
                )
            }

            Text(
                text = "说明：编码遵循 application/x-www-form-urlencoded，空格会被编码为 +。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        output?.let {
                            input = it
                            decodeMode = !decodeMode
                        }
                    },
                    enabled = output != null,
                ) {
                    Text("交换")
                }
                TextButton(
                    onClick = { input = "" },
                    enabled = input.isNotEmpty(),
                ) {
                    Text("清空")
                }
            }
        }
    }

    private fun convert(input: String, decode: Boolean): String =
        try {
            if (decode) {
                URLDecoder.decode(input, Charsets.UTF_8.name())
            } else {
                URLEncoder.encode(input, Charsets.UTF_8.name())
            }
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("内容包含非法的 % 转义序列")
        }
}
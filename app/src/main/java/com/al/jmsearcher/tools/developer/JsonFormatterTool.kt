package com.al.jmsearcher.tools.developer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DataObject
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
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

object JsonFormatterTool : Tool {

    override val metadata = ToolMetadata(
        id = "json-formatter",
        name = "JSON 格式化",
        description = "格式化、压缩并校验 JSON 文本",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.DataObject,
        keywords = listOf("json", "format", "pretty", "minify", "格式化", "压缩", "校验"),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var pretty by rememberSaveable { mutableStateOf(true) }
        var input by rememberSaveable { mutableStateOf("") }

        val outcome = remember(input, pretty) {
            if (input.isBlank()) null else runCatching { format(input, pretty) }
        }

        ToolBody(modifier) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolFilterChip(
                    selected = pretty,
                    onClick = { pretty = true },
                    label = "格式化",
                )
                ToolFilterChip(
                    selected = !pretty,
                    onClick = { pretty = false },
                    label = "压缩",
                )
            }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("JSON 文本") },
                placeholder = { Text("{\"name\":\"ToolBox\"}") },
                minLines = 6,
            )

            when {
                outcome == null -> Text(
                    text = "输入 JSON 后自动格式化",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                outcome.isFailure -> Text(
                    text = "解析失败：${outcome.exceptionOrNull()?.message.orEmpty()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                else -> ResultBox(
                    text = outcome.getOrThrow(),
                    label = if (pretty) "格式化结果" else "压缩结果",
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { outcome?.getOrNull()?.let { input = it } },
                    enabled = outcome?.isSuccess == true,
                ) {
                    Text("用结果替换输入")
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

    private fun format(input: String, pretty: Boolean): String {
        val tokener = JSONTokener(input)
        val value = tokener.nextValue()
        if (tokener.nextClean() != '\u0000') {
            throw JSONException("JSON 结束后存在多余内容")
        }

        val output = when (value) {
            is JSONObject -> if (pretty) value.toString(2) else value.toString()
            is JSONArray -> if (pretty) value.toString(2) else value.toString()
            else -> throw JSONException("仅支持 JSON 对象或数组")
        }
        return output
    }
}
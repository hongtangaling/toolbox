package com.al.jmsearcher.tools.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.ToolBody

/**
 * 示例工具：文本统计。
 * 新增工具时可以参考这个文件：元数据 + Content + 独立业务逻辑。
 */
object TextCounterTool : Tool {

    override val metadata = ToolMetadata(
        id = "text-counter",
        name = "文本统计",
        description = "统计字符、词数、行数与 UTF-8 字节数",
        category = ToolCategory.TEXT,
        icon = Icons.Outlined.TextFields,
        keywords = listOf("字数", "字符", "词数", "行数", "统计", "word", "count", "byte"),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var text by rememberSaveable { mutableStateOf("") }
        val stats = remember(text) { TextStats.from(text) }
        val context = LocalContext.current

        ToolBody(modifier) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("输入文本") },
                placeholder = { Text("粘贴或输入要统计的文本") },
                minLines = 6,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(label = "字符", value = stats.characters, modifier = Modifier.weight(1f))
                StatTile(
                    label = "不含空白",
                    value = stats.charactersWithoutWhitespace,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(label = "词数", value = stats.words, modifier = Modifier.weight(1f))
                StatTile(label = "行数", value = stats.lines, modifier = Modifier.weight(1f))
            }
            StatTile(
                label = "UTF-8 字节",
                value = stats.utf8Bytes,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedButton(
                onClick = { copyToClipboard(context, text) },
                enabled = text.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("复制文本")
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
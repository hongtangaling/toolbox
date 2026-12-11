package com.al.jmsearcher.tools.developer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 哈希校验：算文本或文件的 MD5 / SHA 摘要，可粘贴校验值自动比对。
 *
 * 计算逻辑在 [HashModels]，文件模式一次读取同时算四种摘要。
 */
object HashTool : Tool {

    override val metadata = ToolMetadata(
        id = "hash-checker",
        name = "哈希校验",
        description = "算文本或文件的 MD5 / SHA 摘要，与校验值自动比对",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.Fingerprint,
        keywords = listOf(
            "hash", "md5", "sha1", "sha256", "sha512", "checksum",
            "摘要", "校验", "校验和", "指纹", "文件校验",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        var tab by rememberSaveable { mutableStateOf(HashSource.TEXT) }
        var text by rememberSaveable { mutableStateOf("") }
        var expected by rememberSaveable { mutableStateOf("") }
        var fileName by rememberSaveable { mutableStateOf("") }
        var fileSize by rememberSaveable { mutableStateOf(-1L) }
        var fileDigest by remember { mutableStateOf<HashDigest?>(null) }
        var hashing by remember { mutableStateOf(false) }
        var fileError by remember { mutableStateOf<String?>(null) }

        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            fileError = null
            fileDigest = null
            val meta = readFileMeta(context, uri)
            fileName = meta.first
            fileSize = meta.second
            hashing = true
            scope.launch {
                val outcome = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { hashStream(it) }
                            ?: error("打不开这个文件")
                    }
                }
                hashing = false
                outcome.onSuccess { fileDigest = it }
                    .onFailure { fileError = it.message ?: "读取失败" }
            }
        }

        ToolBody(modifier) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HashSource.entries.forEach { entry ->
                    ToolFilterChip(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        label = entry.label,
                    )
                }
            }

            when (tab) {
                HashSource.TEXT -> {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("文本") },
                        placeholder = { Text("粘贴要计算的文本，按 UTF-8 编码") },
                        minLines = 4,
                    )
                    ExpectedField(value = expected, onChange = { expected = it })
                    val values = remember(text) { if (text.isEmpty()) null else hashTextAll(text) }
                    if (values == null) {
                        Text(
                            text = "输入文本后即时算出四种摘要",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        HashList(values = values, expected = expected)
                        Text(
                            text = "UTF-8 · ${formatByteSize(text.toByteArray(Charsets.UTF_8).size.toLong())}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HashSource.FILE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !hashing) {
                            Icon(
                                imageVector = Icons.Outlined.FileOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (fileName.isEmpty()) "选择文件" else "换个文件")
                        }
                        if (fileName.isNotEmpty() && hashing) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "正在计算…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (hashing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    if (fileName.isNotEmpty()) {
                        FileHeader(name = fileName, size = fileSize, digest = fileDigest)
                    }

                    ExpectedField(value = expected, onChange = { expected = it })

                    fileError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    fileDigest?.let { digest ->
                        HashList(values = digest.values, expected = expected)
                        Text(
                            text = "四种摘要共用一次读取，用时 ${digest.elapsedMillis} ms",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (fileDigest == null && !hashing && fileError == null) {
                        Text(
                            text = "文件只在本机读取，不会上传；大文件也能算，耗时取决于存储速度。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private enum class HashSource(val label: String) {
    TEXT("文本"),
    FILE("文件"),
}

@Composable
private fun ExpectedField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("校验值（可选）") },
        placeholder = { Text("粘贴官方给出的哈希，自动指出是哪种算法") },
        singleLine = true,
    )
}

@Composable
private fun HashList(values: Map<HashAlgorithm, String>, expected: String) {
    val target = normalizeHash(expected)
    val patternValid = isHexHash(target)
    val matched = matchAlgorithm(expected, values)
    val guess = if (patternValid) HashAlgorithm.byHexLength(target.length) else null

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HashAlgorithm.values().forEach { algorithm ->
            HashRow(
                algorithm = algorithm,
                hex = values[algorithm].orEmpty(),
                state = when {
                    matched == algorithm -> RowState.MATCHED
                    guess == algorithm -> RowState.MISMATCH
                    else -> RowState.PLAIN
                },
            )
        }

        if (expected.isNotBlank()) {
            ExpectedStatus(matched = matched, guess = guess, valid = patternValid, length = target.length)
        } else {
            Text(
                text = "上面填了校验值，就会自动标出哪一行对得上。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class RowState { PLAIN, MATCHED, MISMATCH }

@Composable
private fun HashRow(algorithm: HashAlgorithm, hex: String, state: RowState) {
    val context = LocalContext.current
    val container = when (state) {
        RowState.MATCHED -> MaterialTheme.colorScheme.primaryContainer
        RowState.MISMATCH -> MaterialTheme.colorScheme.errorContainer
        RowState.PLAIN -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = when (state) {
        RowState.MATCHED -> MaterialTheme.colorScheme.onPrimaryContainer
        RowState.MISMATCH -> MaterialTheme.colorScheme.onErrorContainer
        RowState.PLAIN -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = container,
    ) {
        Column(Modifier.padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = algorithm.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = content,
                )
                if (state != RowState.PLAIN) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = if (state == RowState.MATCHED) {
                            Icons.Outlined.CheckCircle
                        } else {
                            Icons.Outlined.HighlightOff
                        },
                        contentDescription = if (state == RowState.MATCHED) "一致" else "不一致",
                        modifier = Modifier.size(16.dp),
                        tint = content,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { copyToClipboard(context, hex) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "复制 ${algorithm.label}",
                        modifier = Modifier.size(16.dp),
                        tint = content,
                    )
                }
            }
            Text(
                text = hex,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = content,
            )
        }
    }
}

@Composable
private fun ExpectedStatus(matched: HashAlgorithm?, guess: HashAlgorithm?, valid: Boolean, length: Int) {
    val (text, color, container) = when {
        !valid -> Triple(
            "校验值里混了非十六进制字符，比对会失败",
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.errorContainer,
        )

        matched != null -> Triple(
            "校验通过 · 与 ${matched.label} 一致",
            MaterialTheme.colorScheme.onPrimaryContainer,
            MaterialTheme.colorScheme.primaryContainer,
        )

        guess != null -> Triple(
            "不匹配 · 这 ${length} 位是 ${guess.label} 的长度，但内容不同",
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.errorContainer,
        )

        else -> Triple(
            "不匹配 · ${length} 位不像任何一种摘要",
            MaterialTheme.colorScheme.onErrorContainer,
            MaterialTheme.colorScheme.errorContainer,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = container,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

@Composable
private fun FileHeader(name: String, size: Long, digest: HashDigest?) {
    Column {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sizeText = when {
            digest != null -> formatByteSize(digest.byteCount)
            size >= 0 -> formatByteSize(size)
            else -> "大小未知"
        }
        Text(
            text = sizeText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 读显示名与大小；取不到就退化成 Uri 末段和未知大小。 */
private fun readFileMeta(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "未知文件"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    }
    return name to size
}

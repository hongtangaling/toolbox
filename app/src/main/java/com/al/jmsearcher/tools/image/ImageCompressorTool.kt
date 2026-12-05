package com.al.jmsearcher.tools.image

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 图片压缩：从相册选图，按 JPEG 质量与长边上限重新编码，另存到「图片/ToolBox 压缩」。
 *
 * 原图只读不写；压缩在 IO 线程逐张进行，界面按张展示前后体积与保存结果。
 */
object ImageCompressorTool : Tool {

    override val metadata = ToolMetadata(
        id = "image-compressor",
        name = "图片压缩",
        description = "按质量和长边压缩相册图片，原图不动，结果另存到相册",
        category = ToolCategory.OTHER,
        icon = Icons.Outlined.Compress,
        keywords = listOf(
            "image", "photo", "compress", "resize", "jpeg", "quality",
            "图片", "照片", "压缩", "缩小", "瘦身", "尺寸", "画质",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var entries by remember { mutableStateOf<List<ImageEntry>>(emptyList()) }
        var processing by remember { mutableStateOf(false) }
        var progress by remember { mutableIntStateOf(0) }
        var quality by rememberSaveable { mutableStateOf(80f) }
        var maxLongSide by rememberSaveable { mutableIntStateOf(2560) }
        var showGalleryPicker by remember { mutableStateOf(false) }

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(IMAGE_COMPRESS_MAX_ITEMS),
        ) { uris ->
            if (uris.isNotEmpty()) {
                entries = uris.map { uri ->
                    val (name, size) = queryImageMeta(context, uri)
                    ImageEntry(uri = uri.toString(), name = name, size = size)
                }
                progress = 0
            }
        }

        val options = ImageCompressOptions(
            quality = quality.roundToInt(),
            maxLongSide = maxLongSide.takeIf { it > 0 },
        )

        fun startCompression() {
            if (processing || entries.isEmpty()) return
            processing = true
            progress = 0
            val snapshot = entries
            scope.launch {
                for ((index, entry) in snapshot.withIndex()) {
                    entries = entries.map {
                        if (it.uri == entry.uri) it.copy(status = CompressStatus.Working) else it
                    }
                    val outcome = withContext(Dispatchers.IO) {
                        compressAndSaveImage(
                            context = context,
                            uri = Uri.parse(entry.uri),
                            originalName = entry.name,
                            options = options,
                        )
                    }
                    entries = entries.map {
                        if (it.uri != entry.uri) {
                            it
                        } else {
                            it.copy(
                                status = when (outcome) {
                                    is CompressOutcome.Success -> CompressStatus.Done(
                                        compressedSize = outcome.compressed.bytes.size.toLong(),
                                        width = outcome.compressed.width,
                                        height = outcome.compressed.height,
                                        savedPath = outcome.savedPath,
                                    )
                                    is CompressOutcome.Failure ->
                                        CompressStatus.Failed(outcome.message)
                                },
                            )
                        }
                    }
                    progress = index + 1
                }
                processing = false
            }
        }

        val storagePermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                startCompression()
            } else {
                Toast.makeText(context, "没有存储权限，无法把压缩结果保存到相册", Toast.LENGTH_SHORT)
                    .show()
            }
        }

        val completed = entries.filter { it.status is CompressStatus.Done }
        val originalTotal = completed.sumOf { it.size.coerceAtLeast(0) }
        val compressedTotal = completed.sumOf {
            (it.status as CompressStatus.Done).compressedSize
        }

        ToolBody(modifier) {
            Text(
                text = "从相册选择图片，按质量和长边重新编码，压缩结果会新建一张 JPEG 保存到「图片/ToolBox 压缩」。原图不会被修改、移动或替换。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = { showGalleryPicker = true },
                enabled = !processing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AddPhotoAlternate,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("从相册选择图片（最多 $IMAGE_COMPRESS_MAX_ITEMS 张）")
            }

            SettingsCard(
                quality = quality,
                maxLongSide = maxLongSide,
                enabled = !processing,
                onQualityChange = { quality = it },
                onMaxLongSideChange = { maxLongSide = it },
            )

            if (entries.isEmpty()) {
                Text(
                    text = "还没有选择图片。支持一次选多张，逐张显示压缩前后的体积。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "已选 ${entries.size} 张",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    if (!processing && completed.isEmpty()) {
                        TextButton(onClick = { entries = emptyList() }) {
                            Text("清空")
                        }
                    }
                }

                entries.forEach { entry ->
                    ImageEntryCard(
                        entry = entry,
                        enabled = !processing,
                        onRemove = {
                            entries = entries.filterNot { it.uri == entry.uri }
                            if (entries.isEmpty()) progress = 0
                        },
                    )
                }

                if (processing) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { progress.toFloat() / entries.size.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "正在压缩 $progress/${entries.size}…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (!processing && completed.isNotEmpty() && originalTotal > 0) {
                    val savedPercent =
                        (100.0 - compressedTotal * 100.0 / originalTotal).roundToInt()
                    Text(
                        text = if (savedPercent >= 0) {
                            "共 ${completed.size} 张：${formatByteSize(originalTotal)} → " +
                                "${formatByteSize(compressedTotal)}，节省 $savedPercent%"
                        } else {
                            "共 ${completed.size} 张：${formatByteSize(originalTotal)} → " +
                                "${formatByteSize(compressedTotal)}，体积增大了 ${-savedPercent}%"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Button(
                    onClick = {
                        val needsStorage = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                            ) != PackageManager.PERMISSION_GRANTED
                        if (needsStorage) {
                            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            startCompression()
                        }
                    },
                    enabled = !processing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (processing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在压缩…")
                    } else {
                        Text(if (completed.isEmpty()) "压缩并保存" else "重新压缩并保存")
                    }
                }
            }

            NotesCard()
        }

        if (showGalleryPicker) {
            GalleryPickerDialog(
                initialSelection = entries.map { it.uri }.toSet(),
                maxSelection = IMAGE_COMPRESS_MAX_ITEMS,
                onDismiss = { showGalleryPicker = false },
                onConfirm = { picked ->
                    showGalleryPicker = false
                    if (picked.isNotEmpty()) {
                        entries = picked.map {
                            ImageEntry(uri = it.uri, name = it.name, size = it.size)
                        }
                        progress = 0
                    }
                },
                onUseSystemPicker = {
                    showGalleryPicker = false
                    picker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            )
        }
    }
}

@Composable
private fun SettingsCard(
    quality: Float,
    maxLongSide: Int,
    enabled: Boolean,
    onQualityChange: (Float) -> Unit,
    onMaxLongSideChange: (Int) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "压缩设置",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "JPEG 质量",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = quality.roundToInt().toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = quality,
                onValueChange = onQualityChange,
                valueRange = 30f..95f,
                steps = 12,
                enabled = enabled,
            )
            Text(
                text = "质量越低体积越小；文字截图和细线条会最先变糊。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "长边上限",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LONG_SIDE_OPTIONS.forEach { option ->
                    ToolFilterChip(
                        selected = maxLongSide == option,
                        onClick = { onMaxLongSideChange(option) },
                        label = if (option == 0) "不限制" else option.toString(),
                    )
                }
            }
            Text(
                text = if (maxLongSide == 0) {
                    "保持原始尺寸，只降低编码质量。"
                } else {
                    "宽或高超过 $maxLongSide 时等比缩小到长边 $maxLongSide 像素。"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImageEntryCard(
    entry: ImageEntry,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(
                model = Uri.parse(entry.uri),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "原图 ${if (entry.size > 0) formatByteSize(entry.size) else "大小未知"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (val status = entry.status) {
                    CompressStatus.Pending -> Text(
                        text = "待压缩",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    CompressStatus.Working -> Text(
                        text = "正在压缩…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    is CompressStatus.Done -> {
                        val savings = savingsText(entry.size, status.compressedSize)
                        Text(
                            text = buildString {
                                append("→ ${formatByteSize(status.compressedSize)}")
                                append(" · ${status.width}×${status.height}")
                                if (savings != null) append(" · $savings")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "已另存到 ${status.savedPath}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    is CompressStatus.Failed -> Text(
                        text = status.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (enabled) {
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "移除这张图片",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "说明",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "输出统一为 JPEG，PNG 的透明区域会变成白色；HEIC 等格式也会转成 JPEG，" +
                    "个别已经压得很好的原图可能反而变大。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "每次压缩都会在相册里新建文件，不会覆盖原图或上一次的结果；重名时自动追加 (1)、(2)。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Android 10 及以上直接写入相册，不需要存储权限；Android 9 及以下需要授权，" +
                    "并且不会自动处理 EXIF 旋转。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun savingsText(original: Long, compressed: Long): String? {
    if (original <= 0) return null
    val percent = (100.0 - compressed * 100.0 / original).roundToInt()
    return if (percent >= 0) "省 $percent%" else "增大 ${-percent}%"
}

private fun queryImageMeta(context: Context, uri: Uri): Pair<String, Long> {
    var name = "image"
    var size = -1L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                size = if (cursor.isNull(1)) -1L else cursor.getLong(1)
            }
        }
    }
    return name to size
}

private data class ImageEntry(
    val uri: String,
    val name: String,
    val size: Long,
    val status: CompressStatus = CompressStatus.Pending,
)

private sealed interface CompressStatus {
    data object Pending : CompressStatus

    data object Working : CompressStatus

    data class Done(
        val compressedSize: Long,
        val width: Int,
        val height: Int,
        val savedPath: String,
    ) : CompressStatus

    data class Failed(val message: String) : CompressStatus
}

private val LONG_SIDE_OPTIONS = listOf(0, 2560, 1920, 1280, 1080)